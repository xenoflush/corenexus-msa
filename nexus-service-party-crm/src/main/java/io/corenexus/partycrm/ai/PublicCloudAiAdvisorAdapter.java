package io.corenexus.partycrm.ai;

import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import java.time.Duration;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.ParameterizedTypeReference;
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

  private final RestClient cloudAiClient;

  public PublicCloudAiAdvisorAdapter(
      @Value("${nexus.cloud-ai.endpoint:http://localhost:9900}") String endpoint
  ) {
    JdkClientHttpRequestFactory rf = new JdkClientHttpRequestFactory();
    rf.setReadTimeout(Duration.ofSeconds(4));
    this.cloudAiClient = RestClient.builder()
        .baseUrl(endpoint)
        .requestFactory(rf)
        .build();
  }

  @Override
  public String providerName() {
    return "AWS_CLOUD_AI";
  }

  @Override
  public List<PlanRecommendation> recommendPlans(AnonymizedCustomerContext context) {
    try {
      return cloudAiClient.post()
          .uri("/v1/recommendations/plans")
          .contentType(MediaType.APPLICATION_JSON)
          .body(context)
          .retrieve()
          .body(new ParameterizedTypeReference<>() {});
    } catch (Exception ex) {
      log.error("퍼블릭 클라우드 AI 추천 호출 실패 - pseudonym: {}", context.pseudonymKey(), ex);
      throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "클라우드 AI 추천 서비스 응답 지연");
    }
  }

  @Override
  public TicketAssistResult assistTicket(AnonymizedTicketContext context) {
    try {
      return cloudAiClient.post()
          .uri("/v1/assist/ticket")
          .contentType(MediaType.APPLICATION_JSON)
          .body(context)
          .retrieve()
          .body(TicketAssistResult.class);
    } catch (Exception ex) {
      log.error("퍼블릭 클라우드 AI 상담 어시스트 실패 - pseudonym: {}", context.pseudonymKey(), ex);
      throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "클라우드 AI 상담 서비스 응답 지연");
    }
  }
}
