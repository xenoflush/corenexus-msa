package io.corenexus.partycrm.ai;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * AWS/Public Cloud AI advisor adapter invoked strictly with zero-PII anonymized contexts.
 */
@Slf4j
@Component
@Profile("cloud-ai")
public class PublicCloudAiAdvisorAdapter implements AiAdvisorPort {

  private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "[::1]");
  private static final Set<String> BLOCKED_HOSTS = Set.of(
      "metadata.google.internal", "metadata.goog", "169.254.169.254", "100.100.100.200", "0.0.0.0");

  private final RestClient cloudAiClient;
  private final AiAdvisorPort localFallback = new LocalRuleBasedAiAdvisorAdapter();

  public PublicCloudAiAdvisorAdapter(
      @Value("${nexus.cloud-ai.endpoint:http://localhost:9900}") String endpoint,
      @Value("${nexus.cloud-ai.api-key:}") String apiKey
  ) {
    URI validatedUri = validateEndpoint(endpoint);
    HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(2))
        .build();
    JdkClientHttpRequestFactory rf = new JdkClientHttpRequestFactory(httpClient);
    rf.setReadTimeout(Duration.ofSeconds(4));

    RestClient.Builder builder = RestClient.builder()
        .baseUrl(validatedUri.toString())
        .requestFactory(rf);
    if (apiKey != null && !apiKey.isBlank()) {
      builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey.trim());
    }
    cloudAiClient = builder.build();
  }

  @Override
  public String providerName() {
    return "AWS_CLOUD_AI";
  }

  @Override
  public List<PlanRecommendation> recommendPlans(AnonymizedCustomerContext context) {
    try {
      List<PlanRecommendation> response = cloudAiClient.post()
          .uri("/v1/recommendations/plans")
          .contentType(MediaType.APPLICATION_JSON)
          .body(context)
          .retrieve()
          .body(new ParameterizedTypeReference<>() {});
      if (response == null) {
        log.warn("퍼블릭 클라우드 AI 추천 응답이 비어 있어 로컬 폴백 사용 - pseudonym: {}", context.pseudonymKey());
        return localFallback.recommendPlans(context);
      }
      return response;
    } catch (Exception ex) {
      log.warn("퍼블릭 클라우드 AI 추천 장애로 로컬 규칙 폴백 전환 - pseudonym: {}, reason: {}",
          context.pseudonymKey(), ex.getMessage());
      return localFallback.recommendPlans(context);
    }
  }

  @Override
  public TicketAssistResult assistTicket(AnonymizedTicketContext context) {
    try {
      TicketAssistResult response = cloudAiClient.post()
          .uri("/v1/assist/ticket")
          .contentType(MediaType.APPLICATION_JSON)
          .body(context)
          .retrieve()
          .body(TicketAssistResult.class);
      if (response == null) {
        log.warn("퍼블릭 클라우드 AI 상담 응답이 비어 있어 로컬 폴백 사용 - pseudonym: {}", context.pseudonymKey());
        return localFallback.assistTicket(context);
      }
      return response;
    } catch (Exception ex) {
      log.warn("퍼블릭 클라우드 AI 상담 장애로 로컬 규칙 폴백 전환 - pseudonym: {}, reason: {}",
          context.pseudonymKey(), ex.getMessage());
      return localFallback.assistTicket(context);
    }
  }

  private URI validateEndpoint(String rawEndpoint) {
    URI uri;
    String scheme;
    String host;
    if (rawEndpoint == null || rawEndpoint.isBlank()) {
      throw new IllegalArgumentException("nexus.cloud-ai.endpoint 값이 비어 있습니다.");
    }
    try {
      uri = URI.create(rawEndpoint.trim());
    } catch (IllegalArgumentException ex) {
      throw new IllegalArgumentException("유효하지 않은 클라우드 AI 엔드포인트 URI입니다.", ex);
    }
    if (uri.getUserInfo() != null) {
      throw new IllegalArgumentException("클라우드 AI 엔드포인트에 인증 정보(userinfo)를 포함할 수 없습니다.");
    }
    scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
    host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
    if (host.isBlank()) {
      throw new IllegalArgumentException("클라우드 AI 엔드포인트 호스트가 비어 있습니다.");
    }
    if (BLOCKED_HOSTS.contains(host) || host.startsWith("169.254.") || host.startsWith("fe80:") || host.startsWith("0.")) {
      throw new IllegalArgumentException("SSRF 방어 정책에 의해 차단된 메타데이터/링크로컬 호스트입니다: " + host);
    }
    if (!"https".equals(scheme) && !("http".equals(scheme) && LOCAL_HOSTS.contains(host))) {
      throw new IllegalArgumentException("클라우드 AI 엔드포인트는 HTTPS만 허용됩니다(로컬 테스트 제외): " + scheme);
    }
    return uri;
  }
}
