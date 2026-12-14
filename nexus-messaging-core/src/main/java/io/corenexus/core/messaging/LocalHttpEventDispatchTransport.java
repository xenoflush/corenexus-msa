package io.corenexus.core.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.security.InternalEventHmacSigner;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Executors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Local-mode transport relaying Outbox events over pooled HTTP with HMAC-SHA256 authentication.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "nexus.messaging.mode", havingValue = "local", matchIfMissing = true)
public class LocalHttpEventDispatchTransport implements EventDispatchTransport {

  private final NexusMessagingProperties properties;
  private final ObjectMapper objectMapper;
  private final InternalEventHmacSigner hmacSigner;
  private final RestClient restClient;

  public LocalHttpEventDispatchTransport(
      NexusMessagingProperties properties,
      ObjectMapper objectMapper,
      InternalEventHmacSigner hmacSigner
  ) {
    this.properties = properties;
    this.objectMapper = objectMapper;
    this.hmacSigner = hmacSigner;
    HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(2))
        .executor(Executors.newFixedThreadPool(4))
        .build();
    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(Duration.ofSeconds(3));
    this.restClient = RestClient.builder()
        .requestFactory(requestFactory)
        .build();
  }

  @Override
  public void dispatch(EventEnvelope envelope) {
    List<String> targets = properties.getLocalSubscribers()
        .getOrDefault(envelope.topicName(), List.of());
    if (targets.isEmpty()) {
      log.debug("로컬 구독자 없음 - topic: {}, eventId: {}", envelope.topicName(), envelope.eventId());
      return;
    }

    byte[] payloadBytes;
    try {
      payloadBytes = objectMapper.writeValueAsBytes(envelope);
    } catch (Exception ex) {
      throw new IllegalStateException("내부 이벤트 직렬화 실패", ex);
    }

    long epochSeconds = Instant.now().getEpochSecond();
    String signature = hmacSigner.sign(epochSeconds, envelope.eventId(), envelope.topicName(), payloadBytes);

    for (String targetUrl : targets) {
      restClient.post()
          .uri(targetUrl)
          .contentType(MediaType.APPLICATION_JSON)
          .header("X-Trace-Id", envelope.traceId() == null ? "" : envelope.traceId())
          .header(InternalEventHmacSigner.HEADER_TIMESTAMP, String.valueOf(epochSeconds))
          .header(InternalEventHmacSigner.HEADER_EVENT_ID, envelope.eventId())
          .header(InternalEventHmacSigner.HEADER_TOPIC, envelope.topicName())
          .header(InternalEventHmacSigner.HEADER_SIGNATURE, signature)
          .body(payloadBytes)
          .retrieve()
          .toBodilessEntity();
      log.debug("로컬 HMAC HTTP 이벤트 전달 완료 - target: {}, eventType: {}, eventId: {}",
          targetUrl, envelope.eventType(), envelope.eventId());
    }
  }
}
