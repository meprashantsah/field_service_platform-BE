package com.prashant.field_service_platform.installation;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** Shared set-up for the completion tests: jobs in a known state, requests, and DB checks. */
abstract class CompletionTestBase extends AbstractPostgresIntegrationTest {

  static final String JOBS = "/api/v1/installation-jobs";
  static final String MANAGER_NORTH = "manager.north@example.test";
  static final String MANAGER_SOUTH = "manager.south@example.test";
  static final String ENGINEER_1 = "engineer1@example.test"; // north
  static final String ENGINEER_2 = "engineer2@example.test"; // south
  static final String ENGINEER_3 = "engineer3@example.test"; // south

  static final String MATERIAL =
      "{\"itemCode\":\"CABLE-FTTH\",\"description\":\"Drop cable\",\"quantity\":35.5,\"unit\":\"m\"}";

  /** A job and the version the engineer would have last seen (right after assignment). */
  record Job(String id, long version) {}

  private final Map<String, String> tokens = new HashMap<>();

  @BeforeEach
  void cleanJobs() {
    deleteAllJobs();
  }

  String token(String email) throws Exception {
    String cached = tokens.get(email);
    if (cached == null) {
      cached = login(email);
      tokens.put(email, cached);
    }
    return cached;
  }

  /** A job for the branch's first pending service, created and assigned by the manager. */
  Job assignedJob(String branchCode, String managerEmail, String engineerEmail) throws Exception {
    String manager = token(managerEmail);
    String created =
        mvc.perform(
                post(JOBS)
                    .header("Authorization", bearer(manager))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"serviceId\":\"%s\",\"scheduledStart\":\"2026-12-05T05:00:00Z\",\"scheduledEnd\":\"2026-12-05T07:00:00Z\"}"
                            .formatted(serviceId(branchCode))))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String id = JsonPath.read(created, "$.id");
    String assigned =
        mvc.perform(
                post(JOBS + "/" + id + "/assign")
                    .header("Authorization", bearer(manager))
                    .header("If-Match", "\"0\"")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"engineerId\":\"" + userId(engineerEmail) + "\"}"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return new Job(id, ((Number) JsonPath.read(assigned, "$.version")).longValue());
  }

  /** An office change (assign, reschedule or cancel); returns the job's new version. */
  long officeChange(String managerEmail, Job job, String action, String body) throws Exception {
    String response =
        mvc.perform(
                post(JOBS + "/" + job.id() + "/" + action)
                    .header("Authorization", bearer(token(managerEmail)))
                    .header("If-Match", "\"" + job.version() + "\"")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return ((Number) JsonPath.read(response, "$.version")).longValue();
  }

  ResultActions submit(String jobId, String token, String body) throws Exception {
    return mvc.perform(
        post(JOBS + "/" + jobId + "/completions")
            .header("Authorization", bearer(token))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  static String completion(UUID syncId, long baseVersion) {
    return completion(syncId, baseVersion, device("HWTC12345678"), MATERIAL, "");
  }

  static String completion(
      UUID syncId, long baseVersion, String devices, String materials, String evidenceIds) {
    return """
    {"syncId":"%s","baseVersion":%d,"completedAtClient":"2026-12-05T06:30:00Z","notes":"done",
     "devices":[%s],"materials":[%s],"evidenceIds":[%s]}\
    """
        .formatted(syncId, baseVersion, devices, materials, evidenceIds);
  }

  static String device(String serial) {
    return "{\"deviceType\":\"ont\",\"manufacturer\":\"Huawei\",\"model\":\"HG8145\",\"serialNumber\":\"%s\",\"macAddress\":\"00:1A:2B:3C:4D:5E\"}"
        .formatted(serial);
  }

  // ---------------------------------------------------------------- database checks

  String jobStatus(String jobId) {
    return jdbc.sql("SELECT status FROM installation_job WHERE id = :id")
        .param("id", UUID.fromString(jobId))
        .query(String.class)
        .single();
  }

  long jobVersion(String jobId) {
    return jdbc.sql("SELECT version FROM installation_job WHERE id = :id")
        .param("id", UUID.fromString(jobId))
        .query(Long.class)
        .single();
  }

  int submissionCount(String jobId, String status) {
    return jdbc.sql(
            "SELECT count(*) FROM installation_completion_submission WHERE job_id = :id AND status = :status")
        .param("id", UUID.fromString(jobId))
        .param("status", status)
        .query(Integer.class)
        .single();
  }

  int count(String table) {
    return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
  }

  UUID serviceId(String branchCode) {
    return jdbc.sql(
            """
            SELECT s.id FROM subscription_service s JOIN branch_branch b ON b.id = s.branch_id
            WHERE b.code = :code ORDER BY s.service_number LIMIT 1
            """)
        .param("code", branchCode)
        .query(UUID.class)
        .single();
  }

  UUID userId(String email) {
    return jdbc.sql("SELECT id FROM identity_user WHERE email = :email")
        .param("email", email)
        .query(UUID.class)
        .single();
  }

  /** Starts all calls at the same moment and collects their results. */
  List<Integer> runAll(List<Callable<Integer>> calls) throws Exception {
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
