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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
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

  public static final String STORAGE_ACCESS_KEY = "test-access-key";
  public static final String STORAGE_SECRET_KEY = "test-secret-key-for-rustfs";

  /** A real S3-compatible store, so signed upload URLs are tested for real. */
  private static final GenericContainer<?> STORAGE =
      new GenericContainer<>("rustfs/rustfs:1.0.7")
          .withEnv("RUSTFS_ACCESS_KEY", STORAGE_ACCESS_KEY)
          .withEnv("RUSTFS_SECRET_KEY", STORAGE_SECRET_KEY)
          .withExposedPorts(9000)
          .waitingFor(Wait.forListeningPort());

  static {
    POSTGRES.start();
    STORAGE.start();
  }

  @DynamicPropertySource
  static void storageProperties(DynamicPropertyRegistry registry) {
    String endpoint = "http://" + STORAGE.getHost() + ":" + STORAGE.getMappedPort(9000);
    registry.add("app.storage.endpoint", () -> endpoint);
    registry.add("app.storage.access-key", () -> STORAGE_ACCESS_KEY);
    registry.add("app.storage.secret-key", () -> STORAGE_SECRET_KEY);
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

  /** Removes every job and what hangs off it, children first. */
  protected void deleteAllJobs() {
    for (String table :
        new String[] {
          "installation_evidence",
          "installation_device",
          "installation_material",
          "installation_completion_submission",
          "installation_job_assignment",
          "installation_job"
        }) {
      jdbc.sql("DELETE FROM " + table).update();
    }
  }

  /** Clears lockouts so one test's failed logins never affect another. */
  protected void unlockAllUsers() {
    jdbc.sql(
            "UPDATE identity_user SET failed_login_count = 0, locked_until = NULL, status = 'ACTIVE'")
        .update();
  }
}
