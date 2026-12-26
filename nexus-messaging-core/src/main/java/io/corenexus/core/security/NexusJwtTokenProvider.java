package io.corenexus.core.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Component;

/**
 * Stateless HS256 JWT token issuer and verifier shared between Gateway and backend services.
 */
@Component
public class NexusJwtTokenProvider {

  private final NexusSecurityProperties properties;

  public NexusJwtTokenProvider(NexusSecurityProperties properties) {
    this.properties = properties;
  }

  public String generateAccessToken(String username, List<String> roles) {
    return generateToken(username, roles, properties.getAccessTokenExpirationSeconds());
  }

  public String generateServiceToken(String serviceName) {
    return generateToken(serviceName, List.of("ROLE_SERVICE"), properties.getServiceTokenExpirationSeconds());
  }

  public NexusPrincipal parseAndValidate(String token) {
    TokenDetails details = parseDetailed(token);
    return new NexusPrincipal(details.username(), details.roles());
  }

  public TokenDetails parseDetailed(String token) {
    Claims claims = Jwts.parser()
        .verifyWith(signingKey())
        .requireIssuer(properties.getIssuer())
        .build()
        .parseSignedClaims(token)
        .getPayload();

    String subject = claims.getSubject();
    if (subject == null || subject.isBlank()) {
      throw new IllegalArgumentException("JWT subject is missing");
    }
    Object rawRoles = claims.get("roles");
    List<String> roles = rawRoles instanceof List<?> list
        ? list.stream().map(String::valueOf).toList()
        : List.of();
    Instant expiresAt = claims.getExpiration() == null
        ? Instant.now()
        : claims.getExpiration().toInstant();
    String jti = (claims.getId() == null || claims.getId().isBlank()) ? "" : claims.getId();
    return new TokenDetails(jti, subject, roles, expiresAt);
  }

  private String generateToken(String subject, List<String> roles, long ttlSeconds) {
    Instant now = Instant.now();
    return Jwts.builder()
        .id(UUID.randomUUID().toString())
        .issuer(properties.getIssuer())
        .subject(subject)
        .claim("roles", roles)
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plusSeconds(ttlSeconds)))
        .signWith(signingKey())
        .compact();
  }

  private SecretKey signingKey() {
    return Keys.hmacShaKeyFor(properties.getJwtSecret().getBytes(StandardCharsets.UTF_8));
  }

  public record NexusPrincipal(String username, List<String> roles) {}

  public record TokenDetails(String jti, String username, List<String> roles, Instant expiresAt) {}
}
