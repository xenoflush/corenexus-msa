package io.corenexus.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.messaging.DeadLetterEventRepository;
import io.corenexus.core.messaging.IdempotentEventExecutor;
import io.corenexus.core.messaging.InternalEventHandler;
import io.corenexus.core.messaging.KafkaEventSignatureVerifier;
import io.corenexus.core.messaging.OutboxEventRepository;
import io.corenexus.core.messaging.OutboxRelayService;
import io.corenexus.core.web.MessagingMonitorController;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;

class InternalEventHmacSignerTest {

  @Test
  @DisplayName("HMAC-SHA256 서명은 정상 페이로드를 통과시키고 변조·만료·Strict 프로필 취약 시크릿을 거부한다")
  void hmacSigner_validatesSignatureTimestampAndStrictSecrets() {
    MockEnvironment localEnv = new MockEnvironment().withProperty("spring.profiles.active", "local");
    NexusSecurityProperties props = new NexusSecurityProperties(localEnv);
    props.validateAndResolveSecrets();

    InternalEventHmacSigner signer = new InternalEventHmacSigner(props);
    byte[] body = "{\"eventId\":\"E-1\"}".getBytes(StandardCharsets.UTF_8);
    long now = Instant.now().getEpochSecond();

    String sig = signer.sign(now, "E-1", "nexus.order.events", body);
    assertThat(signer.verify(String.valueOf(now), "E-1", "nexus.order.events", sig, body)).isTrue();

    // Tampered body or wrong signature must fail
    byte[] tampered = "{\"eventId\":\"E-2\"}".getBytes(StandardCharsets.UTF_8);
    assertThat(signer.verify(String.valueOf(now), "E-1", "nexus.order.events", sig, tampered)).isFalse();
    assertThat(signer.verify(String.valueOf(now), "E-1", "nexus.order.events", "wrong-sig", body)).isFalse();

    // Expired timestamp outside skew window must fail (replay protection)
    long expired = now - 120L;
    String expiredSig = signer.sign(expired, "E-1", "nexus.order.events", body);
    assertThat(signer.verify(String.valueOf(expired), "E-1", "nexus.order.events", expiredSig, body)).isFalse();

    // Strict profile rejects weak or missing secrets fail-fast
    MockEnvironment dockerEnv = new MockEnvironment();
    dockerEnv.setActiveProfiles("docker");
    NexusSecurityProperties strictProps = new NexusSecurityProperties(dockerEnv);
    strictProps.setJwtSecret("nexus_local_password");
    strictProps.setInternalHmacSecret("short");
    assertThatThrownBy(strictProps::validateAndResolveSecrets)
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  @DisplayName("KafkaEventSignatureVerifier와 /internal/events는 헤더-본문 바인딩 및 HMAC 위변조를 차단한다")
  void kafkaSignatureVerifier_andInternalControllerBindingGuard() throws Exception {
    MockEnvironment localEnv = new MockEnvironment();
    NexusSecurityProperties props = new NexusSecurityProperties(localEnv);
    props.validateAndResolveSecrets();
    InternalEventHmacSigner signer = new InternalEventHmacSigner(props);
    KafkaEventSignatureVerifier verifier = new KafkaEventSignatureVerifier(signer, props);
    ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    EventEnvelope env = new EventEnvelope(
        "EVT-KAFKA-1", "OrderSnapshotPayload", "PRODUCT_ORDER", "ORD-1",
        "nexus.order.events", "tr-k1", Instant.now(), "{}");
    String rawJson = mapper.writeValueAsString(env);
    byte[] bodyBytes = rawJson.getBytes(StandardCharsets.UTF_8);
    long now = Instant.now().getEpochSecond();
    String sig = signer.sign(now, env.eventId(), env.topicName(), bodyBytes);

    ConsumerRecord<String, String> validRecord =
        new ConsumerRecord<>(env.topicName(), 0, 0L, env.aggregateId(), rawJson);
    validRecord.headers().add(InternalEventHmacSigner.HEADER_TIMESTAMP, String.valueOf(now).getBytes(StandardCharsets.UTF_8));
    validRecord.headers().add(InternalEventHmacSigner.HEADER_EVENT_ID, env.eventId().getBytes(StandardCharsets.UTF_8));
    validRecord.headers().add(InternalEventHmacSigner.HEADER_SIGNATURE, sig.getBytes(StandardCharsets.UTF_8));
    verifier.verifyOrThrow(validRecord, env);

    ConsumerRecord<String, String> missingHeaderRecord =
        new ConsumerRecord<>(env.topicName(), 0, 1L, env.aggregateId(), rawJson);
    assertThatThrownBy(() -> verifier.verifyOrThrow(missingHeaderRecord, env))
        .isInstanceOf(SecurityException.class);

    EventEnvelope mismatchedBody = new EventEnvelope(
        "EVT-SPOOFED", env.eventType(), env.aggregateType(), env.aggregateId(),
        env.topicName(), env.traceId(), env.occurredAt(), env.payloadJson());
    assertThatThrownBy(() -> verifier.verifyOrThrow(validRecord, mismatchedBody))
        .isInstanceOf(SecurityException.class);

    @SuppressWarnings("unchecked")
    ObjectProvider<InternalEventHandler> provider = mock(ObjectProvider.class);
    MessagingMonitorController controller = new MessagingMonitorController(
        mock(OutboxEventRepository.class),
        mock(DeadLetterEventRepository.class),
        mock(OutboxRelayService.class),
        mock(IdempotentEventExecutor.class),
        provider);
    MockHttpServletRequest spoofReq = new MockHttpServletRequest();
    spoofReq.addHeader(InternalEventHmacSigner.HEADER_EVENT_ID, "EVT-OTHER");
    spoofReq.addHeader(InternalEventHmacSigner.HEADER_TOPIC, env.topicName());

    assertThatThrownBy(() -> controller.receiveInternalEvent(env, spoofReq))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.UNAUTHORIZED);
  }
}
