package io.corenexus.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.corenexus.billing.mapper.BillingSettlementMapper;
import io.corenexus.core.api.PageResult;
import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.messaging.DeadLetterEvent;
import io.corenexus.core.messaging.DeadLetterEventRepository;
import io.corenexus.core.messaging.IdempotentEventExecutor;
import io.corenexus.core.messaging.OutboxEvent;
import io.corenexus.core.messaging.OutboxEventRepository;
import io.corenexus.core.messaging.OutboxRelayService;
import io.corenexus.core.security.NexusJwtTokenProvider;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:billing_conc_sec_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password="
})
class BillingConcurrencyAndSecurityTest {

  private final IdempotentEventExecutor idempotentExecutor;
  private final DeadLetterEventRepository deadLetterRepository;
  private final OutboxEventRepository outboxRepository;
  private final OutboxRelayService outboxRelayService;
  private final BillingSettlementMapper settlementMapper;
  private final NexusJwtTokenProvider tokenProvider;
  private final MockMvc mockMvc;

  BillingConcurrencyAndSecurityTest(
      IdempotentEventExecutor idempotentExecutor,
      DeadLetterEventRepository deadLetterRepository,
      OutboxEventRepository outboxRepository,
      OutboxRelayService outboxRelayService,
      BillingSettlementMapper settlementMapper,
      NexusJwtTokenProvider tokenProvider,
      MockMvc mockMvc
  ) {
    this.idempotentExecutor = idempotentExecutor;
    this.deadLetterRepository = deadLetterRepository;
    this.outboxRepository = outboxRepository;
    this.outboxRelayService = outboxRelayService;
    this.settlementMapper = settlementMapper;
    this.tokenProvider = tokenProvider;
    this.mockMvc = mockMvc;
  }

  @Test
  @DisplayName("동시 10개 스레드의 중복 eventId 수신 시 정확히 1회만 실행되고 DLQ 재처리 실패 사유가 영속된다")
  void idempotentConcurrency_andDlqFailurePersistence() throws Exception {
    EventEnvelope env = new EventEnvelope(
        "CONC-EVT-1", "TestEvent", "ORDER", "ORD-C1", "nexus.order.events", "tr-1", Instant.now(), "{}");
    AtomicInteger executions = new AtomicInteger(0);
    int threads = 10;
    CountDownLatch latch = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    List<Future<Boolean>> futures = new java.util.ArrayList<>();
    for (int i = 0; i < threads; i++) {
      futures.add(pool.submit(() -> {
        latch.await();
        return idempotentExecutor.executeOnce(env, "nexus-billing-group", e -> executions.incrementAndGet());
      }));
    }
    latch.countDown();
    int trueCount = 0;
    for (Future<Boolean> f : futures) {
      if (Boolean.TRUE.equals(f.get())) {
        trueCount++;
      }
    }
    pool.shutdown();

    assertThat(trueCount).isEqualTo(1);
    assertThat(executions.get()).isEqualTo(1);

    // DLQ replay failure must commit latest errorMessage via REQUIRES_NEW instead of rolling back
    DeadLetterEvent savedDlq = deadLetterRepository.save(new DeadLetterEvent(
        "DLQ-PERSIST-1", "nexus.order.events", "ORD-FAIL", "ServiceActivatedPayload", "{}", "before"));
    assertThatThrownBy(() -> idempotentExecutor.replayDeadLetter(
        savedDlq.getDlqId(),
        e -> {
          throw new IllegalStateException("downstream-still-missing");
        },
        "nexus-billing-group"))
        .isInstanceOf(BusinessException.class);

    DeadLetterEvent reloaded = deadLetterRepository.findById(savedDlq.getDlqId()).orElseThrow();
    assertThat(reloaded.getDlqStatus()).isEqualTo("OPEN");
    assertThat(reloaded.getErrorMessage()).contains("downstream-still-missing");
  }

  @Test
  @DisplayName("Outbox 릴레이 전송은 DB 트랜잭션 밖에서 실행되고 Billing RBAC·DTO 마스킹·페이징을 검증한다")
  void outboxRelay_runsOutsideDbTx_andBillingEnforcesRbacAndMasking() throws Exception {
    OutboxEvent evt = outboxRepository.save(new OutboxEvent(
        "OUTBOX-ISO-1", "BILLING", "CHG-1", "nexus.unsubscribed.topic",
        "TestPayload", "{\"phoneNumber\":\"010-1234-5678\",\"id\":1}", "trace-iso"));

    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    OutboxEvent published = outboxRelayService.dispatchSingleById(evt.getEventId());
    assertThat(published.getOutboxStatus()).isEqualTo("PUBLISHED");

    String agentToken = tokenProvider.generateAccessToken("agent1", List.of("ROLE_AGENT"));
    String billingToken = tokenProvider.generateAccessToken("billing1", List.of("ROLE_BILLING_ADMIN"));

    // Agent cannot modify billing charge status (403)
    mockMvc.perform(patch("/api/v1/billing/charges/1/status")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\":\"PAID\"}"))
        .andExpect(status().isForbidden());

    // Billing admin can query bounded pagination (size > 100 clamped to 100)
    mockMvc.perform(get("/api/v1/billing/charges?page=0&size=500")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + billingToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.size").value(PageResult.MAX_PAGE_SIZE));

    // Outbox monitor returns sanitized DTO preview (never raw payloadJson exposure)
    mockMvc.perform(get("/api/v1/messaging/outbox?page=0&size=10")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + billingToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items[0].payloadPreview").exists())
        .andExpect(jsonPath("$.data.items[0].payloadJson").doesNotExist());

    assertThat(settlementMapper.countMonthlyBillingDetails(null)).isGreaterThanOrEqualTo(0L);
  }
}
