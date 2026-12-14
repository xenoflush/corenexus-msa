package io.corenexus.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class InternalEventHmacSignerTest {

  @Test
  @DisplayName("HMAC-SHA256 서명은 정상 페이로드를 통과시키고 변조·만료·Strict 프로필 취약 시크릿을 거부한다")
  void hmacSigner_validatesSignatureTimestampAndStrictSecrets() {
    MockEnvironment localEnv = new MockEnvironment().withProperty("spring.profiles.active", "local");
    NexusSecurityProperties props = new NexusSecurityProperties(localEnv);
    props.validateAndResolveSecrets();

    InternalEventHmacSigner signer = new InternalEventHmacSigner(props);
    byte[] body = "{\"eventId\":\"E-1\"}".getBytes(StandardCharsets.UTF_8);
    long now = Instant.now().getEpochSecond();

    String sig = signer.sign(now, "E-1", "nexus.order.events", body);
    assertThat(signer.verify(String.valueOf(now), "E-1", "nexus.order.events", sig, body)).isTrue();

    // Tampered body or wrong signature must fail
    byte[] tampered = "{\"eventId\":\"E-2\"}".getBytes(StandardCharsets.UTF_8);
    assertThat(signer.verify(String.valueOf(now), "E-1", "nexus.order.events", sig, tampered)).isFalse();
    assertThat(signer.verify(String.valueOf(now), "E-1", "nexus.order.events", "wrong-sig", body)).isFalse();

    // Expired timestamp outside skew window must fail (replay protection)
    long expired = now - 120L;
    String expiredSig = signer.sign(expired, "E-1", "nexus.order.events", body);
    assertThat(signer.verify(String.valueOf(expired), "E-1", "nexus.order.events", expiredSig, body)).isFalse();

    // Strict profile rejects weak or missing secrets fail-fast
    MockEnvironment dockerEnv = new MockEnvironment();
    dockerEnv.setActiveProfiles("docker");
    NexusSecurityProperties strictProps = new NexusSecurityProperties(dockerEnv);
    strictProps.setJwtSecret("nexus_local_password");
    strictProps.setInternalHmacSecret("short");
    assertThatThrownBy(strictProps::validateAndResolveSecrets)
        .isInstanceOf(IllegalStateException.class);
  }
}
