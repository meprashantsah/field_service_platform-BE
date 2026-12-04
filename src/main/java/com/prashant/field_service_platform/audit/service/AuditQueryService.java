package com.prashant.field_service_platform.audit.service;

import com.prashant.field_service_platform.audit.dto.AuditPage;
import com.prashant.field_service_platform.audit.dto.AuditQuery;
import com.prashant.field_service_platform.audit.dto.AuditRecordView;
import com.prashant.field_service_platform.audit.repository.AuditRepository;
import com.prashant.field_service_platform.shared.error.InvalidRequestException;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Newest-first audit list with a keyset cursor, limited to branches where the caller may audit. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuditQueryService {

  public static final int DEFAULT_SIZE = 20;
  public static final int MAX_SIZE = 100;

  private static final String READ = "audit:read";

  private final AuditRepository repository;

  public AuditPage find(AuditQuery query) {
    Set<UUID> scope = CurrentUser.current().branchesWith(READ);
    if (scope.isEmpty()) {
      return new AuditPage(List.of(), null);
    }
    if (query.size() < 1 || query.size() > MAX_SIZE) {
      throw new InvalidRequestException(
          "INVALID_PAGE_SIZE", "size must be between 1 and " + MAX_SIZE + ".");
    }
    Cursor cursor = query.cursor() == null ? null : Cursor.decode(query.cursor());

    // One extra row tells us whether another page exists.
    List<AuditRecordView> rows =
        repository.find(
            scope,
            query,
            cursor == null ? null : cursor.occurredAt(),
            cursor == null ? null : cursor.id(),
            query.size() + 1);

    if (rows.size() <= query.size()) {
      return new AuditPage(rows, null);
    }
    List<AuditRecordView> content = rows.subList(0, query.size());
    AuditRecordView last = content.get(content.size() - 1);
    return new AuditPage(content, new Cursor(last.occurredAt(), last.id()).encode());
  }

  /** Position of the last row on a page: opaque to clients. */
  private record Cursor(Instant occurredAt, UUID id) {

    String encode() {
      String raw = occurredAt + "|" + id;
      return Base64.getUrlEncoder()
          .withoutPadding()
          .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    static Cursor decode(String value) {
      try {
        String raw = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
        int split = raw.indexOf('|');
        return new Cursor(
            Instant.parse(raw.substring(0, split)), UUID.fromString(raw.substring(split + 1)));
      } catch (RuntimeException e) {
        throw new InvalidRequestException("INVALID_CURSOR", "The cursor is not valid.");
      }
    }
  }
}
