package io.corenexus.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Date: 2026-12-26
 * Author: JaeHwan
 * Purpose: 로그아웃 JWT JTI 폐기 및 계정별 연속 실패 잠금(429) 보안 강화 회귀 검증
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@TestPropertySource(properties = {
    "nexus.gateway.rate-limit.api-capacity=50",
    "nexus.gateway.rate-limit.api-refill-per-sec=50",
    "nexus.gateway.rate-limit.login-capacity=50",
    "nexus.gateway.rate-limit.login-refill-per-min=50"
})
class NexusAuthHardeningTest {

  private final WebTestClient webClient;
  private final ObjectMapper objectMapper;

  NexusAuthHardeningTest(WebTestClient webClient, ObjectMapper objectMapper) {
    this.webClient = webClient;
    this.objectMapper = objectMapper;
  }

  @Test
  @DisplayName("로그아웃 시 JWT JTI가 즉시 블랙리스트에 등록되어 재사용 요청이 401로 차단된다")
  void logout_revokesTokenImmediately() throws Exception {
    byte[] loginBody = webClient.post().uri("/api/v1/auth/login")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{\"username\":\"agent1\",\"password\":\"nexus-demo-2026!\"}")
        .exchange()
        .expectStatus().isOk()
        .expectBody()
        .returnResult()
        .getResponseBody();

    JsonNode root = objectMapper.readTree(loginBody);
    String token = root.path("data").path("accessToken").asText();
    assertThat(token).isNotBlank();

    webClient.get().uri("/api/v1/auth/me")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .exchange()
        .expectStatus().isOk();

    webClient.post().uri("/api/v1/auth/logout")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .exchange()
        .expectStatus().isOk();

    webClient.get().uri("/api/v1/orders")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .exchange()
        .expectStatus().isUnauthorized();
  }

  @Test
  @DisplayName("동일 계정으로 5회 연속 로그인 실패 시 계정이 잠겨 올바른 비밀번호에도 429를 반환한다")
  void login_locksAccountAfterFiveConsecutiveFailures() {
    for (int i = 0; i < 4; i++) {
      webClient.post().uri("/api/v1/auth/login")
          .contentType(MediaType.APPLICATION_JSON)
          .bodyValue("{\"username\":\"billing1\",\"password\":\"wrong-pass\"}")
          .exchange()
          .expectStatus().isUnauthorized();
    }

    webClient.post().uri("/api/v1/auth/login")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{\"username\":\"billing1\",\"password\":\"wrong-pass\"}")
        .exchange()
        .expectStatus().isEqualTo(429);

    webClient.post().uri("/api/v1/auth/login")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{\"username\":\"billing1\",\"password\":\"nexus-demo-2026!\"}")
        .exchange()
        .expectStatus().isEqualTo(429);
  }
}
