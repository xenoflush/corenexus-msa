package io.corenexus.partycrm.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.event.EventTopics;
import io.corenexus.core.messaging.IdempotentEventExecutor;
import io.corenexus.core.messaging.InternalEventHandler;
import io.corenexus.partycrm.domain.CrmOrderRef;
import io.corenexus.partycrm.repository.CrmOrderRefRepository;
import io.corenexus.core.event.NexusEvents.OrderCancelledPayload;
import io.corenexus.core.event.NexusEvents.OrderConvertedPayload;
import io.corenexus.core.event.NexusEvents.OrderSnapshotPayload;
import io.corenexus.core.messaging.KafkaEventSignatureVerifier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Dual-Mode event consumer updating CRM's local CQRS Order Read Model idempotently.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PartyCrmEventConsumer implements InternalEventHandler {

  public static final String CONSUMER_GROUP = "nexus-party-crm-group";

  private final CrmOrderRefRepository orderRefRepository;
  private final ObjectMapper objectMapper;

  @Override
  public String consumerGroup() {
    return CONSUMER_GROUP;
  }

  @Override
  public void handleEvent(EventEnvelope envelope) {
    try {
      if ("OrderSnapshotPayload".equals(envelope.eventType())) {
        OrderSnapshotPayload p = objectMapper.readValue(envelope.payloadJson(), OrderSnapshotPayload.class);
        CrmOrderRef ref = orderRefRepository.findById(p.orderNo())
            .orElseGet(() -> new CrmOrderRef(
                p.orderNo(), p.partyId(), p.productCode(), p.orderChannel(), p.orderStatus()));
        ref.applySnapshot(p.productCode(), p.orderChannel(), p.orderStatus());
        orderRefRepository.save(ref);
      } else if ("OrderCancelledPayload".equals(envelope.eventType())) {
        OrderCancelledPayload p = objectMapper.readValue(envelope.payloadJson(), OrderCancelledPayload.class);
        orderRefRepository.findById(p.productOrderNo()).ifPresent(ref -> {
          ref.applySnapshot(ref.getProductCode(), ref.getOrderChannel(), "CANCELLED");
          orderRefRepository.save(ref);
        });
      } else if ("OrderConvertedPayload".equals(envelope.eventType())) {
        OrderConvertedPayload p = objectMapper.readValue(envelope.payloadJson(), OrderConvertedPayload.class);
        orderRefRepository.findById(p.sourceOrderNo()).ifPresent(ref -> {
          ref.applySnapshot(ref.getProductCode(), ref.getOrderChannel(), "CONVERTED");
          orderRefRepository.save(ref);
        });
      }
      log.debug("CRM CQRS 주문 스냅샷 반영 완료 - eventType: {}, aggregateId: {}",
          envelope.eventType(), envelope.aggregateId());
    } catch (Exception ex) {
      throw new IllegalStateException("CRM 이벤트 역직렬화/반영 실패: " + ex.getMessage(), ex);
    }
  }

  @Component
  @RequiredArgsConstructor
  @ConditionalOnProperty(name = "nexus.messaging.mode", havingValue = "kafka")
  public static class KafkaPartyCrmListener {

    private final ObjectMapper objectMapper;
    private final IdempotentEventExecutor idempotentExecutor;
    private final PartyCrmEventConsumer consumer;
    private final KafkaEventSignatureVerifier signatureVerifier;

    @KafkaListener(topics = EventTopics.ORDER_EVENTS, groupId = CONSUMER_GROUP)
    public void onKafkaMessage(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
      try {
        EventEnvelope envelope = objectMapper.readValue(record.value(), EventEnvelope.class);
        signatureVerifier.verifyOrThrow(record, envelope);
        idempotentExecutor.executeOnce(envelope, CONSUMER_GROUP, consumer::handleEvent);
        if (acknowledgment != null) {
          acknowledgment.acknowledge();
        }
      } catch (Exception ex) {
        log.error("Kafka CRM 메시지 처리 실패", ex);
        throw new IllegalStateException("Kafka CRM 소비 오류", ex);
      }
    }
  }
}
