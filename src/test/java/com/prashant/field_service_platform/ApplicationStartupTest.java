package com.prashant.field_service_platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ApplicationStartupTest extends AbstractPostgresIntegrationTest {

  @Autowired private Clock clock;

  @Test
  void contextStartsAgainstRealPostgres() {
    assertThat(clock).isNotNull();
  }

  @Test
  void healthEndpointReportsUp() throws Exception {
    mvc.perform(get("/actuator/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"));
  }

  @Test
  void anonymousRequestIsRejectedAsProblemJson() throws Exception {
    mvc.perform(get("/api/v1/does-not-exist"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
        .andExpect(jsonPath("$.traceId").isNotEmpty());
  }

  @Test
  void unknownRouteReturnsProblemJsonWithCodeAndTraceId() throws Exception {
    mvc.perform(
            get("/api/v1/does-not-exist")
                .header("Authorization", bearer(login("admin@example.test"))))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"))
        .andExpect(jsonPath("$.traceId").isNotEmpty());
  }
}
