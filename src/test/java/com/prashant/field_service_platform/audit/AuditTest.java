package com.prashant.field_service_platform.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.prashant.field_service_platform.shared.audit.AuditEntry;
import com.prashant.field_service_platform.shared.audit.AuditPort;
import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

class AuditTest extends AbstractPostgresIntegrationTest {

  @Autowired private AuditPort audit;
  @Autowired private TransactionTemplate transaction;

  @Test
  void recordOutsideATransaction_isRefused() {
    assertThatThrownBy(() -> audit.record(entry(UUID.randomUUID(), branch("BR-NORTH"))))
        .isInstanceOf(IllegalTransactionStateException.class);
  }

  @Test
  void recordRollsBackWithTheChangeItDescribes() {
    UUID entityId = UUID.randomUUID();

    assertThatThrownBy(() ->
            transaction.executeWithoutResult(status -> {
              audit.record(entry(entityId, branch("BR-NORTH")));
              throw new IllegalStateException("the business change failed");
            }))
        .isInstanceOf(IllegalStateException.class);

    assertThat(countFor(entityId)).isZero();
  }

  @Test
  void recordedRowsCannotBeUpdatedOrDeleted() {
    UUID entityId = UUID.randomUUID();
    transaction.executeWithoutResult(status -> audit.record(entry(entityId, branch("BR-NORTH"))));
    assertThat(countFor(entityId)).isEqualTo(1);

    assertThatThrownBy(() ->
            jdbc.sql("UPDATE audit_record SET action = 'tampered' WHERE entity_id = :id")
                .param("id", entityId)
                .update())
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(() ->
            jdbc.sql("DELETE FROM audit_record WHERE entity_id = :id")
                .param("id", entityId)
                .update())
        .isInstanceOf(DataAccessException.class);
    assertThat(countFor(entityId)).isEqualTo(1);
  }

  @Test
  void list_isScopedToTheBranchesWhereTheCallerMayAudit() throws Exception {
    UUID northEntity = UUID.randomUUID();
    UUID southEntity = UUID.randomUUID();
    transaction.executeWithoutResult(status -> {
      audit.record(entry(northEntity, branch("BR-NORTH")));
      audit.record(entry(southEntity, branch("BR-SOUTH")));
    });

    String north = bearer(login("manager.north@example.test"));
    mvc.perform(
            get("/api/v1/audit-records")
                .param("entityId", northEntity.toString())
                .header("Authorization", north))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1));
    // Asking for the other branch's record by id narrows to nothing; it never widens the scope.
    mvc.perform(
            get("/api/v1/audit-records")
                .param("entityId", southEntity.toString())
                .header("Authorization", north))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(0));

    String admin = bearer(login("admin@example.test"));
    mvc.perform(
            get("/api/v1/audit-records")
                .param("entityId", southEntity.toString())
                .header("Authorization", admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1));
  }

  @Test
  void list_isForbiddenWithoutTheAuditPermission() throws Exception {
    mvc.perform(
            get("/api/v1/audit-records")
                .header("Authorization", bearer(login("engineer1@example.test"))))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
  }

  @Test
  void list_pagesWithAKeysetCursorWithoutRepeatsOrGaps() throws Exception {
    UUID entityId = UUID.randomUUID();
    UUID north = branch("BR-NORTH");
    for (int i = 0; i < 5; i++) {
      transaction.executeWithoutResult(status -> audit.record(entry(entityId, north)));
    }
    String token = bearer(login("manager.north@example.test"));

    List<String> seen = new ArrayList<>();
    String cursor = null;
    int pages = 0;
    do {
      var request =
          get("/api/v1/audit-records")
              .param("entityId", entityId.toString())
              .param("size", "2")
              .header("Authorization", token);
      if (cursor != null) {
        request.param("cursor", cursor);
      }
      String body =
          mvc.perform(request)
              .andExpect(status().isOk())
              .andReturn()
              .getResponse()
              .getContentAsString();
      seen.addAll(JsonPath.read(body, "$.content[*].id"));
      cursor = JsonPath.read(body, "$.nextCursor");
      pages++;
    } while (cursor != null);

    assertThat(pages).isEqualTo(3);
    assertThat(seen).hasSize(5);
    Set<String> unique = new HashSet<>(seen);
    assertThat(unique).hasSize(5);
  }

  @Test
  void list_rejectsABadCursorAndABadSize() throws Exception {
    String token = bearer(login("manager.north@example.test"));

    mvc.perform(
            get("/api/v1/audit-records")
                .param("cursor", "not-a-cursor")
                .header("Authorization", token))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
    mvc.perform(get("/api/v1/audit-records").param("size", "101").header("Authorization", token))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_PAGE_SIZE"));
  }

  private static AuditEntry entry(UUID entityId, UUID branchId) {
    return AuditEntry.builder()
        .action("test.recorded")
        .entityType("TEST")
        .entityId(entityId)
        .branchId(branchId)
        .summary(Map.of("before", "a", "after", "b"))
        .build();
  }

  private int countFor(UUID entityId) {
    return jdbc.sql("SELECT count(*) FROM audit_record WHERE entity_id = :id")
        .param("id", entityId)
        .query(Integer.class)
        .single();
  }

  private UUID branch(String code) {
    return jdbc.sql("SELECT id FROM branch_branch WHERE code = :code")
        .param("code", code)
        .query(UUID.class)
        .single();
  }
}
