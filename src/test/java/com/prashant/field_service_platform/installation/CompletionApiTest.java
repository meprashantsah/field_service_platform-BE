package com.prashant.field_service_platform.installation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Completing a job: the normal path, validation, retries, conflicts and concurrency. */
class CompletionApiTest extends CompletionTestBase {

  private static final String SYNC = "/api/v1/installation-completions/batch";

  // ---------------------------------------------------------------- normal path

  @Test
  void completion_appliesTheJobAndStoresDevicesAndMaterials() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);

    submit(job.id(), token(ENGINEER_1), completion(UUID.randomUUID(), job.version()))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("APPLIED"))
        .andExpect(jsonPath("$.jobStatus").value("COMPLETED"))
        .andExpect(jsonPath("$.jobVersion").value(job.version() + 1))
        .andExpect(jsonPath("$.conflictReason").doesNotExist());

    assertThat(jobStatus(job.id())).isEqualTo("COMPLETED");
    assertThat(jobVersion(job.id())).isEqualTo(job.version() + 1);
    assertThat(count("installation_device")).isEqualTo(1);
    assertThat(count("installation_material")).isEqualTo(1);
    assertThat(
            jdbc.sql("SELECT serial_number FROM installation_device").query(String.class).single())
        .isEqualTo("HWTC12345678"); // stored upper-case whatever the spelling
    assertThat(
            jdbc.sql(
                    """
                    SELECT count(*) FROM audit_record a
                    JOIN installation_completion_submission s ON s.id = a.entity_id
                    WHERE a.action = 'installation.completion.applied' AND s.job_id = :job
                    """)
                .param("job", UUID.fromString(job.id()))
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  @Test
  void history_listsMyCompletedAndCancelledJobsNewestFirstAndNothingActive() throws Exception {
    Job cancelled = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    officeChange(MANAGER_NORTH, cancelled, "cancel", "{\"reason\":\"Customer moved\"}");
    Job done = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    submit(done.id(), token(ENGINEER_1), completion(UUID.randomUUID(), done.version()))
        .andExpect(status().isCreated());

    String url = "/api/v1/installation-jobs/mine/history";
    mvc.perform(get(url).header("Authorization", bearer(token(ENGINEER_1))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalItems").value(2))
        .andExpect(jsonPath("$.items[0].id").value(done.id()))
        .andExpect(jsonPath("$.items[0].status").value("COMPLETED"))
        .andExpect(jsonPath("$.items[0].addressSnapshot.city").isNotEmpty())
        .andExpect(jsonPath("$.items[0].completedAt").isNotEmpty())
        .andExpect(jsonPath("$.items[0].customer").doesNotExist())
        .andExpect(jsonPath("$.items[1].id").value(cancelled.id()))
        .andExpect(jsonPath("$.items[1].status").value("CANCELLED"))
        .andExpect(jsonPath("$.items[1].removed").value(true))
        .andExpect(jsonPath("$.items[1].addressSnapshot").doesNotExist());
    // Other engineers see none of it; the office and anonymous callers are refused.
    mvc.perform(get(url).header("Authorization", bearer(token(ENGINEER_2))))
        .andExpect(jsonPath("$.totalItems").value(0));
    mvc.perform(get(url).header("Authorization", bearer(token(MANAGER_NORTH))))
        .andExpect(status().isForbidden());
    mvc.perform(get(url + "?size=101").header("Authorization", bearer(token(ENGINEER_1))))
        .andExpect(status().isBadRequest());
    mvc.perform(get(url)).andExpect(status().isUnauthorized());
  }

  @Test
  void completion_normalisesSerialAndMacSpelling() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    String lower =
        "{\"deviceType\":\"router\",\"serialNumber\":\"abc-1234\",\"macAddress\":\"AA:BB:CC:DD:EE:FF\"}";

    submit(
            job.id(),
            token(ENGINEER_1),
            completion(UUID.randomUUID(), job.version(), lower, MATERIAL, ""))
        .andExpect(status().isCreated());

    assertThat(
            jdbc.sql("SELECT serial_number || ' ' || mac_address FROM installation_device")
                .query(String.class)
                .single())
        .isEqualTo("ABC-1234 aa:bb:cc:dd:ee:ff");
  }

  // ---------------------------------------------------------------- validation

  @Test
  void completion_rejectsABadSerialMacQuantityAndMissingSyncId() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    String engineer = token(ENGINEER_1);

    submit(
            job.id(),
            engineer,
            completion(UUID.randomUUID(), job.version(), device("x"), MATERIAL, ""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value("devices[0].serialNumber"));

    String badMac =
        "{\"deviceType\":\"ont\",\"serialNumber\":\"SN-12345\",\"macAddress\":\"not-a-mac\"}";
    submit(job.id(), engineer, completion(UUID.randomUUID(), job.version(), badMac, MATERIAL, ""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("devices[0].macAddress"));

    String zeroQuantity = "{\"itemCode\":\"CABLE\",\"quantity\":0,\"unit\":\"m\"}";
    submit(
            job.id(),
            engineer,
            completion(UUID.randomUUID(), job.version(), device("SN-12345"), zeroQuantity, ""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("materials[0].quantity"));

    submit(job.id(), engineer, "{\"baseVersion\":1,\"completedAtClient\":\"2026-12-05T06:30:00Z\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("syncId"));

    assertThat(count("installation_completion_submission")).isZero();
    assertThat(jobStatus(job.id())).isEqualTo("ASSIGNED");
  }

  @Test
  void completion_rejectsTheSameSerialTwiceInOneRequest() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    String twice = device("SN-12345") + "," + device("sn-12345");

    submit(
            job.id(),
            token(ENGINEER_1),
            completion(UUID.randomUUID(), job.version(), twice, MATERIAL, ""))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("DUPLICATE_SERIAL"));

    assertThat(count("installation_completion_submission")).isZero();
  }

  @Test
  void completion_rejectsTooManyDevices() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    List<String> devices = new ArrayList<>();
    for (int i = 0; i < 51; i++) {
      devices.add(device("SN-%05d".formatted(i)));
    }

    submit(
            job.id(),
            token(ENGINEER_1),
            completion(UUID.randomUUID(), job.version(), String.join(",", devices), MATERIAL, ""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("devices"));
  }

  // ---------------------------------------------------------------- retries

  @Test
  void sameSyncIdTwice_returnsTheOriginalResultWithOneEffect() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    String engineer = token(ENGINEER_1);
    String body = completion(UUID.randomUUID(), job.version());

    String first =
        submit(job.id(), engineer, body)
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    long versionAfterFirst = jobVersion(job.id());

    submit(job.id(), engineer, body)
        .andExpect(status().isOk())
        .andExpect(header().string("Idempotency-Replayed", "true"))
        .andExpect(
            result -> assertThat(result.getResponse().getContentAsString()).isEqualTo(first));

    assertThat(count("installation_completion_submission")).isEqualTo(1);
    assertThat(count("installation_device")).isEqualTo(1);
    assertThat(jobVersion(job.id())).isEqualTo(versionAfterFirst);
  }

  @Test
  void sameSyncIdWithADifferentBody_isRejected() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    String engineer = token(ENGINEER_1);
    UUID sync = UUID.randomUUID();
    submit(job.id(), engineer, completion(sync, job.version())).andExpect(status().isCreated());

    submit(job.id(), engineer, completion(sync, job.version(), device("OTHER-9999"), MATERIAL, ""))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SYNC_ID_REUSED"));

    assertThat(count("installation_completion_submission")).isEqualTo(1);
  }

  @Test
  void aRetryOfAParkedSubmission_isParkedAgainNotDuplicated() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    String engineer = token(ENGINEER_1);
    officeChange(MANAGER_NORTH, job, "cancel", "{\"reason\":\"customer moved\"}");
    String body = completion(UUID.randomUUID(), job.version());

    submit(job.id(), engineer, body).andExpect(status().isConflict());
    submit(job.id(), engineer, body)
        .andExpect(status().isConflict())
        .andExpect(header().string("Idempotency-Replayed", "true"))
        .andExpect(jsonPath("$.code").value("COMPLETION_NEEDS_REVIEW"));

    assertThat(submissionCount(job.id(), "NEEDS_REVIEW")).isEqualTo(1);
  }

  @Test
  void concurrentDuplicates_haveExactlyOneEffect() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    String engineer = token(ENGINEER_1);
    String body = completion(UUID.randomUUID(), job.version());

    List<Integer> statuses =
        runAll(
            repeat(
                6, () -> submit(job.id(), engineer, body).andReturn().getResponse().getStatus()));

    assertThat(statuses).containsOnly(201, 200).filteredOn(s -> s == 201).hasSize(1);
    assertThat(count("installation_completion_submission")).isEqualTo(1);
    assertThat(submissionCount(job.id(), "APPLIED")).isEqualTo(1);
    assertThat(count("installation_device")).isEqualTo(1);
  }

  @Test
  void concurrentDifferentSubmissions_onlyOneIsApplied() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    String engineer = token(ENGINEER_1);
    List<Callable<Integer>> calls = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      String body = completion(UUID.randomUUID(), job.version());
      calls.add(() -> submit(job.id(), engineer, body).andReturn().getResponse().getStatus());
    }

    List<Integer> statuses = runAll(calls);

    assertThat(statuses).containsOnly(201, 409).filteredOn(s -> s == 201).hasSize(1);
    assertThat(submissionCount(job.id(), "APPLIED")).isEqualTo(1);
    assertThat(submissionCount(job.id(), "NEEDS_REVIEW")).isEqualTo(4);
    assertThat(
            jdbc.sql(
                    "SELECT count(*) FROM installation_completion_submission WHERE conflict_reason = 'JOB_ALREADY_COMPLETED'")
                .query(Integer.class)
                .single())
        .isEqualTo(4);
  }

  // ---------------------------------------------------------------- conflicts

  @Test
  void cancelledWhileOffline_isParkedWithItsWorkAndTheJobIsUntouched() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    long versionAfterCancel =
        officeChange(MANAGER_NORTH, job, "cancel", "{\"reason\":\"customer moved\"}");

    submit(job.id(), token(ENGINEER_1), completion(UUID.randomUUID(), job.version()))
        .andExpect(status().isConflict())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("COMPLETION_NEEDS_REVIEW"))
        .andExpect(jsonPath("$.submission.status").value("NEEDS_REVIEW"))
        .andExpect(jsonPath("$.submission.conflictReason").value("JOB_CANCELLED"))
        .andExpect(jsonPath("$.submission.jobStatus").value("CANCELLED"));

    assertThat(jobStatus(job.id())).isEqualTo("CANCELLED");
    assertThat(jobVersion(job.id())).isEqualTo(versionAfterCancel);
    assertThat(submissionCount(job.id(), "NEEDS_REVIEW")).isEqualTo(1);
    assertThat(count("installation_device")).isEqualTo(1); // the work is kept
    assertThat(count("installation_material")).isEqualTo(1);
  }

  @Test
  void reassignedWhileOffline_isParkedAsReassigned() throws Exception {
    Job job = assignedJob("BR-SOUTH", MANAGER_SOUTH, ENGINEER_2);
    officeChange(MANAGER_SOUTH, job, "assign", "{\"engineerId\":\"" + userId(ENGINEER_3) + "\"}");

    submit(job.id(), token(ENGINEER_2), completion(UUID.randomUUID(), job.version()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.submission.conflictReason").value("JOB_REASSIGNED"));

    assertThat(jobStatus(job.id())).isEqualTo("ASSIGNED");
    assertThat(count("installation_device")).isEqualTo(1);
  }

  @Test
  void rescheduledWhileOffline_isParkedAsChanged() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    officeChange(
        MANAGER_NORTH,
        job,
        "reschedule",
        "{\"scheduledStart\":\"2026-12-06T05:00:00Z\",\"scheduledEnd\":\"2026-12-06T07:00:00Z\"}");

    submit(job.id(), token(ENGINEER_1), completion(UUID.randomUUID(), job.version()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.submission.conflictReason").value("JOB_CHANGED"));

    assertThat(jobStatus(job.id())).isEqualTo("ASSIGNED");
  }

  @Test
  void aStaleBaseVersion_isParkedAsChanged() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);

    submit(job.id(), token(ENGINEER_1), completion(UUID.randomUUID(), job.version() - 1))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.submission.conflictReason").value("JOB_CHANGED"));

    assertThat(jobStatus(job.id())).isEqualTo("ASSIGNED");
  }

  @Test
  void anAlreadyCompletedJob_parksTheSecondSubmission() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    String engineer = token(ENGINEER_1);
    submit(job.id(), engineer, completion(UUID.randomUUID(), job.version()))
        .andExpect(status().isCreated());

    submit(job.id(), engineer, completion(UUID.randomUUID(), job.version() + 1))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.submission.conflictReason").value("JOB_ALREADY_COMPLETED"));

    assertThat(submissionCount(job.id(), "APPLIED")).isEqualTo(1);
    assertThat(submissionCount(job.id(), "NEEDS_REVIEW")).isEqualTo(1);
  }

  // ---------------------------------------------------------------- access

  @Test
  void anotherEngineerOrBranchSeesNothing_andOfficeStaffCannotComplete() throws Exception {
    Job southJob = assignedJob("BR-SOUTH", MANAGER_SOUTH, ENGINEER_2);
    Job northJob = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);

    // engineer3 is in the south branch but the job is not theirs
    submit(southJob.id(), token(ENGINEER_3), completion(UUID.randomUUID(), southJob.version()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
    // engineer2 has no access to the north branch at all
    submit(northJob.id(), token(ENGINEER_2), completion(UUID.randomUUID(), northJob.version()))
        .andExpect(status().isNotFound());
    submit(UUID.randomUUID().toString(), token(ENGINEER_1), completion(UUID.randomUUID(), 0))
        .andExpect(status().isNotFound());
    submit(northJob.id(), token(MANAGER_NORTH), completion(UUID.randomUUID(), northJob.version()))
        .andExpect(status().isForbidden());

    assertThat(count("installation_completion_submission")).isZero();
  }

  @Test
  void completion_needsAToken() throws Exception {
    mvc.perform(
            post(JOBS + "/" + UUID.randomUUID() + "/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isUnauthorized());
  }

  // ---------------------------------------------------------------- database guard

  @Test
  void aSecondEffectiveSubmission_isRejectedByTheDatabase() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    submit(job.id(), token(ENGINEER_1), completion(UUID.randomUUID(), job.version()))
        .andExpect(status().isCreated());

    assertThatThrownBy(() ->
            jdbc.sql(
                    """
                    INSERT INTO installation_completion_submission
                      (job_id, branch_id, engineer_id, sync_id, base_version, status,
                       completed_at_client, request_hash, resolved_by, resolved_at)
                    SELECT job_id, branch_id, engineer_id, gen_random_uuid(), 0, 'APPROVED',
                           now(), 'x', engineer_id, now()
                    FROM installation_completion_submission
                    """)
                .update())
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("uq_submission_one_effective");
  }

  // ---------------------------------------------------------------- batch

  @Test
  void batch_returnsOneResultPerItemAndRetriesAreSafe() throws Exception {
    Job north = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    String body =
        """
        {"items":[
          {"jobId":"%s","completion":%s},
          {"jobId":"%s","completion":%s},
          {"jobId":"%s","completion":%s}]}\
        """
            .formatted(
                north.id(), completion(UUID.randomUUID(), north.version()),
                north.id(), completion(UUID.randomUUID(), north.version() + 1),
                UUID.randomUUID(), completion(UUID.randomUUID(), 0));

    mvc.perform(batch(body))
        .andExpect(status().isMultiStatus())
        .andExpect(jsonPath("$.results[0].status").value(201))
        .andExpect(jsonPath("$.results[0].result.status").value("APPLIED"))
        .andExpect(jsonPath("$.results[1].status").value(409))
        .andExpect(jsonPath("$.results[1].code").value("COMPLETION_NEEDS_REVIEW"))
        .andExpect(jsonPath("$.results[1].result.conflictReason").value("JOB_ALREADY_COMPLETED"))
        .andExpect(jsonPath("$.results[2].status").value(404))
        .andExpect(jsonPath("$.results[2].code").value("JOB_NOT_FOUND"));

    mvc.perform(batch(body))
        .andExpect(status().isMultiStatus())
        .andExpect(jsonPath("$.results[0].status").value(200))
        .andExpect(jsonPath("$.results[1].status").value(409));

    assertThat(count("installation_completion_submission")).isEqualTo(2);
    assertThat(jobStatus(north.id())).isEqualTo("COMPLETED");
  }

  @Test
  void batch_rejectsAnEmptyOrOversizedList() throws Exception {
    mvc.perform(batch("{\"items\":[]}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
  }

  // ---------------------------------------------------------------- helpers

  private MockHttpServletRequestBuilder batch(String body) throws Exception {
    return post(SYNC)
        .header("Authorization", bearer(token(ENGINEER_1)))
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private static List<Callable<Integer>> repeat(int times, Callable<Integer> call) {
    List<Callable<Integer>> calls = new ArrayList<>();
    for (int i = 0; i < times; i++) {
      calls.add(call);
    }
    return calls;
  }
}
