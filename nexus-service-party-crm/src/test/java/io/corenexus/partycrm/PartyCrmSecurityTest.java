package io.corenexus.partycrm;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.corenexus.core.security.NexusJwtTokenProvider;
import java.util.List;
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

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:partycrm_sec_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password="
})
class PartyCrmSecurityTest {

  private final MockMvc mockMvc;
  private final NexusJwtTokenProvider tokenProvider;

  PartyCrmSecurityTest(MockMvc mockMvc, NexusJwtTokenProvider tokenProvider) {
    this.mockMvc = mockMvc;
    this.tokenProvider = tokenProvider;
  }

  @Test
  @DisplayName("Party-CRM은 무인증(401)·비권한(403)을 차단하고 입력 형식 검증 및 PII 마스킹을 강제한다")
  void partyCrm_enforcesAuthValidationAndPiiMasking() throws Exception {
    mockMvc.perform(get("/api/v1/parties"))
        .andExpect(status().isUnauthorized());

    String billingToken = tokenProvider.generateAccessToken("billing1", List.of("ROLE_BILLING_ADMIN"));
    String agentToken = tokenProvider.generateAccessToken("agent1", List.of("ROLE_AGENT"));

    mockMvc.perform(post("/api/v1/parties")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + billingToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"partyType\":\"INDIVIDUAL\",\"partyName\":\"이권한\",\"identifierNo\":\"920101-1234567\",\"phoneNumber\":\"010-1234-5678\"}"))
        .andExpect(status().isForbidden());

    // Invalid phone pattern rejected with 400
    mockMvc.perform(post("/api/v1/parties")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"partyType\":\"INDIVIDUAL\",\"partyName\":\"오입력\",\"identifierNo\":\"920101-1234567\",\"phoneNumber\":\"not-a-phone\"}"))
        .andExpect(status().isBadRequest());

    mockMvc.perform(post("/api/v1/parties")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"partyType\":\"INDIVIDUAL\",\"partyName\":\"김보안\",\"identifierNo\":\"920101-1234567\",\"phoneNumber\":\"010-1234-5678\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.maskedPhone").value("010-****-5678"))
        .andExpect(jsonPath("$.data.maskedIdNo").value("920101-1******"));
  }
}
