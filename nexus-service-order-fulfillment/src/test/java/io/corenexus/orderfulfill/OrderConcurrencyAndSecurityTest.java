package io.corenexus.orderfulfill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.corenexus.core.security.InternalEventHmacSigner;
import io.corenexus.core.security.NexusJwtTokenProvider;
import io.corenexus.orderfulfill.client.RemoteLookupPort;
import io.corenexus.orderfulfill.client.RemoteLookupPort.RemoteParty;
import io.corenexus.orderfulfill.client.RemoteLookupPort.RemoteProduct;
import io.corenexus.orderfulfill.domain.ProductOrder;
import io.corenexus.orderfulfill.repository.ProductOrderRepository;
import io.corenexus.orderfulfill.service.OrderFulfillmentService;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.CreateOrderCommand;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.OrderDetailView;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.ResourcePoolView;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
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
    "spring.datasource.url=jdbc:h2:mem:order_conc_sec_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password="
})
class OrderConcurrencyAndSecurityTest {

  private final OrderFulfillmentService orderService;
  private final ProductOrderRepository orderRepository;
  private final MockMvc mockMvc;
  private final NexusJwtTokenProvider tokenProvider;
  private final InternalEventHmacSigner hmacSigner;

  @MockBean
  private RemoteLookupPort remoteLookupPort;

  OrderConcurrencyAndSecurityTest(
      OrderFulfillmentService orderService,
      ProductOrderRepository orderRepository,
      MockMvc mockMvc,
      NexusJwtTokenProvider tokenProvider,
      InternalEventHmacSigner hmacSigner
  ) {
    this.orderService = orderService;
    this.orderRepository = orderRepository;
    this.mockMvc = mockMvc;
    this.tokenProvider = tokenProvider;
    this.hmacSigner = hmacSigner;
  }

  @Test
  @DisplayName("서블릿 JWT/RBAC, 서버 측 유선 검증 및 /internal/events HMAC 무결성 검사를 강제한다")
  void security_enforcesJwtRbacHmacAndServerValidation() throws Exception {
    mockMvc.perform(get("/api/v1/orders"))
        .andExpect(status().isUnauthorized());

    String engineerToken = tokenProvider.generateAccessToken("eng1", List.of("ROLE_ENGINEER"));
    String agentToken = tokenProvider.generateAccessToken("agent1", List.of("ROLE_AGENT"));

    mockMvc.perform(post("/api/v1/orders")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + engineerToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"idempotencyKey\":\"K1\",\"partyId\":1,\"productCode\":\"P1\",\"orderChannel\":\"WIRELESS\",\"orderType\":\"NEW\"}"))
        .andExpect(status().isForbidden());

    mockMvc.perform(post("/api/v1/fulfillment/tasks/1/complete")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken))
        .andExpect(status().isForbidden());

    // Tampered/missing HMAC on /internal/events must be rejected with 401
    String eventBody = "{\"eventId\":\"E-HMAC-1\",\"eventType\":\"Ping\",\"aggregateType\":\"T\",\"aggregateId\":\"1\",\"topicName\":\"nexus.order.events\",\"traceId\":\"t\",\"occurredAt\":\"2026-11-28T00:00:00Z\",\"payloadJson\":\"{}\"}";
    mockMvc.perform(post("/internal/events")
            .contentType(MediaType.APPLICATION_JSON)
            .content(eventBody))
        .andExpect(status().isUnauthorized());

    long now = Instant.now().getEpochSecond();
    String validSig = hmacSigner.sign(
        now, "E-HMAC-1", "nexus.order.events", eventBody.getBytes(StandardCharsets.UTF_8));
    mockMvc.perform(post("/internal/events")
            .contentType(MediaType.APPLICATION_JSON)
            .header(InternalEventHmacSigner.HEADER_TIMESTAMP, String.valueOf(now))
            .header(InternalEventHmacSigner.HEADER_EVENT_ID, "E-HMAC-1")
            .header(InternalEventHmacSigner.HEADER_TOPIC, "nexus.order.events")
            .header(InternalEventHmacSigner.HEADER_SIGNATURE, validSig)
            .content(eventBody))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true));

    // Invalid ZIP rejected server-side even when client claims lineCheckPass=true
    when(remoteLookupPort.fetchParty(1L)).thenReturn(new RemoteParty(1L, "김테스트", "ACTIVE", true));
    mockMvc.perform(post("/api/v1/orders")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {
                  "idempotencyKey": "BAD-ZIP-1",
                  "partyId": 1,
                  "productCode": "GIGA-1G",
                  "orderChannel": "WIRED",
                  "orderType": "NEW",
                  "wiredSpec": {
                    "installZip": "BADZIP",
                    "installAddress": "서울시 중구",
                    "preferredDate": "2099-12-31",
                    "cpeModelCode": "ONT-1",
                    "lineCheckPass": true
                  }
                }
                """))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("NEXUS-404"));
  }

  @Test
  @DisplayName("원격 조회는 DB 트랜잭션 밖에서 실행되고 동시 청약 시 중복 멱등키 및 자원 경합을 정확히 방어한다")
  void concurrency_isolatesRemoteTxHandlesIdempotencyRaceAndAvoidsResourceDoubleAlloc() throws Exception {
    AtomicBoolean txActiveDuringRemoteLookup = new AtomicBoolean(true);
    when(remoteLookupPort.fetchParty(10L)).thenAnswer(inv -> {
      txActiveDuringRemoteLookup.set(TransactionSynchronizationManager.isActualTransactionActive());
      return new RemoteParty(10L, "동시성고객", "ACTIVE", true);
    });
    when(remoteLookupPort.fetchProduct("5GX-CONC")).thenAnswer(inv -> {
      assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
      return new RemoteProduct("5GX-CONC", "5GX 동시성", "WIRELESS", new BigDecimal("80000"), "C1", "R1", true);
    });

    for (int i = 1; i <= 6; i++) {
      orderService.registerResource("MSISDN-CONC-0" + i, "MSISDN");
    }

    // 1. Same idempotencyKey submitted concurrently by 6 threads produces exactly 1 order
    int raceThreads = 6;
    CountDownLatch startLatch = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(8);
    List<Callable<OrderDetailView>> sameKeyTasks = new ArrayList<>();
    for (int i = 0; i < raceThreads; i++) {
      sameKeyTasks.add(() -> {
        startLatch.await();
        return orderService.createOrder(new CreateOrderCommand(
            "CONC-IDEM-KEY-1", 10L, "5GX-CONC", null, null, "WIRELESS", "NEW", null));
      });
    }
    startLatch.countDown();
    List<Future<OrderDetailView>> sameKeyFutures = sameKeyTasks.stream().map(pool::submit).toList();
    Set<String> orderNos = new java.util.HashSet<>();
    for (Future<OrderDetailView> f : sameKeyFutures) {
      orderNos.add(f.get().orderNo());
    }
    assertThat(txActiveDuringRemoteLookup.get()).isFalse();
    assertThat(orderNos).hasSize(1);
    List<ProductOrder> savedOrders = orderRepository.findAll().stream()
        .filter(o -> "CONC-IDEM-KEY-1".equals(o.getIdempotencyKey()))
        .toList();
    assertThat(savedOrders).hasSize(1);

    // 2. 5 distinct concurrent orders claim 5 distinct resources without conflict
    CountDownLatch resLatch = new CountDownLatch(1);
    List<Callable<OrderDetailView>> distinctTasks = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      final int idx = i;
      distinctTasks.add(() -> {
        resLatch.await();
        return orderService.createOrder(new CreateOrderCommand(
            "CONC-DISTINCT-" + idx, 10L, "5GX-CONC", null, null, "WIRELESS", "NEW", null));
      });
    }
    resLatch.countDown();
    List<Future<OrderDetailView>> distinctFutures = distinctTasks.stream().map(pool::submit).toList();
    for (Future<OrderDetailView> f : distinctFutures) {
      assertThat(f.get().orderStatus()).isEqualTo("COMPLETED");
    }
    List<ResourcePoolView> allResources = orderService.listResources(0, 50).items();
    long assignedCount = allResources.stream().filter(r -> "ASSIGNED".equals(r.allocStatus())).count();
    Set<String> assignedOrderNos = allResources.stream()
        .map(ResourcePoolView::assignedOrderNo)
        .filter(no -> no != null)
        .collect(Collectors.toSet());
    assertThat(assignedCount).isEqualTo(6L);
    assertThat(assignedOrderNos).hasSize(6);
    pool.shutdown();
  }
}
