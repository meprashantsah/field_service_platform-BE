package com.prashant.field_service_platform.shared.idempotency;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Table access for {@code shared_idempotency_key}. The unique (scope, key) constraint decides which
 * of two concurrent identical requests wins; no application-level check is involved.
 */
@RequiredArgsConstructor
class IdempotencyStore {

  record Entry(
      String requestHash, String status, @Nullable Integer responseStatus, @Nullable String body) {}

  private final JdbcClient jdbc;

  /** Returns true if this call created the key (it is the first request). */
  boolean tryStart(String scope, String key, String requestHash, Instant expiresAt) {
    int inserted =
        jdbc.sql(
                """
                INSERT INTO shared_idempotency_key (scope, idempotency_key, request_hash, status, expires_at)
                VALUES (:scope, :key, :hash, 'IN_PROGRESS', :expires)
                ON CONFLICT (scope, idempotency_key) DO NOTHING
                """)
            .param("scope", scope)
            .param("key", key)
            .param("hash", requestHash)
            .param("expires", OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC))
            .update();
    return inserted == 1;
  }

  Optional<Entry> find(String scope, String key) {
    return jdbc.sql(
            """
            SELECT request_hash, status, response_status, response_body::text AS body
            FROM shared_idempotency_key WHERE scope = :scope AND idempotency_key = :key
            """)
        .param("scope", scope)
        .param("key", key)
        .query((rs, row) ->
            new Entry(
                rs.getString("request_hash"),
                rs.getString("status"),
                (Integer) rs.getObject("response_status"),
                rs.getString("body")))
        .optional();
  }

  void complete(String scope, String key, int responseStatus, @Nullable String body, Instant now) {
    jdbc.sql(
            """
            UPDATE shared_idempotency_key
            SET status = 'COMPLETED', response_status = :status,
                response_body = CAST(CAST(:body AS text) AS jsonb), completed_at = :now
            WHERE scope = :scope AND idempotency_key = :key
            """)
        .param("status", responseStatus)
        .param("body", body)
        .param("now", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
        .param("scope", scope)
        .param("key", key)
        .update();
  }

  /** Frees the key so the client may retry (used when the request failed with a server error). */
  void release(String scope, String key) {
    jdbc.sql("DELETE FROM shared_idempotency_key WHERE scope = :scope AND idempotency_key = :key")
        .param("scope", scope)
        .param("key", key)
        .update();
  }
}
