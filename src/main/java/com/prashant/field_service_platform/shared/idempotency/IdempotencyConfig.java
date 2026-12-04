package com.prashant.field_service_platform.shared.idempotency;

import java.time.Clock;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
class IdempotencyConfig {

  /** Order 0 runs after the Spring Security filter chain, so the caller is already known. */
  @Bean
  FilterRegistrationBean<IdempotencyFilter> idempotencyFilter(
      JdbcClient jdbc, Clock clock, JsonMapper jsonMapper) {
    var registration =
        new FilterRegistrationBean<>(
            new IdempotencyFilter(new IdempotencyStore(jdbc), clock, jsonMapper));
    registration.setOrder(0);
    return registration;
  }
}
