package io.corenexus.core.security;

import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;

/**
 * Security properties enforcing JWT/HMAC secret strength with fail-fast validation in strict profiles.
 */
@Slf4j
@Getter
@Setter
@ConfigurationProperties(prefix = "nexus.security")
public class NexusSecurityProperties implements EnvironmentAware {

  private static final int MIN_SECRET_BYTES = 32;
  private static final Set<String> STRICT_PROFILES = Set.of("docker", "prod", "staging");
  private static final Set<String> FORBIDDEN_DEFAULT_TOKENS = Set.of(
      "nexus_local_password", "change-me", "secret", "default-secret");
  private static final String DEV_ONLY_JWT_SECRET =
      "nexus-dev-only-jwt-signing-key-2026-do-not-use-in-prod-32bytes";
  private static final String DEV_ONLY_HMAC_SECRET =
      "nexus-dev-only-hmac-signing-key-2026-do-not-use-in-prod-32bytes";

  private Environment environment;

  private boolean enabled = true;
  private boolean kafkaHmacRequired = true;
  private String jwtSecret;
  private String internalHmacSecret;
  private String issuer = "corenexus-msa";
  private long accessTokenExpirationSeconds = 3600L;
  private long serviceTokenExpirationSeconds = 60L;
  private long hmacMaxSkewSeconds = 60L;

  public NexusSecurityProperties() {
  }

  public NexusSecurityProperties(Environment environment) {
    this.environment = environment;
  }

  @Override
  public void setEnvironment(Environment environment) {
    this.environment = environment;
  }

  @PostConstruct
  public void validateAndResolveSecrets() {
    boolean strictMode = environment != null
        && Arrays.stream(environment.getActiveProfiles())
            .anyMatch(p -> STRICT_PROFILES.contains(p.toLowerCase()));

    if (strictMode) {
      validateStrictSecret("nexus.security.jwt-secret (NEXUS_JWT_SECRET)", jwtSecret);
      validateStrictSecret("nexus.security.internal-hmac-secret (NEXUS_INTERNAL_HMAC_SECRET)", internalHmacSecret);
      log.info("보안 시크릿 엄격 검증 완료 (Strict Profile 활성)");
      return;
    }

    if (isBlank(jwtSecret)) {
      this.jwtSecret = DEV_ONLY_JWT_SECRET;
      log.warn("로컬 개발 전용 JWT 키가 적용되었습니다. 운영/Docker 환경에서는 반드시 NEXUS_JWT_SECRET 환경변수를 설정하세요.");
    } else {
      validateStrictSecret("nexus.security.jwt-secret", jwtSecret);
    }

    if (isBlank(internalHmacSecret)) {
      this.internalHmacSecret = DEV_ONLY_HMAC_SECRET;
      log.warn("로컬 개발 전용 HMAC 키가 적용되었습니다. 운영/Docker 환경에서는 반드시 NEXUS_INTERNAL_HMAC_SECRET 환경변수를 설정하세요.");
    } else {
      validateStrictSecret("nexus.security.internal-hmac-secret", internalHmacSecret);
    }
  }

  private void validateStrictSecret(String name, String value) {
    if (isBlank(value)) {
      throw new IllegalStateException(name + " 가 설정되지 않아 서비스를 기동할 수 없습니다.");
    }
    String trimmed = value.trim();
    if (FORBIDDEN_DEFAULT_TOKENS.contains(trimmed.toLowerCase())) {
      throw new IllegalStateException(name + " 에 금지된 기본 패스워드 값이 사용되었습니다.");
    }
    if (trimmed.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
      throw new IllegalStateException(name + " 길이는 최소 32바이트(256-bit) 이상이어야 합니다.");
    }
  }

  private boolean isBlank(String value) {
    return value == null || value.isBlank();
  }
}
