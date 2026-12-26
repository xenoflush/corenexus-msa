package io.corenexus.orderfulfill.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.event.EventTopics;
import io.corenexus.core.event.NexusEvents.ProductPublishedPayload;
import io.corenexus.core.event.NexusEvents.ProductUpsertedPayload;
import io.corenexus.core.messaging.IdempotentEventExecutor;
import io.corenexus.core.messaging.InternalEventHandler;
import io.corenexus.core.messaging.KafkaEventSignatureVerifier;
import io.corenexus.orderfulfill.client.RemoteLookupPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Evicts local Caffeine catalog cache immediately when Catalog publishes or updates EPC products.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderCatalogEventConsumer implements InternalEventHandler {

  public static final String CONSUMER_GROUP = "nexus-order-fulfill-group";

  private final RemoteLookupPort remoteLookupPort;
  private final ObjectMapper objectMapper;

  @Override
  public String consumerGroup() {
    return CONSUMER_GROUP;
  }

  @Override
  public void handleEvent(EventEnvelope envelope) {
    try {
      if ("ProductPublishedPayload".equals(envelope.eventType())) {
        ProductPublishedPayload p = objectMapper.readValue(envelope.payloadJson(), ProductPublishedPayload.class);
        remoteLookupPort.invalidateProductCache(p.productCode());
        log.info("Catalog 배포 이벤트 수신 - 주문 상품 캐시 즉시 무효화: productCode={}, version={}",
            p.productCode(), p.productVersion());
      } else if ("ProductUpsertedPayload".equals(envelope.eventType())) {
        ProductUpsertedPayload p = objectMapper.readValue(envelope.payloadJson(), ProductUpsertedPayload.class);
        remoteLookupPort.invalidateProductCache(p.productCode());
      }
    } catch (Exception ex) {
      throw new IllegalStateException("Order Catalog 이벤트 처리 실패: " + ex.getMessage(), ex);
    }
  }

  @Component
  @RequiredArgsConstructor
  @ConditionalOnProperty(name = "nexus.messaging.mode", havingValue = "kafka")
  public static class KafkaOrderCatalogListener {

    private final ObjectMapper objectMapper;
    private final IdempotentEventExecutor idempotentExecutor;
    private final KafkaEventSignatureVerifier signatureVerifier;
    private final OrderCatalogEventConsumer consumer;

    @KafkaListener(topics = EventTopics.CATALOG_EVENTS, groupId = CONSUMER_GROUP)
    public void onKafkaMessage(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
      try {
        EventEnvelope envelope = objectMapper.readValue(record.value(), EventEnvelope.class);
        signatureVerifier.verifyOrThrow(record, envelope);
        idempotentExecutor.executeOnce(envelope, CONSUMER_GROUP, consumer::handleEvent);
        if (acknowledgment != null) {
          acknowledgment.acknowledge();
        }
      } catch (Exception ex) {
        log.error("Kafka Order-Fulfillment Catalog 이벤트 처리 실패", ex);
        throw new IllegalStateException("Kafka Order Catalog 소비 오류", ex);
      }
    }
  }
}
