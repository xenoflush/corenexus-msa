package io.corenexus.gateway.security;

import io.corenexus.core.api.ApiResponse;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.security.NexusJwtTokenProvider;
import io.corenexus.core.security.NexusJwtTokenProvider.NexusPrincipal;
import io.corenexus.core.security.NexusSecurityProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Issues Stateless JWT Bearer tokens and verifies active caller identity at Gateway edge.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/auth")
public class AuthTokenController {

  private static final Set<String> STRICT_PROFILES = Set.of("docker", "prod", "staging");
  private static final String DEV_ONLY_DEMO_PASSCODE = "nexus-demo-2026!";
  private static final int MIN_STRICT_PASSCODE_LENGTH = 12;

  private final NexusJwtTokenProvider tokenProvider;
  private final NexusSecurityProperties securityProperties;
  private final PasswordEncoder passwordEncoder;
  private final Map<String, RoleUser> userRegistry;

  public AuthTokenController(
      NexusJwtTokenProvider tokenProvider,
      NexusSecurityProperties securityProperties,
      PasswordEncoder passwordEncoder,
      Environment environment
  ) {
    this.tokenProvider = tokenProvider;
    this.securityProperties = securityProperties;
    this.passwordEncoder = passwordEncoder;
    String demoSecret = resolveDemoPasscode(environment);
    String encoded = passwordEncoder.encode(demoSecret);
    this.userRegistry = Map.of(
        "agent1", new RoleUser("agent1", "김상담(청약상담사)", encoded, List.of("ROLE_AGENT")),
        "engineer1", new RoleUser("engineer1", "박개통(현장엔지니어)", encoded, List.of("ROLE_ENGINEER")),
        "billing1", new RoleUser("billing1", "이정산(과금담당자)", encoded, List.of("ROLE_BILLING_ADMIN")),
        "admin1", new RoleUser("admin1", "최관리(시스템운영자)", encoded, List.of("ROLE_ADMIN"))
    );
  }

  @PostMapping("/login")
  public ResponseEntity<ApiResponse<?>> login(@Valid @RequestBody LoginRequest request) {
    String username = request.username().trim().toLowerCase();
    RoleUser user = userRegistry.get(username);
    if (user == null || !passwordEncoder.matches(request.password(), user.passwordHash())) {
      log.warn("로그인 실패 - username: {}", username);
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
          .body(ApiResponse.error(ErrorCode.UNAUTHORIZED.getCode(), "아이디 또는 비밀번호가 올바르지 않습니다."));
    }
    String token = tokenProvider.generateAccessToken(user.username(), user.roles());
    log.info("JWT 로그인 성공 - username: {}, roles: {}", user.username(), user.roles());
    return ResponseEntity.ok(ApiResponse.ok(new AuthTokenView(
        token,
        "Bearer",
        securityProperties.getAccessTokenExpirationSeconds(),
        user.username(),
        user.displayName(),
        user.roles()
    )));
  }

  @GetMapping("/me")
  public ResponseEntity<ApiResponse<?>> currentPrincipal(
      @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authHeader
  ) {
    if (authHeader == null || !authHeader.startsWith("Bearer ")) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
          .body(ApiResponse.error(ErrorCode.UNAUTHORIZED.getCode(), ErrorCode.UNAUTHORIZED.getDefaultMessage()));
    }
    try {
      NexusPrincipal principal = tokenProvider.parseAndValidate(authHeader.substring(7).trim());
      return ResponseEntity.ok(ApiResponse.ok(principal));
    } catch (Exception ex) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
          .body(ApiResponse.error(ErrorCode.UNAUTHORIZED.getCode(), ErrorCode.UNAUTHORIZED.getDefaultMessage()));
    }
  }

  private static String resolveDemoPasscode(Environment environment) {
    String configured = System.getenv("NEXUS_DEMO_PASSCODE");
    boolean strict = Arrays.stream(environment.getActiveProfiles())
        .anyMatch(p -> STRICT_PROFILES.contains(p.toLowerCase()));
    boolean blank = configured == null || configured.isBlank();
    if (strict && (blank || DEV_ONLY_DEMO_PASSCODE.equals(configured)
        || configured.length() < MIN_STRICT_PASSCODE_LENGTH)) {
      throw new IllegalStateException(
          "NEXUS_DEMO_PASSCODE 는 strict 프로필에서 12자 이상 별도 값으로 반드시 설정해야 합니다.");
    }
    if (blank) {
      log.warn("로컬 개발 전용 데모 패스코드가 적용되었습니다. 운영/Docker 환경에서는 NEXUS_DEMO_PASSCODE 를 설정하세요.");
      return DEV_ONLY_DEMO_PASSCODE;
    }
    return configured;
  }

  private record RoleUser(String username, String displayName, String passwordHash, List<String> roles) {}

  public record LoginRequest(
      @NotBlank @Size(max = 50) String username,
      @NotBlank @Size(max = 100) String password
  ) {}

  public record AuthTokenView(
      String accessToken,
      String tokenType,
      long expiresInSeconds,
      String username,
      String displayName,
      List<String> roles
  ) {}
}
