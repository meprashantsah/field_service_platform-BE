package com.prashant.field_service_platform.installation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/** The pickers behind the office's create-job and assign forms. */
class LookupApiTest extends AbstractPostgresIntegrationTest {

  private static final String SERVICES = "/api/v1/installation-jobs/pending-services";
  private static final String ENGINEERS = "/api/v1/users/engineers";

  private static final String MANAGER_NORTH = "manager.north@example.test";
  private static final String MANAGER_SOUTH = "manager.south@example.test";
  private static final String ENGINEER_1 = "engineer1@example.test"; // north
  private static final String ENGINEER_2 = "engineer2@example.test"; // south
  private static final String ENGINEER_3 = "engineer3@example.test"; // south

  @BeforeEach
  void cleanJobs() {
    deleteAllJobs();
  }

  @Test
  void pendingServices_listsOnlyMyBranchWithCustomerNames() throws Exception {
    String body = fetch(SERVICES, MANAGER_NORTH);

    assertThat(JsonPath.<Integer>read(body, "$.totalItems")).isEqualTo(2);
    assertThat(JsonPath.<List<String>>read(body, "$.items[*].customerName"))
        .allSatisfy(name -> assertThat(name).isNotBlank().isNotEqualTo("—"));
    assertThat(JsonPath.<List<String>>read(body, "$.items[*].branchId"))
        .containsOnly(branchId("BR-NORTH").toString());
    assertThat(JsonPath.<List<Boolean>>read(body, "$.items[*].hasJob")).containsOnly(false);
  }

  @Test
  void pendingServices_marksAServiceThatAlreadyHasAJobUntilItIsCancelled() throws Exception {
    UUID service = serviceId("BR-NORTH", 0);
    String job = createJob(MANAGER_NORTH, service);

    assertThat(hasJob(fetch(SERVICES, MANAGER_NORTH), service)).isTrue();

    mvc.perform(
            post("/api/v1/installation-jobs/" + job + "/cancel")
                .header("Authorization", bearer(login(MANAGER_NORTH)))
                .header("If-Match", "\"0\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Customer cancelled the order\"}"))
        .andExpect(status().isOk());
    assertThat(hasJob(fetch(SERVICES, MANAGER_NORTH), service)).isFalse();
  }

  @Test
  void pendingServices_showWhatTheManagerNeedsToChooseOne() throws Exception {
    String body = fetch(SERVICES, MANAGER_NORTH);

    assertThat(JsonPath.<List<String>>read(body, "$.items[*].planName"))
        .allSatisfy(name -> assertThat(name).isNotBlank());
    assertThat(JsonPath.<List<String>>read(body, "$.items[*].priceAmount"))
        .allSatisfy(price -> assertThat(price).matches("\\d+\\.\\d{2}"));
    assertThat(JsonPath.<List<String>>read(body, "$.items[*].customerPhone"))
        .allSatisfy(phone -> assertThat(phone).isNotBlank());
    assertThat(JsonPath.<List<String>>read(body, "$.items[*].address.line1"))
        .allSatisfy(line -> assertThat(line).isNotBlank());
    assertThat(JsonPath.<List<String>>read(body, "$.items[*].address.city"))
        .allSatisfy(city -> assertThat(city).isNotBlank());
    assertThat(JsonPath.<List<Boolean>>read(body, "$.items[*].paymentRequired")).hasSize(2);
  }

  @Test
  void pendingServices_arePaged() throws Exception {
    String body = fetch(SERVICES + "?size=1", MANAGER_NORTH);

    assertThat(JsonPath.<Integer>read(body, "$.totalPages")).isEqualTo(2);
    assertThat(JsonPath.<List<Object>>read(body, "$.items")).hasSize(1);
  }

  @Test
  void pendingServices_rejectBadPagingAndPeopleWithoutManageRights() throws Exception {
    mvc.perform(get(SERVICES + "?size=101").header("Authorization", bearer(login(MANAGER_NORTH))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_PAGE_REQUEST"));
    mvc.perform(get(SERVICES).header("Authorization", bearer(login(ENGINEER_1))))
        .andExpect(status().isForbidden());
    mvc.perform(get(SERVICES)).andExpect(status().isUnauthorized());
  }

  @Test
  void engineers_areThoseWhoHoldTheEngineerPermissionInThatBranch() throws Exception {
    List<String> north =
        JsonPath.read(
            fetch(ENGINEERS + "?branchId=" + branchId("BR-NORTH"), MANAGER_NORTH), "$[*].id");
    List<String> south =
        JsonPath.read(
            fetch(ENGINEERS + "?branchId=" + branchId("BR-SOUTH"), MANAGER_SOUTH), "$[*].id");

    assertThat(north).containsExactly(userId(ENGINEER_1).toString());
    assertThat(south)
        .containsExactlyInAnyOrder(userId(ENGINEER_2).toString(), userId(ENGINEER_3).toString());
  }

  @Test
  void engineers_leaveOutDisabledAccounts() throws Exception {
    jdbc.sql("UPDATE identity_user SET status = 'DISABLED' WHERE email = :email")
        .param("email", ENGINEER_2)
        .update();
    try {
      List<String> south =
          JsonPath.read(
              fetch(ENGINEERS + "?branchId=" + branchId("BR-SOUTH"), MANAGER_SOUTH), "$[*].id");

      assertThat(south).containsExactly(userId(ENGINEER_3).toString());
    } finally {
      jdbc.sql("UPDATE identity_user SET status = 'ACTIVE' WHERE email = :email")
          .param("email", ENGINEER_2)
          .update();
    }
  }

  @Test
  void engineers_ofAnotherBranchAreNotFoundAndEngineersCannotAsk() throws Exception {
    mvc.perform(
            get(ENGINEERS + "?branchId=" + branchId("BR-NORTH"))
                .header("Authorization", bearer(login(MANAGER_SOUTH))))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("BRANCH_NOT_FOUND"));
    mvc.perform(
            get(ENGINEERS + "?branchId=" + branchId("BR-NORTH"))
                .header("Authorization", bearer(login(ENGINEER_1))))
        .andExpect(status().isForbidden());
    mvc.perform(get(ENGINEERS).header("Authorization", bearer(login(MANAGER_NORTH))))
        .andExpect(status().isBadRequest());
  }

  // ---------------------------------------------------------------- helpers

  private String fetch(String path, String email) throws Exception {
    return mvc.perform(get(path).header("Authorization", bearer(login(email))))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private String createJob(String email, UUID serviceId) throws Exception {
    String body =
        mvc.perform(
                post("/api/v1/installation-jobs")
                    .header("Authorization", bearer(login(email)))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"serviceId\":\"" + serviceId + "\"}"))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(body, "$.id");
  }

  private static boolean hasJob(String page, UUID serviceId) {
    List<Boolean> flag = JsonPath.read(page, "$.items[?(@.serviceId=='" + serviceId + "')].hasJob");
    return flag.getFirst();
  }

  private UUID serviceId(String branchCode, int index) {
    return jdbc.sql(
            """
            SELECT s.id FROM subscription_service s JOIN branch_branch b ON b.id = s.branch_id
            WHERE b.code = :code ORDER BY s.service_number OFFSET :n LIMIT 1
            """)
        .param("code", branchCode)
        .param("n", index)
        .query(UUID.class)
        .single();
  }

  private UUID branchId(String code) {
    return jdbc.sql("SELECT id FROM branch_branch WHERE code = :code")
        .param("code", code)
        .query(UUID.class)
        .single();
  }

  private UUID userId(String email) {
    return jdbc.sql("SELECT id FROM identity_user WHERE email = :email")
        .param("email", email)
        .query(UUID.class)
        .single();
  }
}
