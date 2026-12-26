package io.corenexus.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.corenexus.core.security.NexusJwtTokenProvider;
import io.corenexus.core.security.NexusSecurityProperties;
import io.corenexus.gateway.security.AuthTokenController;
import io.corenexus.gateway.security.CaffeineTokenBlacklistStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@TestPropertySource(properties = {
    "nexus.gateway.rate-limit.api-capacity=5",
    "nexus.gateway.rate-limit.api-refill-per-sec=1"
})
class NexusGatewaySecurityTest {

  private final WebTestClient webClient;
  private final NexusJwtTokenProvider tokenProvider;

  NexusGatewaySecurityTest(WebTestClient webClient, NexusJwtTokenProvider tokenProvider) {
    this.webClient = webClient;
    this.tokenProvider = tokenProvider;
  }

  @Test
  @DisplayName("Gateway는 무인증 요청을 401로 차단하고 로그인 토큰·보안헤더·RBAC·RateLimit을 적용한다")
  void gateway_enforcesJwtRbacHeadersAndRateLimiting() {
    webClient.get().uri("/api/v1/orders")
        .exchange()
        .expectStatus().isUnauthorized()
        .expectHeader().valueEquals("X-Content-Type-Options", "nosniff")
        .expectHeader().valueEquals("X-Frame-Options", "DENY")
        .expectHeader().valueEquals("Strict-Transport-Security", "max-age=31536000; includeSubDomains")
        .expectHeader().valueEquals("Content-Security-Policy", "default-src 'self'");

    // Spoofed or direct /internal route must be blocked at Gateway
    webClient.post().uri("/internal/events")
        .exchange()
        .expectStatus().isForbidden();

    // Non-admin role attempting messaging replay must receive 403 Forbidden
    String agentToken = tokenProvider.generateAccessToken("agent1", java.util.List.of("ROLE_AGENT"));
    webClient.post().uri("/api/v1/msa/order/messaging/outbox/EVT-1/replay")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken)
        .exchange()
        .expectStatus().isForbidden();

    // Valid login issues JWT Bearer token
    webClient.post().uri("/api/v1/auth/login")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{\"username\":\"admin1\",\"password\":\"nexus-demo-2026!\"}")
        .exchange()
        .expectStatus().isOk()
        .expectBody()
        .jsonPath("$.data.accessToken").isNotEmpty()
        .jsonPath("$.data.roles[0]").isEqualTo("ROLE_ADMIN");

    // Bursting beyond capacity=5 triggers 429 Too Many Requests
    int gotTooManyRequests = 0;
    for (int i = 0; i < 8; i++) {
      int status = webClient.get().uri("/api/v1/msa/topology")
          .exchange()
          .returnResult(String.class)
          .getStatus()
          .value();
      if (status == 429) {
        gotTooManyRequests++;
      }
    }
    assertThat(gotTooManyRequests).isGreaterThan(0);
  }

  @Test
  @DisplayName("strict 프로필(docker/prod/staging)에서 NEXUS_DEMO_PASSCODE 미설정 시 기동을 거부한다")
  void strictProfile_rejectsMissingDemoPasscode() {
    MockEnvironment dockerEnv = new MockEnvironment().withProperty("dummy", "1");
    dockerEnv.setActiveProfiles("docker");
    NexusSecurityProperties props = new NexusSecurityProperties(dockerEnv);
    assertThatThrownBy(() -> new AuthTokenController(
        tokenProvider, props, new BCryptPasswordEncoder(4), dockerEnv, new CaffeineTokenBlacklistStore()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("NEXUS_DEMO_PASSCODE");
  }
}
