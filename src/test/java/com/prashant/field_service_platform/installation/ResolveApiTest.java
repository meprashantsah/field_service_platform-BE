package com.prashant.field_service_platform.installation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** The office deciding completions that were parked for review. */
class ResolveApiTest extends CompletionTestBase {

  private static final String COMPLETIONS = "/api/v1/installation-completions";

  /** What a parked completion needs to be decided: the job and the submission. */
  private record Parked(Job job, String submissionId) {}

  // ---------------------------------------------------------------- approve

  @Test
  void approve_appliesTheCompletionWhenTheJobCanStillBeCompleted() throws Exception {
    Parked parked = parkedByReschedule();
    long versionBefore = jobVersion(parked.job().id());

    resolve(MANAGER_NORTH, parked.submissionId(), "APPROVE", "checked with the engineer")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("APPROVED"))
        .andExpect(jsonPath("$.resolutionNote").value("checked with the engineer"))
        .andExpect(jsonPath("$.devices[0].serialNumber").value("HWTC12345678"));

    assertThat(jobStatus(parked.job().id())).isEqualTo("COMPLETED");
    assertThat(jobVersion(parked.job().id())).isGreaterThan(versionBefore);
    assertThat(
            jdbc.sql("SELECT resolved_by FROM installation_completion_submission")
                .query(UUID.class)
                .single())
        .isEqualTo(userId(MANAGER_NORTH));
    assertThat(
            jdbc.sql(
                    "SELECT count(*) FROM audit_record WHERE action = 'installation.completion.approve' AND entity_id = :id")
                .param("id", UUID.fromString(parked.submissionId()))
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  @Test
  void approve_afterTheJobWasCancelled_isRefusedAndNothingChanges() throws Exception {
    Parked parked = parkedByReschedule();
    long version = jobVersion(parked.job().id());
    officeChange(
        MANAGER_NORTH, new Job(parked.job().id(), version), "cancel", "{\"reason\":\"gone\"}");

    resolve(MANAGER_NORTH, parked.submissionId(), "APPROVE", null)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SUBMISSION_NOT_REVIEWABLE"));

    assertThat(jobStatus(parked.job().id())).isEqualTo("CANCELLED");
    assertThat(submissionCount(parked.job().id(), "NEEDS_REVIEW")).isEqualTo(1);
  }

  // ---------------------------------------------------------------- reject

  @Test
  void reject_leavesTheJobUnchangedAndKeepsTheSubmission() throws Exception {
    Parked parked = parkedByReschedule();
    long versionBefore = jobVersion(parked.job().id());

    resolve(MANAGER_NORTH, parked.submissionId(), "REJECT", "photos missing")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("REJECTED"));

    assertThat(jobStatus(parked.job().id())).isEqualTo("ASSIGNED");
    assertThat(jobVersion(parked.job().id())).isEqualTo(versionBefore);
    assertThat(submissionCount(parked.job().id(), "REJECTED")).isEqualTo(1);
    assertThat(count("installation_device")).isEqualTo(1);
  }

  @Test
  void resolvingTwice_isRefused() throws Exception {
    Parked parked = parkedByReschedule();
    resolve(MANAGER_NORTH, parked.submissionId(), "REJECT", null).andExpect(status().isOk());

    resolve(MANAGER_NORTH, parked.submissionId(), "APPROVE", null)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SUBMISSION_NOT_REVIEWABLE"));

    assertThat(jobStatus(parked.job().id())).isEqualTo("ASSIGNED");
  }

  // ---------------------------------------------------------------- access

  @Test
  void resolve_isForbiddenForAnEngineerAndHiddenFromAnotherBranch() throws Exception {
    Parked parked = parkedByReschedule();

    resolve(ENGINEER_1, parked.submissionId(), "APPROVE", null).andExpect(status().isForbidden());
    resolve(MANAGER_SOUTH, parked.submissionId(), "APPROVE", null)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("SUBMISSION_NOT_FOUND"));
    resolve(MANAGER_NORTH, UUID.randomUUID().toString(), "APPROVE", null)
        .andExpect(status().isNotFound());

    assertThat(submissionCount(parked.job().id(), "NEEDS_REVIEW")).isEqualTo(1);
  }

  @Test
  void resolve_rejectsABodyWithoutADecision() throws Exception {
    Parked parked = parkedByReschedule();

    mvc.perform(
            post(COMPLETIONS + "/" + parked.submissionId() + "/resolve")
                .header("Authorization", bearer(token(MANAGER_NORTH)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("decision"));
  }

  // ---------------------------------------------------------------- queue and per-job list

  @Test
  void queue_showsOnlyTheCallersBranchAndOnlyWhatStillNeedsReview() throws Exception {
    Parked parked = parkedByReschedule();

    mvc.perform(get(COMPLETIONS).header("Authorization", bearer(token(MANAGER_NORTH))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalItems").value(1))
        .andExpect(jsonPath("$.items[0].id").value(parked.submissionId()))
        .andExpect(jsonPath("$.items[0].conflictReason").value("JOB_CHANGED"))
        .andExpect(jsonPath("$.items[0].evidence").isArray());
    mvc.perform(get(COMPLETIONS).header("Authorization", bearer(token(MANAGER_SOUTH))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalItems").value(0));
    mvc.perform(get(COMPLETIONS).header("Authorization", bearer(token(ENGINEER_1))))
        .andExpect(status().isForbidden());

    resolve(MANAGER_NORTH, parked.submissionId(), "REJECT", null).andExpect(status().isOk());
    mvc.perform(get(COMPLETIONS).header("Authorization", bearer(token(MANAGER_NORTH))))
        .andExpect(jsonPath("$.totalItems").value(0));
    mvc.perform(
            get(COMPLETIONS)
                .param("status", "REJECTED")
                .header("Authorization", bearer(token(MANAGER_NORTH))))
        .andExpect(jsonPath("$.totalItems").value(1));
  }

  @Test
  void queue_tellsTheOfficeWhoReportedAndWhatTheJobLooksLikeNow() throws Exception {
    Parked parked = parkedByReschedule();
    officeChange(
        MANAGER_NORTH,
        new Job(parked.job().id(), jobVersion(parked.job().id())),
        "cancel",
        "{\"reason\":\"Customer moved away\"}");

    mvc.perform(get(COMPLETIONS).header("Authorization", bearer(token(MANAGER_NORTH))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].engineerName").isNotEmpty())
        .andExpect(
            jsonPath("$.items[0].job.jobNumber").value(org.hamcrest.Matchers.startsWith("JOB-")))
        .andExpect(jsonPath("$.items[0].job.status").value("CANCELLED"))
        .andExpect(jsonPath("$.items[0].job.customerName").isNotEmpty())
        .andExpect(jsonPath("$.items[0].job.planName").isNotEmpty())
        .andExpect(jsonPath("$.items[0].job.address.city").isNotEmpty())
        .andExpect(jsonPath("$.items[0].job.cancelReason").value("Customer moved away"))
        .andExpect(jsonPath("$.items[0].job.cancelledAt").isNotEmpty());
  }

  @Test
  void jobCompletions_areListedForTheOfficeOfThatBranchOnly() throws Exception {
    Parked parked = parkedByReschedule();
    String url = JOBS + "/" + parked.job().id() + "/completions";

    mvc.perform(get(url).header("Authorization", bearer(token(MANAGER_NORTH))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalItems").value(1))
        .andExpect(jsonPath("$.items[0].devices[0].deviceType").value("ONT"));
    mvc.perform(get(url).header("Authorization", bearer(token(MANAGER_SOUTH))))
        .andExpect(status().isNotFound());
    mvc.perform(get(url).header("Authorization", bearer(token(ENGINEER_1))))
        .andExpect(status().isForbidden());
  }

  // ---------------------------------------------------------------- helpers

  /**
   * The office rescheduled the job while the engineer was offline, so their completion is parked.
   */
  private Parked parkedByReschedule() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    officeChange(
        MANAGER_NORTH,
        job,
        "reschedule",
        "{\"scheduledStart\":\"2026-12-06T05:00:00Z\",\"scheduledEnd\":\"2026-12-06T07:00:00Z\"}");
    String body =
        submit(job.id(), token(ENGINEER_1), completion(UUID.randomUUID(), job.version()))
            .andExpect(status().isConflict())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return new Parked(job, JsonPath.read(body, "$.submission.submissionId"));
  }

  private ResultActions resolve(String as, String submissionId, String decision, String note)
      throws Exception {
    String json =
        note == null
            ? "{\"decision\":\"%s\"}".formatted(decision)
            : "{\"decision\":\"%s\",\"note\":\"%s\"}".formatted(decision, note);
    return mvc.perform(
        post(COMPLETIONS + "/" + submissionId + "/resolve")
            .header("Authorization", bearer(token(as)))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json));
  }
}
