package io.corenexus.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.test.context.TestConstructor;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class NexusGatewayRoutesTest {

  private final RouteLocator routeLocator;

  NexusGatewayRoutesTest(RouteLocator routeLocator) {
    this.routeLocator = routeLocator;
  }

  @Test
  @DisplayName("Gateway는 4개 Bounded-Context 서비스 및 메시징 모니터 라우트 8개를 정상 로딩한다")
  void gatewayRoutes_areConfigured() {
    long routeCount = routeLocator.getRoutes().count().block();
    assertThat(routeCount).isEqualTo(8L);
  }
}
