package com.prashant.field_service_platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * The API is documented on the controllers; {@code docs/api/openapi.yaml} is that documentation
 * exported from the running code. This fails when the file is out of date. Refresh it with {@code
 * OPENAPI_UPDATE=true ./gradlew test --tests '*OpenApiSpecTest'}.
 */
class OpenApiSpecTest extends AbstractPostgresIntegrationTest {

  private static final Path SPEC = Path.of("docs/api/openapi.yaml");

  @Test
  void committedSpecIsTheOneExportedFromTheControllers() throws Exception {
    String live =
        mvc.perform(get("/v3/api-docs.yaml"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    if ("true".equals(System.getenv("OPENAPI_UPDATE"))) {
      Files.writeString(SPEC, live);
    }
    assertThat(Files.readString(SPEC))
        .as("docs/api/openapi.yaml is out of date; re-export it (see this test's Javadoc)")
        .isEqualToNormalizingNewlines(live);
  }
}
