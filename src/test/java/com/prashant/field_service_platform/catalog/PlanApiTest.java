package com.prashant.field_service_platform.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** The admin creates plans and publishes versions; nobody else may, and published terms freeze. */
class PlanApiTest extends AbstractPostgresIntegrationTest {

  private static final String ADMIN = "admin@example.test";
  private static final String MANAGER = "manager.north@example.test";

  /** Published versions cannot be deleted, so retire the plans made here: they stop being sold. */
  @AfterEach
  void retireTestPlans() {
    jdbc.sql("UPDATE catalog_plan SET status = 'RETIRED' WHERE code LIKE 'TEST-%'").update();
  }

  @Test
  void newPlan_startsAsADraft_andIsSoldOnlyOncePublished() throws Exception {
    String code = uniqueCode();
    String created =
        createPlan(ADMIN, code, 1199)
            .andExpect(status().isCreated())
            .andExpect(header().exists("Location"))
            .andExpect(jsonPath("$.code").value(code))
            .andExpect(jsonPath("$.versions.length()").value(1))
            .andExpect(jsonPath("$.versions[0].versionNumber").value(1))
            .andExpect(jsonPath("$.versions[0].status").value("DRAFT"))
            .andExpect(jsonPath("$.versions[0].price.amount").value("1199.0000"))
            .andExpect(jsonPath("$.versions[0].benefits.speedMbps").value(200))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String planId = JsonPath.read(created, "$.planId");

    assertThat(soldCodes()).doesNotContain(code);

    mvc.perform(post("/api/v1/plans/{id}/draft/publish", planId).header("Authorization", admin()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.versions[0].status").value("PUBLISHED"))
        .andExpect(jsonPath("$.versions[0].effectiveFrom").exists())
        .andExpect(jsonPath("$.versions[0].publishedAt").exists());

    assertThat(soldCodes()).contains(code);
    assertThat(auditCount("catalog.plan.created", planId)).isEqualTo(1);
    assertThat(auditCount("catalog.plan.version-published", planId)).isEqualTo(1);
    // The audit log words this as a sentence, so the record must carry the plan's name and version.
    String summary =
        jdbc.sql("SELECT summary::text FROM audit_record WHERE action = :a AND entity_id = :id")
            .param("a", "catalog.plan.version-published")
            .param("id", UUID.fromString(planId))
            .query(String.class)
            .single();
    assertThat(summary).contains("\"name\": \"Plan " + code + "\"").contains("\"version\": 1");
  }

  @Test
  void changingAPublishedPlan_needsANewDraft_andTheOldVersionStaysFrozen() throws Exception {
    String planId = publishedPlan(uniqueCode(), 999);

    // A draft is a new version; the plan is still sold at version 1 until it is published.
    mvc.perform(
            put("/api/v1/plans/{id}/draft", planId)
                .header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(terms(1299)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.versions[0].versionNumber").value(2))
        .andExpect(jsonPath("$.versions[0].status").value("DRAFT"))
        .andExpect(jsonPath("$.versions[1].status").value("PUBLISHED"));
    assertThat(soldPrice(planId)).isEqualTo("999.0000");

    // Saving again edits the same draft instead of adding a third version.
    mvc.perform(
            put("/api/v1/plans/{id}/draft", planId)
                .header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(terms(1399)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.versions.length()").value(2))
        .andExpect(jsonPath("$.versions[0].price.amount").value("1399.0000"));

    mvc.perform(post("/api/v1/plans/{id}/draft/publish", planId).header("Authorization", admin()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.versions[0].status").value("PUBLISHED"))
        .andExpect(jsonPath("$.versions[1].price.amount").value("999.0000"));
    assertThat(soldPrice(planId)).isEqualTo("1399.0000");
  }

  @Test
  void aPublishedVersion_cannotBeChangedInTheDatabase() {
    String planId = uncheckedPublishedPlan();

    org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            jdbc.sql(
                    "UPDATE catalog_plan_version SET price_amount = 1 WHERE plan_id = :id"
                        + " AND status = 'PUBLISHED'")
                .param("id", UUID.fromString(planId))
                .update())
        .hasMessageContaining("immutable");
  }

  @Test
  void publishingWithoutADraft_isAConflict() throws Exception {
    String planId = publishedPlan(uniqueCode(), 500);

    mvc.perform(post("/api/v1/plans/{id}/draft/publish", planId).header("Authorization", admin()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("NO_DRAFT_TO_PUBLISH"));
  }

  @Test
  void unknownPlan_isNotFound() throws Exception {
    UUID missing = UUID.randomUUID();
    mvc.perform(get("/api/v1/plans/{id}", missing).header("Authorization", admin()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PLAN_NOT_FOUND"));
    mvc.perform(post("/api/v1/plans/{id}/draft/publish", missing).header("Authorization", admin()))
        .andExpect(status().isNotFound());
    mvc.perform(
            put("/api/v1/plans/{id}/draft", missing)
                .header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(terms(100)))
        .andExpect(status().isNotFound());
  }

  @Test
  void invalidInput_isRejected() throws Exception {
    createWith(ADMIN, "{\"code\":\"bad code\",\"name\":\"\",\"terms\":" + terms(100) + "}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    createWith(
            ADMIN, "{\"code\":\"" + uniqueCode() + "\",\"name\":\"X\",\"terms\":" + terms(-5) + "}")
        .andExpect(status().isBadRequest());
    createWith(
            ADMIN,
            "{\"code\":\""
                + uniqueCode()
                + "\",\"name\":\"X\",\"terms\":{\"price\":10,\"currency\":\"rupees\","
                + "\"billingPeriod\":\"WEEKLY\"}}")
        .andExpect(status().isBadRequest());
  }

  @Test
  void duplicateCode_isAConflict() throws Exception {
    String code = uniqueCode();
    createPlan(ADMIN, code, 100).andExpect(status().isCreated());

    createPlan(ADMIN, code, 200)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PLAN_CODE_EXISTS"));
  }

  @Test
  void twoSimultaneousCreatesWithTheSameCode_oneWins() throws Exception {
    String code = uniqueCode();
    String token = admin(); // log in once: two logins of one account at the same time clash
    String body = "{\"code\":\"" + code + "\",\"name\":\"Plan\",\"terms\":" + terms(100) + "}";
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Callable<Integer> create =
          () ->
              mvc.perform(
                      post("/api/v1/plans")
                          .header("Authorization", token)
                          .contentType(MediaType.APPLICATION_JSON)
                          .content(body))
                  .andReturn()
                  .getResponse()
                  .getStatus();
      List<Future<Integer>> results = pool.invokeAll(List.of(create, create));
      assertThat(List.of(results.get(0).get(), results.get(1).get()))
          .containsExactlyInAnyOrder(201, 409);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void onlyTheAdminManagesPlans_butStaffCanReadThem() throws Exception {
    String planId = publishedPlan(uniqueCode(), 300);
    String manager = bearer(login(MANAGER));

    mvc.perform(get("/api/v1/plans").header("Authorization", manager)).andExpect(status().isOk());
    mvc.perform(get("/api/v1/plans/all").header("Authorization", manager))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/plans/{id}", planId).header("Authorization", manager))
        .andExpect(status().isForbidden());
    createPlan(MANAGER, uniqueCode(), 100).andExpect(status().isForbidden());
    mvc.perform(
            put("/api/v1/plans/{id}/draft", planId)
                .header("Authorization", manager)
                .contentType(MediaType.APPLICATION_JSON)
                .content(terms(1)))
        .andExpect(status().isForbidden());
    mvc.perform(post("/api/v1/plans/{id}/draft/publish", planId).header("Authorization", manager))
        .andExpect(status().isForbidden());
    mvc.perform(post("/api/v1/plans")).andExpect(status().isUnauthorized());
  }

  @Test
  void adminLists_everyPlanWithItsVersions_paged() throws Exception {
    String code = uniqueCode();
    publishedPlan(code, 450);

    mvc.perform(get("/api/v1/plans/all?size=100").header("Authorization", admin()))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.items[?(@.code == '" + code + "')].versions[0].status").value("PUBLISHED"))
        .andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.size").value(100));
    mvc.perform(get("/api/v1/plans/all?size=0").header("Authorization", admin()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_PAGE_REQUEST"));
  }

  // ---------------------------------------------------------------- helpers

  private String admin() throws Exception {
    return bearer(login(ADMIN));
  }

  private String publishedPlan(String code, int price) throws Exception {
    String body =
        createPlan(ADMIN, code, price)
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String planId = JsonPath.read(body, "$.planId");
    mvc.perform(post("/api/v1/plans/{id}/draft/publish", planId).header("Authorization", admin()))
        .andExpect(status().isOk());
    return planId;
  }

  private String uncheckedPublishedPlan() {
    try {
      return publishedPlan(uniqueCode(), 777);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private ResultActions createPlan(String as, String code, int price) throws Exception {
    return createWith(
        as,
        "{\"code\":\""
            + code
            + "\",\"name\":\"Plan "
            + code
            + "\",\"terms\":"
            + terms(price)
            + "}");
  }

  private ResultActions createWith(String as, String body) throws Exception {
    return mvc.perform(
        post("/api/v1/plans")
            .header("Authorization", bearer(login(as)))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static String terms(int price) {
    return "{\"price\":"
        + price
        + ",\"currency\":\"INR\",\"billingPeriod\":\"MONTHLY\","
        + "\"contractMonths\":12,\"benefits\":{\"speedMbps\":200}}";
  }

  private List<String> soldCodes() throws Exception {
    String body =
        mvc.perform(get("/api/v1/plans").header("Authorization", admin()))
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(body, "$[*].code");
  }

  private String soldPrice(String planId) throws Exception {
    String body =
        mvc.perform(get("/api/v1/plans").header("Authorization", admin()))
            .andReturn()
            .getResponse()
            .getContentAsString();
    List<String> prices = JsonPath.read(body, "$[?(@.planId == '" + planId + "')].price.amount");
    return prices.get(0);
  }

  private int auditCount(String action, String planId) {
    return jdbc.sql("SELECT count(*) FROM audit_record WHERE action = :a AND entity_id = :id")
        .param("a", action)
        .param("id", UUID.fromString(planId))
        .query(Integer.class)
        .single();
  }

  private static String uniqueCode() {
    return "TEST-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
  }
}
