package com.prashant.field_service_platform.audit.repository;

import com.prashant.field_service_platform.audit.dto.AuditQuery;
import com.prashant.field_service_platform.audit.dto.AuditRecordView;
import com.prashant.field_service_platform.shared.audit.AuditEntry;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/**
 * Plain SQL on purpose: append-only inserts, a jsonb column and keyset paging (see CLAUDE.md
 * section 6).
 */
@Repository
@RequiredArgsConstructor
public class AuditRepository {

  private final JdbcClient jdbc;
  private final JsonMapper json;

  public void insert(
      AuditEntry entry,
      @Nullable UUID actorId,
      @Nullable String actorRole,
      @Nullable String traceId,
      @Nullable String ip,
      @Nullable String userAgent) {
    jdbc.sql(
            """
            INSERT INTO audit_record
              (actor_id, actor_role, branch_id, action, entity_type, entity_id, outcome,
               summary, trace_id, ip_address, user_agent)
            VALUES
              (:actorId, :actorRole, :branchId, :action, :entityType, :entityId, :outcome,
               CAST(:summary AS jsonb), :traceId, :ip, :userAgent)
            """)
        .param("actorId", actorId)
        .param("actorRole", actorRole)
        .param("branchId", entry.branchId())
        .param("action", entry.action())
        .param("entityType", entry.entityType())
        .param("entityId", entry.entityId())
        .param("outcome", entry.outcome().name())
        .param("summary", json.writeValueAsString(entry.summary()))
        .param("traceId", traceId)
        .param("ip", ip)
        .param("userAgent", userAgent)
        .update();
  }

  /** Newest first, inside {@code scope}; rows strictly after the cursor position when given. */
  public List<AuditRecordView> find(
      Set<UUID> scope,
      AuditQuery query,
      @Nullable Instant cursorAt,
      @Nullable UUID cursorId,
      int limit) {
    StringBuilder sql =
        new StringBuilder(
            """
            SELECT id, occurred_at, actor_id, actor_role, branch_id, action, entity_type,
                   entity_id, outcome, summary::text AS summary, trace_id
            FROM audit_record
            WHERE branch_id IN (:scope)
            """);
    Map<String, Object> params = new HashMap<>();
    params.put("scope", scope);
    if (query.entityType() != null) {
      sql.append(" AND entity_type = :entityType");
      params.put("entityType", query.entityType());
    }
    if (query.entityId() != null) {
      sql.append(" AND entity_id = :entityId");
      params.put("entityId", query.entityId());
    }
    if (query.actorId() != null) {
      sql.append(" AND actor_id = :actorId");
      params.put("actorId", query.actorId());
    }
    if (query.from() != null) {
      sql.append(" AND occurred_at >= :from");
      params.put("from", utc(query.from()));
    }
    if (query.to() != null) {
      sql.append(" AND occurred_at < :to");
      params.put("to", utc(query.to()));
    }
    if (cursorAt != null && cursorId != null) {
      sql.append(" AND (occurred_at, id) < (:cursorAt, :cursorId)");
      params.put("cursorAt", utc(cursorAt));
      params.put("cursorId", cursorId);
    }
    sql.append(" ORDER BY occurred_at DESC, id DESC LIMIT :limit");
    params.put("limit", limit);

    return jdbc.sql(sql.toString()).params(params).query((rs, i) -> toView(rs)).list();
  }

  private AuditRecordView toView(ResultSet rs) throws SQLException {
    return new AuditRecordView(
        rs.getObject("id", UUID.class),
        rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
        rs.getObject("actor_id", UUID.class),
        rs.getString("actor_role"),
        rs.getObject("branch_id", UUID.class),
        rs.getString("action"),
        rs.getString("entity_type"),
        rs.getObject("entity_id", UUID.class),
        rs.getString("outcome"),
        readSummary(rs.getString("summary")),
        rs.getString("trace_id"));
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> readSummary(@Nullable String value) {
    return value == null ? Map.of() : json.readValue(value, Map.class);
  }

  private static OffsetDateTime utc(Instant instant) {
    return instant.atOffset(ZoneOffset.UTC);
  }
}
