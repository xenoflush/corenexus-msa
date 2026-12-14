package io.corenexus.gateway.security;

import io.corenexus.core.security.NexusJwtTokenProvider;
import io.corenexus.core.security.NexusSecurityProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Registers JWT validation and BCrypt password encoder beans for the reactive API Gateway.
 */
@Configuration
@EnableConfigurationProperties(NexusSecurityProperties.class)
public class GatewaySecurityConfig {

  @Bean
  public NexusJwtTokenProvider nexusJwtTokenProvider(NexusSecurityProperties properties) {
    return new NexusJwtTokenProvider(properties);
  }

  @Bean
  public PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }
}
