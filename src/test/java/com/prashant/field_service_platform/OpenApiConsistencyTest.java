package com.prashant.field_service_platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * The committed {@code docs/api/openapi.yaml} must describe exactly the API the code serves: every
 * real operation is documented, and every documented operation that is not built is marked {@code
 * x-implementation: design-only}.
 */
class OpenApiConsistencyTest extends AbstractPostgresIntegrationTest {

  private static final Path SPEC = Path.of("docs/api/openapi.yaml");
  private static final Set<String> METHODS = Set.of("get", "post", "put", "patch", "delete");

  @Test
  void documentedOperationsMatchTheCode() throws Exception {
    Set<String> built = operationsServedByTheCode();
    Set<String> implemented = new TreeSet<>();
    Set<String> designOnly = new TreeSet<>();
    readCommittedSpec(implemented, designOnly);

    assertThat(built)
        .as("served by the code but missing from openapi.yaml (or wrongly marked design-only)")
        .isSubsetOf(implemented);
    assertThat(implemented)
        .as("documented as implemented in openapi.yaml but not served by the code")
        .isSubsetOf(built);
    assertThat(designOnly)
        .as("marked design-only but actually built")
        .doesNotContainAnyElementsOf(built);
  }

  /** What springdoc reports for the running application, e.g. "POST /installation-jobs/{}". */
  private Set<String> operationsServedByTheCode() throws Exception {
    String json =
        mvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    Map<String, Map<String, Object>> paths = JsonPath.read(json, "$.paths");
    Set<String> operations = new TreeSet<>();
    paths.forEach((path, item) ->
        item.keySet().stream()
            .filter(METHODS::contains)
            .forEach(method -> operations.add(key(method, path.replaceFirst("^/api/v1", "")))));
    return operations;
  }

  private void readCommittedSpec(Set<String> implemented, Set<String> designOnly)
      throws IOException {
    Map<String, Map<String, Object>> paths;
    try (Reader reader = Files.newBufferedReader(SPEC)) {
      Map<String, Object> spec = new Yaml().load(reader);
      @SuppressWarnings("unchecked")
      Map<String, Map<String, Object>> loaded =
          (Map<String, Map<String, Object>>) spec.get("paths");
      paths = loaded;
    }
    paths.forEach((path, item) ->
        item.forEach((method, operation) -> {
          if (!METHODS.contains(method)) return;
          boolean notBuilt =
              operation instanceof Map<?, ?> map
                  && "design-only".equals(map.get("x-implementation"));
          (notBuilt ? designOnly : implemented).add(key(method, path));
        }));
  }

  /** Path variable names differ between code and spec, so compare only the shape. */
  private static String key(String method, String path) {
    return method.toUpperCase(java.util.Locale.ROOT) + " " + path.replaceAll("\\{[^}]*}", "{}");
  }
}
