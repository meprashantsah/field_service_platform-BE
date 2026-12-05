package com.prashant.field_service_platform.identity.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.prashant.field_service_platform.identity.service.UserService;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import com.prashant.field_service_platform.shared.web.Problems;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stateless JWT security. Every URL needs a login except the auth endpoints and health; method
 * security ({@code @PreAuthorize}) then checks permissions. CSRF is off because the token travels
 * in the Authorization header, not in a cookie.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
@EnableConfigurationProperties(AuthProperties.class)
class SecurityConfig {

  @Bean
  SecurityFilterChain securityFilterChain(
      HttpSecurity http, UserService loader, JsonMapper jsonMapper) throws Exception {
    AuthenticationEntryPoint unauthenticated =
        (request, response, ex) -> {
          response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
          Problems.write(
              jsonMapper,
              response,
              HttpStatus.UNAUTHORIZED,
              "UNAUTHENTICATED",
              "Authentication is required or the token is invalid.");
        };
    AccessDeniedHandler denied =
        (request, response, ex) ->
            Problems.write(
                jsonMapper,
                response,
                HttpStatus.FORBIDDEN,
                "ACCESS_DENIED",
                "You are not allowed to perform this action.");

    return http.csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(auth ->
            auth.requestMatchers("/api/v1/auth/login", "/api/v1/auth/refresh")
                .permitAll()
                .requestMatchers("/actuator/health", "/actuator/health/**")
                .permitAll()
                // API docs describe the API only, no data; Swagger UI sends the Bearer token
                // itself.
                .requestMatchers(
                    "/v3/api-docs",
                    "/v3/api-docs.yaml",
                    "/v3/api-docs/**",
                    "/swagger-ui/**",
                    "/swagger-ui.html")
                .permitAll()
                .anyRequest()
                .authenticated())
        .oauth2ResourceServer(oauth ->
            oauth
                .jwt(jwt -> jwt.jwtAuthenticationConverter(currentUserConverter(loader)))
                .authenticationEntryPoint(unauthenticated)
                .accessDeniedHandler(denied))
        .exceptionHandling(
            e -> e.authenticationEntryPoint(unauthenticated).accessDeniedHandler(denied))
        .build();
  }

  /** Turns a valid token into a CurrentUser loaded fresh from the database. */
  private static Converter<Jwt, UsernamePasswordAuthenticationToken> currentUserConverter(
      UserService loader) {
    return jwt -> {
      CurrentUser user =
          loader
              .loadCurrentUser(UUID.fromString(jwt.getSubject()))
              .orElseThrow(() -> new BadCredentialsException("Unknown or disabled user"));
      var authorities =
          user.permissions().stream().<GrantedAuthority>map(SimpleGrantedAuthority::new).toList();
      return new UsernamePasswordAuthenticationToken(user, jwt, authorities);
    };
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }

  @Bean
  JwtEncoder jwtEncoder(AuthProperties properties) {
    return new NimbusJwtEncoder(new ImmutableSecret<>(secretKey(properties)));
  }

  @Bean
  JwtDecoder jwtDecoder(AuthProperties properties) {
    return NimbusJwtDecoder.withSecretKey(secretKey(properties))
        .macAlgorithm(MacAlgorithm.HS256)
        .build();
  }

  private static SecretKey secretKey(AuthProperties properties) {
    return new SecretKeySpec(properties.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
  }
}
