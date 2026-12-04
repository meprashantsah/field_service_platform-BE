package com.prashant.field_service_platform.installation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.prashant.field_service_platform.installation.service.EvidenceCleanup;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** Evidence files: register, upload to the real object store, confirm, then attach. */
class EvidenceApiTest extends CompletionTestBase {

  private static final byte[] PHOTO =
      "not really a jpeg, but bytes are bytes".getBytes(StandardCharsets.UTF_8);

  private final HttpClient http = HttpClient.newHttpClient();

  @Autowired private EvidenceCleanup cleanup;

  @Test
  void register_isIdempotentPerClientFileId() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    UUID clientFileId = UUID.randomUUID();

    String first =
        register(job, clientFileId, "image/jpeg", PHOTO.length)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PENDING_UPLOAD"))
            .andExpect(jsonPath("$.uploadUrl").isNotEmpty())
            .andExpect(jsonPath("$.uploadHeaders['Content-Type']").value("image/jpeg"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String second =
        register(job, clientFileId, "image/jpeg", PHOTO.length)
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(JsonPath.<String>read(second, "$.id"))
        .isEqualTo(JsonPath.<String>read(first, "$.id"));
    assertThat(count("installation_evidence")).isEqualTo(1);
  }

  @Test
  void register_withTheSameFileIdButADifferentFile_isRefused() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    UUID clientFileId = UUID.randomUUID();
    register(job, clientFileId, "image/jpeg", PHOTO.length).andExpect(status().isOk());

    register(job, clientFileId, "image/png", PHOTO.length)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CLIENT_FILE_ID_REUSED"));
  }

  @Test
  void register_validatesTypeAndSize() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);

    register(job, UUID.randomUUID(), "text/html", 100)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("contentType"));
    register(job, UUID.randomUUID(), "image/jpeg", 10L * 1024 * 1024 + 1)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("sizeBytes"));
    register(job, UUID.randomUUID(), "image/jpeg", 0).andExpect(status().isBadRequest());

    assertThat(count("installation_evidence")).isZero();
  }

  @Test
  void register_isHiddenFromOtherEngineersAndOffice() throws Exception {
    Job job = assignedJob("BR-SOUTH", MANAGER_SOUTH, ENGINEER_1);
    String body = slotBody(UUID.randomUUID(), "image/jpeg", PHOTO.length);

    mvc.perform(slotRequest(job.id(), ENGINEER_2, body)).andExpect(status().isNotFound());
    mvc.perform(slotRequest(job.id(), MANAGER_SOUTH, body)).andExpect(status().isForbidden());
  }

  @Test
  void confirm_acceptsTheRealFileAndIsSafeToRepeat() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    String slot =
        register(job, UUID.randomUUID(), "image/jpeg", PHOTO.length)
            .andReturn()
            .getResponse()
            .getContentAsString();
    upload(slot, PHOTO);

    confirm(job, slot, sha256(PHOTO))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UPLOADED"))
        .andExpect(jsonPath("$.uploadUrl").doesNotExist());
    confirm(job, slot, sha256(PHOTO)).andExpect(status().isOk());

    assertThat(
            jdbc.sql("SELECT sha256 FROM installation_evidence")
                .query(String.class)
                .single()
                .trim())
        .isEqualTo(sha256(PHOTO));
  }

  @Test
  void confirm_withTheWrongHashOrBeforeUploading_isRefused() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    String slot =
        register(job, UUID.randomUUID(), "image/jpeg", PHOTO.length)
            .andReturn()
            .getResponse()
            .getContentAsString();

    confirm(job, slot, sha256(PHOTO))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("EVIDENCE_NOT_UPLOADED"));

    upload(slot, PHOTO);
    confirm(job, slot, sha256("something else".getBytes(StandardCharsets.UTF_8)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("EVIDENCE_HASH_MISMATCH"));

    assertThat(jdbc.sql("SELECT status FROM installation_evidence").query(String.class).single())
        .isEqualTo("PENDING_UPLOAD");
  }

  @Test
  void confirm_aFileOfTheWrongSize_isRefused() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    String slot =
        register(job, UUID.randomUUID(), "image/jpeg", PHOTO.length + 5)
            .andReturn()
            .getResponse()
            .getContentAsString();
    upload(slot, PHOTO);

    confirm(job, slot, sha256(PHOTO))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("EVIDENCE_SIZE_MISMATCH"));
  }

  @Test
  void completion_attachesConfirmedEvidence_andKeepsItWhenParked() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    String evidenceId = uploadedEvidence(job);
    officeChange(MANAGER_NORTH, job, "cancel", "{\"reason\":\"gone\"}");

    submit(
            job.id(),
            token(ENGINEER_1),
            completion(
                UUID.randomUUID(),
                job.version(),
                device("SN-12345"),
                MATERIAL,
                "\"" + evidenceId + "\""))
        .andExpect(status().isConflict());

    assertThat(
            jdbc.sql("SELECT count(*) FROM installation_evidence WHERE submission_id IS NOT NULL")
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  @Test
  void completion_refusesUnconfirmedOrAlreadyUsedEvidence() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    String pending =
        JsonPath.read(
            register(job, UUID.randomUUID(), "image/jpeg", PHOTO.length)
                .andReturn()
                .getResponse()
                .getContentAsString(),
            "$.id");

    submit(
            job.id(),
            token(ENGINEER_1),
            completion(
                UUID.randomUUID(),
                job.version(),
                device("SN-12345"),
                MATERIAL,
                "\"" + pending + "\""))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("EVIDENCE_NOT_READY"));
    submit(
            job.id(),
            token(ENGINEER_1),
            completion(
                UUID.randomUUID(),
                job.version(),
                device("SN-12345"),
                MATERIAL,
                "\"" + UUID.randomUUID() + "\""))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("EVIDENCE_NOT_FOUND"));

    assertThat(count("installation_completion_submission")).isZero();
    assertThat(jobStatus(job.id())).isEqualTo("ASSIGNED");
  }

  @Test
  void cleanup_removesOldUnconfirmedSlotsButKeepsConfirmedOnes() throws Exception {
    Job job = assignedJob("BR-NORTH", MANAGER_NORTH, ENGINEER_1);
    register(job, UUID.randomUUID(), "image/jpeg", PHOTO.length).andExpect(status().isOk());
    uploadedEvidence(job);
    jdbc.sql("UPDATE installation_evidence SET created_at = now() - interval '2 days'").update();

    assertThat(cleanup.purgeUnconfirmed()).isEqualTo(1);

    assertThat(jdbc.sql("SELECT status FROM installation_evidence").query(String.class).single())
        .isEqualTo("UPLOADED");
  }

  // ---------------------------------------------------------------- helpers

  private String uploadedEvidence(Job job) throws Exception {
    String slot =
        register(job, UUID.randomUUID(), "image/jpeg", PHOTO.length)
            .andReturn()
            .getResponse()
            .getContentAsString();
    upload(slot, PHOTO);
    confirm(job, slot, sha256(PHOTO)).andExpect(status().isOk());
    return JsonPath.read(slot, "$.id");
  }

  private ResultActions register(Job job, UUID clientFileId, String contentType, long size)
      throws Exception {
    return mvc.perform(
        slotRequest(job.id(), ENGINEER_1, slotBody(clientFileId, contentType, size)));
  }

  private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder slotRequest(
      String jobId, String as, String body) throws Exception {
    return post(JOBS + "/" + jobId + "/evidence")
        .header("Authorization", bearer(token(as)))
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private static String slotBody(UUID clientFileId, String contentType, long size) {
    return "{\"clientFileId\":\"%s\",\"kind\":\"PHOTO\",\"contentType\":\"%s\",\"sizeBytes\":%d}"
        .formatted(clientFileId, contentType, size);
  }

  private ResultActions confirm(Job job, String slot, String sha256) throws Exception {
    return mvc.perform(
        post(JOBS
                + "/"
                + job.id()
                + "/evidence/"
                + JsonPath.<String>read(slot, "$.id")
                + "/uploaded")
            .header("Authorization", bearer(token(ENGINEER_1)))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"sha256\":\"" + sha256 + "\"}"));
  }

  /** Sends the bytes straight to the object store with the signed link, as the device would. */
  private void upload(String slot, byte[] content) throws Exception {
    HttpResponse<Void> response =
        http.send(
            HttpRequest.newBuilder(URI.create(JsonPath.read(slot, "$.uploadUrl")))
                .header("Content-Type", JsonPath.read(slot, "$.contentType"))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(content))
                .build(),
            HttpResponse.BodyHandlers.discarding());
    assertThat(response.statusCode()).isEqualTo(200);
  }

  private static String sha256(byte[] content) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
  }
}
