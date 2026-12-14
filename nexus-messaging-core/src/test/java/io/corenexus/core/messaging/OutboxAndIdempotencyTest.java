package io.corenexus.core.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.exception.BusinessException;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(MockitoExtension.class)
class OutboxAndIdempotencyTest {

  @Mock private OutboxEventRepository outboxRepository;
  @Mock private DeadLetterEventRepository deadLetterRepository;
  @Mock private ProcessedEventRepository processedEventRepository;
  @Mock private EventDispatchTransport dispatchTransport;
  @Mock private ObjectProvider<PlatformTransactionManager> txManagerProvider;

  @Test
  @DisplayName("Outbox 재시도 한도 초과 시 DEAD_LETTER로 전이되고 Replay 시 정상 발행된다")
  void outboxRelay_movesToDlqAfterMaxRetriesAndRecoversOnReplay() {
    NexusMessagingProperties props = new NexusMessagingProperties();
    props.setMaxRetries(2);
    OutboxStateCoordinator coordinator = new OutboxStateCoordinator(outboxRepository, deadLetterRepository, props);
    OutboxRelayService relay = new OutboxRelayService(outboxRepository, coordinator, dispatchTransport);

    OutboxEvent event = new OutboxEvent(
        "EVT-1", "PRODUCT_ORDER", "ORD-1", "nexus.order.events", "ServiceActivatedPayload", "{}", "tr-1");
    when(outboxRepository.claimForProcessing(anyString(), anyString(), any(), any())).thenReturn(1);
    when(outboxRepository.findById("EVT-1")).thenReturn(Optional.of(event));
    when(outboxRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(outboxRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
    when(deadLetterRepository.existsByOriginalEventIdAndDlqStatus("EVT-1", "OPEN")).thenReturn(false);

    doThrow(new RuntimeException("Broker unavailable")).when(dispatchTransport).dispatch(any());
    relay.dispatchSingleById("EVT-1");
    assertThat(event.getOutboxStatus()).isEqualTo("PENDING");
    assertThat(event.getRetryCount()).isEqualTo(1);

    relay.dispatchSingleById("EVT-1");
    assertThat(event.getOutboxStatus()).isEqualTo("DEAD_LETTER");

    doNothing().when(dispatchTransport).dispatch(any());
    OutboxEvent replayed = relay.replayOutboxEvent("EVT-1");
    assertThat(replayed.getOutboxStatus()).isEqualTo("PUBLISHED");
  }

  @Test
  @DisplayName("IdempotentEventExecutor는 원자적 선점으로 중복 실행을 차단하고 DLQ 재처리 실패 사유를 별도 트랜잭션에 보존한다")
  void idempotentExecutor_deduplicatesAndPersistsDlqFailure() {
    LocalProcessedEventClaimer claimer = new LocalProcessedEventClaimer(processedEventRepository, txManagerProvider);
    DeadLetterStateUpdater dlqUpdater = new DeadLetterStateUpdater(deadLetterRepository);
    IdempotentEventExecutor executor = new IdempotentEventExecutor(
        claimer, deadLetterRepository, dlqUpdater);
    EventEnvelope envelope = new EventEnvelope(
        "EVT-DUP", "ServiceActivatedPayload", "ORDER", "ORD-1", "nexus.order.events", "tr-1", Instant.now(), "{}");

    AtomicInteger runs = new AtomicInteger(0);
    when(processedEventRepository.existsById("EVT-DUP")).thenReturn(false, true);

    boolean first = executor.executeOnce(envelope, "billing-group", env -> runs.incrementAndGet());
    boolean second = executor.executeOnce(envelope, "billing-group", env -> runs.incrementAndGet());

    assertThat(first).isTrue();
    assertThat(second).isFalse();
    assertThat(runs.get()).isEqualTo(1);

    DeadLetterEvent dlq = new DeadLetterEvent(
        "EVT-DLQ", "nexus.order.events", "ORD-2", "ServiceActivatedPayload", "{}", "initial fail");
    when(deadLetterRepository.findById(99L)).thenReturn(Optional.of(dlq));
    when(deadLetterRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(processedEventRepository.existsById("EVT-DLQ")).thenReturn(false);

    assertThatThrownBy(() -> executor.replayDeadLetter(99L, env -> {
      throw new IllegalStateException("still broken");
    }, "billing-group")).isInstanceOf(BusinessException.class);
    assertThat(dlq.getDlqStatus()).isEqualTo("OPEN");
    assertThat(dlq.getErrorMessage()).contains("still broken");
    verify(deadLetterRepository).save(dlq);

    DeadLetterEvent resolved = executor.replayDeadLetter(99L, env -> {}, "billing-group");
    assertThat(resolved.getDlqStatus()).isEqualTo("RESOLVED");
  }
}
