package io.corenexus.core.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.corenexus.core.api.ApiResponse;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.security.NexusJwtTokenProvider.NexusPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates Bearer JWT tokens for stateless servlet microservices.
 */
@Slf4j
public class JwtAuthenticationFilter extends OncePerRequestFilter {

  private static final String BEARER_PREFIX = "Bearer ";

  private final NexusJwtTokenProvider tokenProvider;
  private final ObjectMapper objectMapper;

  public JwtAuthenticationFilter(NexusJwtTokenProvider tokenProvider, ObjectMapper objectMapper) {
    this.tokenProvider = tokenProvider;
    this.objectMapper = objectMapper;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String uri = request.getRequestURI();
    return "/internal/events".equals(uri)
        || "/actuator/health".equals(uri)
        || uri.startsWith("/actuator/health/")
        || "/actuator/info".equals(uri);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request,
      HttpServletResponse response,
      FilterChain filterChain
  ) throws ServletException, IOException {
    String header = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (header != null && !header.isBlank()) {
      if (!header.startsWith(BEARER_PREFIX)) {
        writeUnauthorized(response, "지원하지 않는 Authorization 헤더 형식입니다.");
        return;
      }
      String token = header.substring(BEARER_PREFIX.length()).trim();
      try {
        NexusPrincipal principal = tokenProvider.parseAndValidate(token);
        List<SimpleGrantedAuthority> authorities = principal.roles().stream()
            .map(role -> role.startsWith("ROLE_") ? role : "ROLE_" + role)
            .map(SimpleGrantedAuthority::new)
            .toList();
        UsernamePasswordAuthenticationToken authentication =
            new UsernamePasswordAuthenticationToken(principal.username(), token, authorities);
        SecurityContextHolder.getContext().setAuthentication(authentication);
      } catch (Exception ex) {
        SecurityContextHolder.clearContext();
        log.warn("JWT 인증 검증 실패 - uri: {}, reason: {}", request.getRequestURI(), ex.getMessage());
        writeUnauthorized(response, "유효하지 않거나 만료된 인증 토큰입니다.");
        return;
      }
    }
    filterChain.doFilter(request, response);
  }

  private void writeUnauthorized(HttpServletResponse response, String message) throws IOException {
    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.getWriter().write(
        objectMapper.writeValueAsString(ApiResponse.error(ErrorCode.UNAUTHORIZED.getCode(), message)));
  }
}
