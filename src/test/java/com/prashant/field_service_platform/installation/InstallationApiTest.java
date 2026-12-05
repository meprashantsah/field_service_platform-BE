package com.prashant.field_service_platform.installation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.prashant.field_service_platform.installation.facade.InstallationFacade;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import com.prashant.field_service_platform.shared.security.CurrentUser.BranchAccess;
import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The installation job API end to end, against the seeded branches, users and pending services. */
class InstallationApiTest extends AbstractPostgresIntegrationTest {

  private static final String JOBS = "/api/v1/installation-jobs";
  private static final String MINE = "/api/v1/installation-jobs/mine";
  private static final String START = "2026-12-05T05:00:00Z";
  private static final String END = "2026-12-05T07:00:00Z";

  private static final String MANAGER_NORTH = "manager.north@example.test";
  private static final String MANAGER_SOUTH = "manager.south@example.test";
  private static final String OFFICE_NORTH = "office.north@example.test";
  private static final String ENGINEER_1 = "engineer1@example.test"; // north
  private static final String ENGINEER_2 = "engineer2@example.test"; // south
  private static final String ENGINEER_3 = "engineer3@example.test"; // south

  @Autowired private InstallationFacade facade;

  @BeforeEach
  void cleanJobs() {
    deleteAllJobs();
  }

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  // ---------------------------------------------------------------- create

  @Test
  void create_returns201WithLocationEtagAndAddressSnapshot() throws Exception {
    UUID service = serviceId("BR-NORTH", 0);

    mvc.perform(createRequest(token(MANAGER_NORTH), service, START, END))
        .andExpect(status().isCreated())
        .andExpect(header().string("Location", org.hamcrest.Matchers.startsWith(JOBS + "/")))
        .andExpect(header().string("ETag", "\"0\""))
        .andExpect(jsonPath("$.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.version").value(0))
        .andExpect(jsonPath("$.serviceId").value(service.toString()))
        .andExpect(jsonPath("$.jobNumber").value(org.hamcrest.Matchers.startsWith("JOB-")))
        .andExpect(jsonPath("$.addressSnapshot.city").value("Delhi"))
        .andExpect(jsonPath("$.assignedEngineerId").doesNotExist());
  }

  @Test
  void create_copiesTheAddressSoLaterEditsDoNotChangeTheJob() throws Exception {
    UUID service = serviceId("BR-NORTH", 0);
    UUID address =
        jdbc.sql("SELECT address_id FROM subscription_service WHERE id = :id")
            .param("id", service)
            .query(UUID.class)
            .single();
    String original = line1Of(address);
    String jobId = idOf(create(token(MANAGER_NORTH), service));

    try {
      jdbc.sql("UPDATE customer_service_address SET line1 = 'Changed after booking' WHERE id = :id")
          .param("id", address)
          .update();

      mvc.perform(get(JOBS + "/" + jobId).header("Authorization", bearer(token(MANAGER_NORTH))))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.addressSnapshot.line1").value(original));
    } finally {
      jdbc.sql("UPDATE customer_service_address SET line1 = :line1 WHERE id = :id")
          .param("line1", original)
          .param("id", address)
          .update();
    }
  }

  @Test
  void create_isForbiddenWithoutThePermission() throws Exception {
    mvc.perform(createRequest(token(ENGINEER_1), serviceId("BR-NORTH", 0), START, END))
        .andExpect(status().isForbidden());
  }

  @Test
  void create_officeStaffMayCreate() throws Exception {
    mvc.perform(createRequest(token(OFFICE_NORTH), serviceId("BR-NORTH", 0), START, END))
        .andExpect(status().isCreated());
  }

  @Test
  void create_forAnotherBranchsServiceIsNotFound() throws Exception {
    mvc.perform(createRequest(token(MANAGER_NORTH), serviceId("BR-SOUTH", 0), START, END))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("SERVICE_NOT_FOUND"));
  }

  @Test
  void create_rejectsABodyWithoutAServiceAndAnImpossibleWindow() throws Exception {
    mvc.perform(
            post(JOBS)
                .header("Authorization", bearer(token(MANAGER_NORTH)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value("serviceId"));

    mvc.perform(createRequest(token(MANAGER_NORTH), serviceId("BR-NORTH", 0), END, START))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("INVALID_SCHEDULE_WINDOW"));
  }

  @Test
  void create_withTheSameIdempotencyKeyTwiceMakesOneJob() throws Exception {
    UUID service = serviceId("BR-NORTH", 0);
    String key = UUID.randomUUID().toString();
    String token = token(MANAGER_NORTH);

    mvc.perform(createRequest(token, service, START, END).header("Idempotency-Key", key))
        .andExpect(status().isCreated());
    mvc.perform(createRequest(token, service, START, END).header("Idempotency-Key", key))
        .andExpect(status().isCreated())
        .andExpect(header().string("Idempotency-Replayed", "true"));

    assertThat(jobCount()).isEqualTo(1);
  }

  @Test
  void create_aSecondOpenJobForTheSameServiceIsRefused() throws Exception {
    UUID service = serviceId("BR-NORTH", 0);
    create(token(MANAGER_NORTH), service);

    mvc.perform(createRequest(token(MANAGER_NORTH), service, START, END))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("JOB_ALREADY_EXISTS"));
    assertThat(jobCount()).isEqualTo(1);
  }

  @Test
  void create_concurrentRequestsForOneServiceMakeExactlyOneJob() throws Exception {
    UUID service = serviceId("BR-NORTH", 0);
    String token = token(MANAGER_NORTH);

    List<Integer> statuses =
        runConcurrently(
            4,
            () ->
                mvc.perform(createRequest(token, service, START, END))
                    .andReturn()
                    .getResponse()
                    .getStatus());

    assertThat(statuses).containsOnlyOnce(201).filteredOn(s -> s == 409).hasSize(3);
    assertThat(jobCount()).isEqualTo(1);
  }

  // ---------------------------------------------------------------- assign

  @Test
  void assign_movesTheJobToAssignedAndBumpsTheVersion() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    UUID engineer = userId(ENGINEER_1);

    assign(jobId, token(MANAGER_NORTH), 0, engineer)
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"1\""))
        .andExpect(jsonPath("$.status").value("ASSIGNED"))
        .andExpect(jsonPath("$.assignedEngineerId").value(engineer.toString()))
        .andExpect(jsonPath("$.version").value(1));

    assertThat(currentAssignments(jobId)).isEqualTo(1);
  }

  @Test
  void assign_withAStaleVersionIsAConflict() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    assign(jobId, token(MANAGER_NORTH), 0, userId(ENGINEER_1)).andExpect(status().isOk());

    assign(jobId, token(MANAGER_NORTH), 0, userId(ENGINEER_1))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
  }

  @Test
  void assign_anEngineerWithoutAGrantInTheBranchIsRejected() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));

    assign(jobId, token(MANAGER_NORTH), 0, userId(ENGINEER_2)) // south only
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("ENGINEER_NOT_IN_BRANCH"));
    assign(jobId, token(MANAGER_NORTH), 0, userId(MANAGER_NORTH)) // not an engineer
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("ENGINEER_NOT_IN_BRANCH"));
  }

  @Test
  void assign_isNotFoundForAManagerOfAnotherBranch() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));

    assign(jobId, token(MANAGER_SOUTH), 0, userId(ENGINEER_1)).andExpect(status().isNotFound());
  }

  @Test
  void assign_twoChangesAtOnceWithTheSameVersionLeaveOneWinner() throws Exception {
    String jobId = idOf(create(token(MANAGER_SOUTH), serviceId("BR-SOUTH", 0)));
    String token = token(MANAGER_SOUTH);
    UUID first = userId(ENGINEER_2);
    UUID second = userId(ENGINEER_3);

    List<Callable<Integer>> calls =
        List.of(
            () -> assign(jobId, token, 0, first).andReturn().getResponse().getStatus(),
            () -> assign(jobId, token, 0, second).andReturn().getResponse().getStatus());
    List<Integer> statuses = runAll(calls);

    assertThat(statuses).containsExactlyInAnyOrder(200, 409);
    assertThat(currentAssignments(jobId)).isEqualTo(1);
  }

  @Test
  void reassign_keepsHistoryAndTheOldEngineerSeesATombstone() throws Exception {
    String jobId = idOf(create(token(MANAGER_SOUTH), serviceId("BR-SOUTH", 0)));
    assign(jobId, token(MANAGER_SOUTH), 0, userId(ENGINEER_2)).andExpect(status().isOk());
    String since = serverTime(pull(token(ENGINEER_2), null));

    assign(jobId, token(MANAGER_SOUTH), 1, userId(ENGINEER_3)).andExpect(status().isOk());

    mvc.perform(pullRequest(token(ENGINEER_2), since))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].id").value(jobId))
        .andExpect(jsonPath("$.items[0].removed").value(true))
        .andExpect(jsonPath("$.items[0].addressSnapshot").doesNotExist())
        .andExpect(jsonPath("$.items[0].assignedEngineerId").doesNotExist());
    mvc.perform(pullRequest(token(ENGINEER_3), null))
        .andExpect(jsonPath("$.items[0].id").value(jobId))
        .andExpect(jsonPath("$.items[0].removed").value(false))
        .andExpect(jsonPath("$.items[0].addressSnapshot.city").value("Bengaluru"));
    assertThat(assignmentRows(jobId)).isEqualTo(2);
    assertThat(
            jdbc.sql(
                    "SELECT unassign_reason FROM installation_job_assignment WHERE job_id = :id AND unassigned_at IS NOT NULL")
                .param("id", UUID.fromString(jobId))
                .query(String.class)
                .single())
        .isEqualTo("REASSIGNED");
  }

  // ---------------------------------------------------------------- reschedule

  @Test
  void reschedule_changesTheWindowAndBumpsTheVersion() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));

    change(
            "reschedule",
            jobId,
            token(MANAGER_NORTH),
            0,
            window("2026-12-06T05:00:00Z", "2026-12-06T07:00:00Z"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.scheduledStart").value("2026-12-06T05:00:00Z"))
        .andExpect(jsonPath("$.version").value(1));
  }

  @Test
  void reschedule_rejectsABadWindowAndAStaleVersion() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));

    change("reschedule", jobId, token(MANAGER_NORTH), 0, window(END, START))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("INVALID_SCHEDULE_WINDOW"));
    change("reschedule", jobId, token(MANAGER_NORTH), 5, window(START, END))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
  }

  @Test
  void reschedule_aCancelledJobIsAConflict() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    cancel(jobId, token(MANAGER_NORTH), 0, "Customer cancelled the order")
        .andExpect(status().isOk());

    change("reschedule", jobId, token(MANAGER_NORTH), 1, window(START, END))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ILLEGAL_JOB_TRANSITION"));
  }

  // ---------------------------------------------------------------- cancel

  @Test
  void cancel_needsAReason() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));

    change("cancel", jobId, token(MANAGER_NORTH), 0, "{\"reason\":\"\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
  }

  @Test
  void cancel_endsTheAssignmentAndTheEngineerSeesATombstone() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    assign(jobId, token(MANAGER_NORTH), 0, userId(ENGINEER_1)).andExpect(status().isOk());
    String since = serverTime(pull(token(ENGINEER_1), null));

    cancel(jobId, token(MANAGER_NORTH), 1, "Customer cancelled the order")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"));

    mvc.perform(pullRequest(token(ENGINEER_1), since))
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].removed").value(true))
        .andExpect(jsonPath("$.items[0].status").value("CANCELLED"))
        .andExpect(jsonPath("$.items[0].addressSnapshot").doesNotExist());
    assertThat(currentAssignments(jobId)).isZero();
    // A cancelled job cannot be cancelled or assigned again.
    cancel(jobId, token(MANAGER_NORTH), 2, "Cancelled twice by mistake")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ILLEGAL_JOB_TRANSITION"));
    assign(jobId, token(MANAGER_NORTH), 2, userId(ENGINEER_1)).andExpect(status().isConflict());
    // The service can get a fresh job afterwards.
    create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0));
  }

  // ---------------------------------------------------------------- engineer view

  @Test
  void engineer_firstPullHasOnlyTheirOwnActiveJobs() throws Exception {
    String mine = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    create(token(MANAGER_NORTH), serviceId("BR-NORTH", 1)); // not assigned to anyone
    assign(mine, token(MANAGER_NORTH), 0, userId(ENGINEER_1)).andExpect(status().isOk());

    mvc.perform(pullRequest(token(ENGINEER_1), null))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.serverTime").isNotEmpty())
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].id").value(mine))
        .andExpect(jsonPath("$.items[0].removed").value(false));
    mvc.perform(pullRequest(token(ENGINEER_2), null))
        .andExpect(jsonPath("$.items.length()").value(0));
  }

  @Test
  void engineer_canOpenOnlyTheirOwnJobAndOthersAreNotFound() throws Exception {
    String mine = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    String unassigned = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 1)));
    assign(mine, token(MANAGER_NORTH), 0, userId(ENGINEER_1)).andExpect(status().isOk());

    mvc.perform(get(JOBS + "/" + mine).header("Authorization", bearer(token(ENGINEER_1))))
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"1\""))
        .andExpect(jsonPath("$.addressSnapshot.city").value("Delhi"));
    mvc.perform(get(JOBS + "/" + unassigned).header("Authorization", bearer(token(ENGINEER_1))))
        .andExpect(status().isNotFound());
    mvc.perform(get(JOBS + "/" + mine).header("Authorization", bearer(token(ENGINEER_2))))
        .andExpect(status().isNotFound());
  }

  @Test
  void engineer_cannotUseOfficeEndpointsAndOfficeCannotUseThePull() throws Exception {
    mvc.perform(get(JOBS).header("Authorization", bearer(token(ENGINEER_1))))
        .andExpect(status().isForbidden());
    mvc.perform(pullRequest(token(MANAGER_NORTH), null)).andExpect(status().isForbidden());
  }

  @Test
  void detail_isNotFoundForAManagerOfAnotherBranch() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));

    mvc.perform(get(JOBS + "/" + jobId).header("Authorization", bearer(token(MANAGER_SOUTH))))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
  }

  // ---------------------------------------------------------------- office list

  @Test
  void list_isLimitedToMyBranchesAndCanBeFilteredAndPaged() throws Exception {
    String first = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    create(token(MANAGER_NORTH), serviceId("BR-NORTH", 1));
    String southJob = idOf(create(token(MANAGER_SOUTH), serviceId("BR-SOUTH", 0)));
    assign(first, token(MANAGER_NORTH), 0, userId(ENGINEER_1)).andExpect(status().isOk());

    String north = list(token(MANAGER_NORTH), "");
    assertThat(JsonPath.<Integer>read(north, "$.totalItems")).isEqualTo(2);
    assertThat(JsonPath.<List<String>>read(north, "$.items[*].id")).doesNotContain(southJob);

    assertThat(
            JsonPath.<Integer>read(list(token(MANAGER_NORTH), "?status=ASSIGNED"), "$.totalItems"))
        .isEqualTo(1);
    assertThat(
            JsonPath.<Integer>read(
                list(token(MANAGER_NORTH), "?engineerId=" + userId(ENGINEER_1)), "$.totalItems"))
        .isEqualTo(1);
    // Asking for the other branch's engineer or status narrows; it never widens.
    assertThat(JsonPath.<Integer>read(list(token(MANAGER_SOUTH), ""), "$.totalItems")).isEqualTo(1);

    String paged = list(token(MANAGER_NORTH), "?size=1&sort=jobNumber");
    assertThat(JsonPath.<Integer>read(paged, "$.totalPages")).isEqualTo(2);
    assertThat(JsonPath.<List<Object>>read(paged, "$.items")).hasSize(1);
    assertThat(JsonPath.<Integer>read(list(token(OFFICE_NORTH), ""), "$.totalItems")).isEqualTo(2);
  }

  @Test
  void list_rejectsBadPagingAndNonOfficeUsers() throws Exception {
    mvc.perform(get(JOBS + "?sort=password").header("Authorization", bearer(token(MANAGER_NORTH))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_PAGE_REQUEST"));
    mvc.perform(get(JOBS + "?size=101").header("Authorization", bearer(token(MANAGER_NORTH))))
        .andExpect(status().isBadRequest());
    mvc.perform(get(JOBS).header("Authorization", bearer(token("admin@example.test"))))
        .andExpect(status().isForbidden());
    mvc.perform(get(JOBS)).andExpect(status().isUnauthorized());
  }

  // ---------------------------------------------------------------- office details and summary

  @Test
  void officeReads_includeTheCustomerPlanAndEngineerName() throws Exception {
    String id = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    assign(id, token(MANAGER_NORTH), 0, userId(ENGINEER_1)).andExpect(status().isOk());

    mvc.perform(get(JOBS + "/" + id).header("Authorization", bearer(token(MANAGER_NORTH))))
        .andExpect(jsonPath("$.assignedEngineerName").isNotEmpty())
        .andExpect(jsonPath("$.customer.name").isNotEmpty())
        .andExpect(jsonPath("$.customer.phone").isNotEmpty())
        .andExpect(jsonPath("$.service.planName").isNotEmpty())
        .andExpect(
            jsonPath("$.service.priceAmount")
                .value(org.hamcrest.Matchers.matchesPattern("\\d+\\.\\d{2}")))
        .andExpect(jsonPath("$.service.installationRequired").value(true))
        .andExpect(jsonPath("$.cancelReason").doesNotExist());
    mvc.perform(get(JOBS).header("Authorization", bearer(token(MANAGER_NORTH))))
        .andExpect(jsonPath("$.items[0].customer.name").isNotEmpty())
        .andExpect(jsonPath("$.items[0].service.planName").isNotEmpty())
        .andExpect(jsonPath("$.items[0].assignedEngineerName").isNotEmpty());
  }

  @Test
  void cancelledJob_showsTheReasonAndWhen() throws Exception {
    String id = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    cancel(id, token(MANAGER_NORTH), 0, "Customer changed their mind").andExpect(status().isOk());

    mvc.perform(get(JOBS + "/" + id).header("Authorization", bearer(token(MANAGER_NORTH))))
        .andExpect(jsonPath("$.status").value("CANCELLED"))
        .andExpect(jsonPath("$.cancelReason").value("Customer changed their mind"))
        .andExpect(jsonPath("$.cancelledAt").isNotEmpty());
  }

  @Test
  void engineerPull_doesNotCarryCustomerOrPlanDetails() throws Exception {
    String id = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    assign(id, token(MANAGER_NORTH), 0, userId(ENGINEER_1)).andExpect(status().isOk());

    mvc.perform(pullRequest(token(ENGINEER_1), null))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].id").value(id))
        .andExpect(jsonPath("$.items[0].customer").doesNotExist())
        .andExpect(jsonPath("$.items[0].service").doesNotExist())
        .andExpect(jsonPath("$.items[0].assignedEngineerName").doesNotExist());
  }

  @Test
  void list_canBeNarrowedToOneCustomer() throws Exception {
    UUID first = serviceId("BR-NORTH", 0);
    create(token(MANAGER_NORTH), first);
    create(token(MANAGER_NORTH), serviceId("BR-NORTH", 1));
    UUID customer = customerOf(first);

    String body = list(token(MANAGER_NORTH), "?customerId=" + customer);

    assertThat(JsonPath.<List<String>>read(body, "$.items[*].serviceId"))
        .contains(first.toString());
    assertThat(JsonPath.<List<String>>read(body, "$.items[*].customerId"))
        .containsOnly(customer.toString());
    assertThat(
            JsonPath.<Integer>read(
                list(token(MANAGER_SOUTH), "?customerId=" + customer), "$.totalItems"))
        .isZero();
  }

  @Test
  void summary_countsJobsAndWaitingServicesInMyBranchesOnly() throws Exception {
    String first = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    assign(first, token(MANAGER_NORTH), 0, userId(ENGINEER_1)).andExpect(status().isOk());
    create(token(MANAGER_SOUTH), serviceId("BR-SOUTH", 0));

    mvc.perform(get(JOBS + "/summary").header("Authorization", bearer(token(MANAGER_NORTH))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.waitingForJob").value(1))
        .andExpect(jsonPath("$.assigned").value(1))
        .andExpect(jsonPath("$.scheduled").value(0))
        .andExpect(jsonPath("$.inProgress").value(0))
        .andExpect(jsonPath("$.completed").value(0))
        .andExpect(jsonPath("$.cancelled").value(0))
        .andExpect(jsonPath("$.reportsToReview").value(0));
    mvc.perform(get(JOBS + "/summary").header("Authorization", bearer(token(ENGINEER_1))))
        .andExpect(status().isForbidden());
    mvc.perform(get(JOBS + "/summary").header("Authorization", bearer(token("admin@example.test"))))
        .andExpect(status().isForbidden());
    mvc.perform(get(JOBS + "/summary")).andExpect(status().isUnauthorized());
  }

  // ---------------------------------------------------------------- audit, database guard, facade

  @Test
  void everyChangeIsAuditedWithTheActor() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    assign(jobId, token(MANAGER_NORTH), 0, userId(ENGINEER_1)).andExpect(status().isOk());
    change(
            "reschedule",
            jobId,
            token(MANAGER_NORTH),
            1,
            window("2026-12-06T05:00:00Z", "2026-12-06T07:00:00Z"))
        .andExpect(status().isOk());
    cancel(jobId, token(MANAGER_NORTH), 2, "Customer cancelled the order")
        .andExpect(status().isOk());

    assertThat(auditActions(jobId))
        .containsExactlyInAnyOrder(
            "installation.job.created",
            "installation.job.assigned",
            "installation.job.rescheduled",
            "installation.job.cancelled");
    assertThat(
            jdbc.sql("SELECT DISTINCT actor_id FROM audit_record WHERE entity_id = :id")
                .param("id", UUID.fromString(jobId))
                .query(UUID.class)
                .single())
        .isEqualTo(userId(MANAGER_NORTH));
  }

  @Test
  void facade_showsTheServicesJobOnlyInBranchesTheCallerMayRead() throws Exception {
    UUID service = serviceId("BR-NORTH", 0);
    String jobId = idOf(create(token(MANAGER_NORTH), service));

    actAs(branch("BR-NORTH"));
    assertThat(facade.findJobForService(service))
        .hasValueSatisfying(view -> {
          assertThat(view.jobId()).isEqualTo(UUID.fromString(jobId));
          assertThat(view.status()).isEqualTo("SCHEDULED");
        });

    actAs(branch("BR-SOUTH"));
    assertThat(facade.findJobForService(service)).isEmpty();

    cancel(jobId, token(MANAGER_NORTH), 0, "Customer cancelled the order")
        .andExpect(status().isOk());
    actAs(branch("BR-NORTH")); // the request above cleared the security context
    assertThat(facade.findJobForService(service)).isEmpty();
  }

  // ---------------------------------------------------------------- starting a job

  @Test
  void start_movesAnAssignedJobToInProgressForItsEngineer() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    assign(jobId, token(MANAGER_NORTH), 0, userId(ENGINEER_1)).andExpect(status().isOk());

    start(jobId, token(ENGINEER_1))
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"2\""))
        .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
        .andExpect(jsonPath("$.version").value(2));

    assertThat(auditActions(jobId)).contains("installation.job.started");
  }

  @Test
  void start_calledAgainChangesNothing() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    assign(jobId, token(MANAGER_NORTH), 0, userId(ENGINEER_1)).andExpect(status().isOk());
    start(jobId, token(ENGINEER_1)).andExpect(status().isOk());

    start(jobId, token(ENGINEER_1))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
        .andExpect(jsonPath("$.version").value(2));

    assertThat(auditActions(jobId).stream().filter("installation.job.started"::equals).count())
        .isEqualTo(1);
  }

  @Test
  void start_isNotFoundForAnyoneButTheAssignedEngineer() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    assign(jobId, token(MANAGER_NORTH), 0, userId(ENGINEER_1)).andExpect(status().isOk());

    start(jobId, token(ENGINEER_2)).andExpect(status().isNotFound()); // another branch
    start(jobId, token(MANAGER_NORTH)).andExpect(status().isForbidden()); // office, not field
    mvc.perform(post(JOBS + "/" + jobId + "/start")).andExpect(status().isUnauthorized());
  }

  @Test
  void start_isNotFoundForAJobThatIsNotAssigned() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));

    start(jobId, token(ENGINEER_1)).andExpect(status().isNotFound());
  }

  @Test
  void start_aCancelledJobIsAConflict() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    assign(jobId, token(MANAGER_NORTH), 0, userId(ENGINEER_1)).andExpect(status().isOk());
    cancel(jobId, token(MANAGER_NORTH), 1, "Customer changed their mind")
        .andExpect(status().isOk());

    start(jobId, token(ENGINEER_1))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ILLEGAL_JOB_TRANSITION"));
  }

  @Test
  void aStartedJobCanNoLongerBeRescheduledButCanBeCancelled() throws Exception {
    String jobId = idOf(create(token(MANAGER_NORTH), serviceId("BR-NORTH", 0)));
    assign(jobId, token(MANAGER_NORTH), 0, userId(ENGINEER_1)).andExpect(status().isOk());
    start(jobId, token(ENGINEER_1)).andExpect(status().isOk());

    change("reschedule", jobId, token(MANAGER_NORTH), 2, window(START, END))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ILLEGAL_JOB_TRANSITION"));
    cancel(jobId, token(MANAGER_NORTH), 2, "Customer not home").andExpect(status().isOk());
  }

  // ---------------------------------------------------------------- helpers

  private ResultActions start(String jobId, String token) throws Exception {
    return mvc.perform(post(JOBS + "/" + jobId + "/start").header("Authorization", bearer(token)));
  }

  private List<String> auditActions(String jobId) {
    return jdbc.sql(
            "SELECT action FROM audit_record WHERE entity_id = :id ORDER BY occurred_at, id")
        .param("id", UUID.fromString(jobId))
        .query(String.class)
        .list();
  }

  private String token(String email) throws Exception {
    return login(email);
  }

  private MockHttpServletRequestBuilder createRequest(
      String token, UUID serviceId, String start, String end) {
    return post(JOBS)
        .header("Authorization", bearer(token))
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            "{\"serviceId\":\"%s\",\"scheduledStart\":\"%s\",\"scheduledEnd\":\"%s\"}"
                .formatted(serviceId, start, end));
  }

  private String create(String token, UUID serviceId) throws Exception {
    return mvc.perform(createRequest(token, serviceId, START, END))
        .andExpect(status().isCreated())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private ResultActions assign(String jobId, String token, long version, UUID engineer)
      throws Exception {
    return change("assign", jobId, token, version, "{\"engineerId\":\"" + engineer + "\"}");
  }

  private ResultActions cancel(String jobId, String token, long version, String reason)
      throws Exception {
    return change("cancel", jobId, token, version, "{\"reason\":\"" + reason + "\"}");
  }

  private ResultActions change(String action, String jobId, String token, long version, String body)
      throws Exception {
    return mvc.perform(
        post(JOBS + "/" + jobId + "/" + action)
            .header("Authorization", bearer(token))
            .header("If-Match", "\"" + version + "\"")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static String window(String start, String end) {
    return "{\"scheduledStart\":\"" + start + "\",\"scheduledEnd\":\"" + end + "\"}";
  }

  private MockHttpServletRequestBuilder pullRequest(String token, String since) {
    var request = get(MINE).header("Authorization", bearer(token));
    return since == null ? request : request.param("updatedSince", since);
  }

  private String pull(String token, String since) throws Exception {
    return mvc.perform(pullRequest(token, since))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private static String serverTime(String pullBody) {
    return JsonPath.read(pullBody, "$.serverTime");
  }

  private String list(String token, String query) throws Exception {
    return mvc.perform(get(JOBS + query).header("Authorization", bearer(token)))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private UUID customerOf(UUID serviceId) {
    return jdbc.sql("SELECT customer_id FROM subscription_service WHERE id = :id")
        .param("id", serviceId)
        .query(UUID.class)
        .single();
  }

  private static String idOf(String body) {
    return JsonPath.read(body, "$.id");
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

  private UUID userId(String email) {
    return jdbc.sql("SELECT id FROM identity_user WHERE email = :email")
        .param("email", email)
        .query(UUID.class)
        .single();
  }

  private UUID branch(String code) {
    return jdbc.sql("SELECT id FROM branch_branch WHERE code = :code")
        .param("code", code)
        .query(UUID.class)
        .single();
  }

  private String line1Of(UUID address) {
    return jdbc.sql("SELECT line1 FROM customer_service_address WHERE id = :id")
        .param("id", address)
        .query(String.class)
        .single();
  }

  private int jobCount() {
    return jdbc.sql("SELECT count(*) FROM installation_job").query(Integer.class).single();
  }

  private int assignmentRows(String jobId) {
    return jdbc.sql("SELECT count(*) FROM installation_job_assignment WHERE job_id = :id")
        .param("id", UUID.fromString(jobId))
        .query(Integer.class)
        .single();
  }

  private int currentAssignments(String jobId) {
    return jdbc.sql(
            "SELECT count(*) FROM installation_job_assignment WHERE job_id = :id AND unassigned_at IS NULL")
        .param("id", UUID.fromString(jobId))
        .query(Integer.class)
        .single();
  }

  /** Acts as a user who may read installation jobs in just this branch (for facade calls). */
  private void actAs(UUID branchId) {
    CurrentUser user =
        new CurrentUser(
            UUID.randomUUID(),
            "Test User",
            Map.of(
                branchId, new BranchAccess(Set.of("BRANCH_MANAGER"), Set.of("installation:read"))));
    SecurityContextHolder.getContext()
        .setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
  }

  private List<Integer> runConcurrently(int callers, Callable<Integer> call) throws Exception {
    List<Callable<Integer>> calls = new ArrayList<>();
    for (int i = 0; i < callers; i++) {
      calls.add(call);
    }
    return runAll(calls);
  }

  /** Starts all calls at the same moment and collects their results. */
  private List<Integer> runAll(List<Callable<Integer>> calls) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(calls.size());
    List<Future<Integer>> futures = new ArrayList<>();
    for (Callable<Integer> call : calls) {
      futures.add(
          pool.submit(() -> {
            start.await();
            return call.call();
          }));
    }
    start.countDown();
    List<Integer> results = new ArrayList<>();
    for (Future<Integer> future : futures) {
      results.add(future.get());
    }
    pool.shutdown();
    return results;
  }
}
