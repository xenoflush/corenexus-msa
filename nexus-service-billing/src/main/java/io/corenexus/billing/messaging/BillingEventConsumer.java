package io.corenexus.billing.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.corenexus.billing.service.BillingDomainService;
import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.event.EventTopics;
import io.corenexus.core.event.NexusEvents.OfferingUpsertedPayload;
import io.corenexus.core.event.NexusEvents.OrderCancelledPayload;
import io.corenexus.core.event.NexusEvents.OrderConvertedPayload;
import io.corenexus.core.event.NexusEvents.OrderSnapshotPayload;
import io.corenexus.core.event.NexusEvents.PartnerUpsertedPayload;
import io.corenexus.core.event.NexusEvents.PartyAccountUpsertedPayload;
import io.corenexus.core.event.NexusEvents.PartyUpsertedPayload;
import io.corenexus.core.event.NexusEvents.ProductPublishedPayload;
import io.corenexus.core.event.NexusEvents.ProductUpsertedPayload;
import io.corenexus.core.event.NexusEvents.ServiceActivatedPayload;
import io.corenexus.core.event.NexusEvents.UsageMeteredPayload;
import io.corenexus.core.messaging.IdempotentEventExecutor;
import io.corenexus.core.messaging.InternalEventHandler;
import io.corenexus.core.messaging.KafkaEventSignatureVerifier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Dual-Mode consumer feeding Billing's CQRS Read Models, initial charges, usage charges, and adjustments.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BillingEventConsumer implements InternalEventHandler {

  public static final String CONSUMER_GROUP = "nexus-billing-group";

  private final BillingDomainService billingService;
  private final ObjectMapper objectMapper;

  @Override
  public String consumerGroup() {
    return CONSUMER_GROUP;
  }

  @Override
  public void handleEvent(EventEnvelope envelope) {
    try {
      switch (envelope.eventType()) {
        case "PartyUpsertedPayload" ->
            billingService.upsertPartyRef(objectMapper.readValue(envelope.payloadJson(), PartyUpsertedPayload.class));
        case "PartyAccountUpsertedPayload" ->
            billingService.upsertBillingAccountRef(objectMapper.readValue(envelope.payloadJson(), PartyAccountUpsertedPayload.class));
        case "ProductUpsertedPayload" ->
            billingService.upsertProductRef(objectMapper.readValue(envelope.payloadJson(), ProductUpsertedPayload.class));
        case "ProductPublishedPayload" ->
            billingService.upsertPublishedProductRef(objectMapper.readValue(envelope.payloadJson(), ProductPublishedPayload.class));
        case "OfferingUpsertedPayload" ->
            billingService.upsertOfferingRef(objectMapper.readValue(envelope.payloadJson(), OfferingUpsertedPayload.class));
        case "PartnerUpsertedPayload" ->
            billingService.upsertPartnerRef(objectMapper.readValue(envelope.payloadJson(), PartnerUpsertedPayload.class));
        case "OrderSnapshotPayload" ->
            billingService.upsertOrderRef(objectMapper.readValue(envelope.payloadJson(), OrderSnapshotPayload.class));
        case "ServiceActivatedPayload" ->
            billingService.recordInitialCharge(objectMapper.readValue(envelope.payloadJson(), ServiceActivatedPayload.class));
        case "OrderCancelledPayload" ->
            billingService.recordCancelAdjustment(objectMapper.readValue(envelope.payloadJson(), OrderCancelledPayload.class));
        case "OrderConvertedPayload" ->
            billingService.recordConversionSettlement(objectMapper.readValue(envelope.payloadJson(), OrderConvertedPayload.class));
        case "UsageMeteredPayload" ->
            billingService.recordUsageCharge(objectMapper.readValue(envelope.payloadJson(), UsageMeteredPayload.class));
        default ->
            log.debug("Billing에서 미처리 이벤트 유형 무시: {}", envelope.eventType());
      }
    } catch (Exception ex) {
      throw new IllegalStateException("Billing 이벤트 처리 실패(" + envelope.eventType() + "): " + ex.getMessage(), ex);
    }
  }

  @Configuration
  @ConditionalOnProperty(name = "nexus.messaging.mode", havingValue = "kafka")
  public static class KafkaBillingConfiguration {

    @Bean
    public CommonErrorHandler billingKafkaErrorHandler(
        KafkaTemplate<String, String> kafkaTemplate,
        IdempotentEventExecutor idempotentExecutor,
        ObjectMapper objectMapper
    ) {
      DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate);
      ExponentialBackOff backOff = new ExponentialBackOff(500L, 2.0);
      backOff.setMaxAttempts(2);
      return new DefaultErrorHandler((record, ex) -> {
        try {
          EventEnvelope env = objectMapper.readValue(String.valueOf(record.value()), EventEnvelope.class);
          idempotentExecutor.recordDeadLetter(env, ex.getMessage());
        } catch (Exception parseEx) {
          log.error("Kafka DLQ 메타 저장 실패", parseEx);
        }
        recoverer.accept(record, ex);
      }, backOff);
    }
  }

  @Component
  @RequiredArgsConstructor
  @ConditionalOnProperty(name = "nexus.messaging.mode", havingValue = "kafka")
  public static class KafkaBillingListener {

    private final ObjectMapper objectMapper;
    private final IdempotentEventExecutor idempotentExecutor;
    private final BillingEventConsumer consumer;
    private final KafkaEventSignatureVerifier signatureVerifier;

    @KafkaListener(
        topics = {
            EventTopics.PARTY_EVENTS,
            EventTopics.CATALOG_EVENTS,
            EventTopics.ORDER_EVENTS,
            EventTopics.USAGE_EVENTS
        },
        groupId = CONSUMER_GROUP
    )
    public void onKafkaMessage(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
      try {
        EventEnvelope envelope = objectMapper.readValue(record.value(), EventEnvelope.class);
        signatureVerifier.verifyOrThrow(record, envelope);
        idempotentExecutor.executeOnce(envelope, CONSUMER_GROUP, consumer::handleEvent);
        if (acknowledgment != null) {
          acknowledgment.acknowledge();
        }
      } catch (Exception ex) {
        log.error("Kafka Billing 메시지 소비 실패", ex);
        throw new IllegalStateException("Billing Kafka 소비 실패", ex);
      }
    }
  }
}
