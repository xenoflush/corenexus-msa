package io.corenexus.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.corenexus.catalog.service.CatalogDomainService;
import io.corenexus.catalog.service.CatalogDomainService.CreateOfferingCmd;
import io.corenexus.catalog.service.CatalogDomainService.CreatePartnerCmd;
import io.corenexus.catalog.service.CatalogDomainService.CreateProductCmd;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.messaging.OutboxEventRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:catalog_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password="
})
@Transactional
class CatalogServiceIntegrationTest {

  private final CatalogDomainService catalogService;
  private final OutboxEventRepository outboxRepository;

  CatalogServiceIntegrationTest(
      CatalogDomainService catalogService,
      OutboxEventRepository outboxRepository
  ) {
    this.catalogService = catalogService;
    this.outboxRepository = outboxRepository;
  }

  @Test
  @DisplayName("상품/오퍼링/파트너 등록 시 각각 Outbox 이벤트가 원자적으로 적재되고 비정상 입력은 거부된다")
  void catalogOperations_publishOutboxAtomicallyAndValidateBounds() {
    catalogService.createProduct(new CreateProductCmd(
        "CAT-5G", "테스트 5G", "WIRELESS", new BigDecimal("70000"), "CFS-5G", "RFS-5G"));
    catalogService.createOffering(new CreateOfferingCmd(
        "CAT-OFF", "25% 할인", "CAT-5G", new BigDecimal("25.00"),
        LocalDate.now().minusDays(1), LocalDate.now().plusDays(10)));
    catalogService.createPartner(new CreatePartnerCmd(
        "CAT-PTN", "테스트파트너", "AGENCY", new BigDecimal("7.50")));

    assertThat(outboxRepository.findTop100ByOrderByCreatedAtDesc())
        .extracting("eventType")
        .contains("ProductUpsertedPayload", "OfferingUpsertedPayload", "PartnerUpsertedPayload");

    assertThatThrownBy(() -> catalogService.createOffering(new CreateOfferingCmd(
        "BAD-OFF", "초과", "*", new BigDecimal("120.00"), LocalDate.now(), LocalDate.now().plusDays(1))))
        .isInstanceOf(BusinessException.class);
  }
}
