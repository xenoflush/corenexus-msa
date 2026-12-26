package io.corenexus.core.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.corenexus.core.api.ApiResponse;
import io.corenexus.core.exception.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

/**
 * Shared Zero-Trust stateless SecurityFilterChain for all servlet microservices.
 */
@Configuration
@EnableMethodSecurity
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(name = "org.springframework.security.web.SecurityFilterChain")
public class NexusServletSecurityConfig {

  private static final Set<String> STRICT_PROFILES = Set.of("docker", "prod", "staging");

  @Bean
  public SecurityFilterChain nexusServletSecurityFilterChain(
      HttpSecurity http,
      NexusJwtTokenProvider tokenProvider,
      InternalEventHmacSigner hmacSigner,
      ObjectMapper objectMapper,
      Environment environment
  ) throws Exception {
    boolean strictMode = Arrays.stream(environment.getActiveProfiles())
        .anyMatch(p -> STRICT_PROFILES.contains(p.toLowerCase()));
    InternalEventHmacFilter hmacFilter = new InternalEventHmacFilter(hmacSigner, objectMapper);
    JwtAuthenticationFilter jwtFilter = new JwtAuthenticationFilter(tokenProvider, objectMapper);

    return http
        .csrf(AbstractHttpConfigurer::disable)
        .httpBasic(AbstractHttpConfigurer::disable)
        .formLogin(AbstractHttpConfigurer::disable)
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .headers(headers -> headers
            .frameOptions(frame -> frame.deny())
            .referrerPolicy(ref -> ref.policy(ReferrerPolicy.NO_REFERRER))
        )
        .exceptionHandling(ex -> ex
            .authenticationEntryPoint((req, res, authEx) ->
                writeError(res, HttpServletResponse.SC_UNAUTHORIZED,
                    ErrorCode.UNAUTHORIZED.getCode(), ErrorCode.UNAUTHORIZED.getDefaultMessage(), objectMapper))
            .accessDeniedHandler((req, res, deniedEx) ->
                writeError(res, HttpServletResponse.SC_FORBIDDEN,
                    ErrorCode.FORBIDDEN.getCode(), ErrorCode.FORBIDDEN.getDefaultMessage(), objectMapper))
        )
        .authorizeHttpRequests(auth -> {
          auth.requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll();
          if (strictMode) {
            auth.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").hasRole("ADMIN");
          } else {
            auth.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
          }
          auth.requestMatchers("/actuator/**").hasRole("ADMIN")
              .requestMatchers(HttpMethod.POST, "/internal/events").hasRole("INTERNAL_EVENT")
              .requestMatchers(HttpMethod.GET, "/api/v1/messaging/**")
                  .hasAnyRole("AGENT", "ENGINEER", "BILLING_ADMIN", "ADMIN")
              .requestMatchers(HttpMethod.POST, "/api/v1/messaging/**").hasRole("ADMIN")
              .requestMatchers(HttpMethod.GET, "/api/v1/billing/**")
                  .hasAnyRole("BILLING_ADMIN", "ADMIN", "SERVICE")
              .requestMatchers(HttpMethod.POST, "/api/v1/billing/**").hasAnyRole("BILLING_ADMIN", "ADMIN")
              .requestMatchers(HttpMethod.PATCH, "/api/v1/billing/**").hasAnyRole("BILLING_ADMIN", "ADMIN")
              .requestMatchers(HttpMethod.GET, "/api/v1/crm/ai-audits")
                  .hasAnyRole("AGENT", "ADMIN")
              .requestMatchers(HttpMethod.GET, "/api/v1/parties/**", "/api/v1/crm/**")
                  .hasAnyRole("AGENT", "ADMIN", "SERVICE")
              .requestMatchers(HttpMethod.POST, "/api/v1/parties/**", "/api/v1/crm/**", "/api/v1/orders/**")
                  .hasAnyRole("AGENT", "ADMIN")
              .requestMatchers(HttpMethod.PATCH, "/api/v1/parties/**", "/api/v1/crm/**")
                  .hasAnyRole("AGENT", "ADMIN")
              .requestMatchers(HttpMethod.GET, "/api/v1/fulfillment/**")
                  .hasAnyRole("ENGINEER", "AGENT", "ADMIN", "SERVICE")
              .requestMatchers(HttpMethod.POST, "/api/v1/fulfillment/**").hasAnyRole("ENGINEER", "ADMIN")
              .requestMatchers(HttpMethod.POST, "/api/v1/epc/**", "/api/v1/offerings/**", "/api/v1/partners/**")
                  .hasRole("ADMIN")
              .requestMatchers(HttpMethod.DELETE, "/api/v1/epc/**", "/api/v1/offerings/**", "/api/v1/partners/**")
                  .hasRole("ADMIN")
              .requestMatchers(HttpMethod.GET, "/api/v1/**")
                  .hasAnyRole("AGENT", "ENGINEER", "BILLING_ADMIN", "ADMIN", "SERVICE")
              .anyRequest().authenticated();
        })
        .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
        .addFilterBefore(hmacFilter, JwtAuthenticationFilter.class)
        .build();
  }

  private void writeError(
      HttpServletResponse response,
      int status,
      String code,
      String message,
      ObjectMapper objectMapper
  ) throws IOException {
    response.setStatus(status);
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.getWriter().write(objectMapper.writeValueAsString(ApiResponse.error(code, message)));
  }
}
