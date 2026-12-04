package com.prashant.field_service_platform.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base class for integration tests: boots the full application against a real PostgreSQL started by
 * Testcontainers (Docker required). One container is shared by all subclasses in the JVM and the
 * schema is created by the real Flyway migrations, so constraints behave exactly as in production.
 * The demo data is loaded, so tests can log in as the seeded users.
 */
@SpringBootTest(
    properties = {
      "app.auth.jwt-secret=test-only-secret-with-at-least-32-characters",
      "app.dev-seed.enabled=true"
    })
@AutoConfigureMockMvc
public abstract class AbstractPostgresIntegrationTest {

  public static final String DEMO_PASSWORD = "Demo@1234";

  @ServiceConnection
  private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

  static {
    POSTGRES.start();
  }

  @Autowired protected MockMvc mvc;
  @Autowired protected JdbcClient jdbc;

  /** Logs in as a seeded user and returns the access token. */
  protected String login(String email) throws Exception {
    return JsonPath.read(loginBody(email, DEMO_PASSWORD), "$.accessToken");
  }

  protected String loginBody(String email, String password) throws Exception {
    return mvc.perform(
            post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(credentials(email, password)))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  protected static String credentials(String email, String password) {
    return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
  }

  protected static String bearer(String token) {
    return "Bearer " + token;
  }

  /** Clears lockouts so one test's failed logins never affect another. */
  protected void unlockAllUsers() {
    jdbc.sql(
            "UPDATE identity_user SET failed_login_count = 0, locked_until = NULL, status = 'ACTIVE'")
        .update();
  }
}
