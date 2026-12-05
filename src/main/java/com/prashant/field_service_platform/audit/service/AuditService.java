package com.prashant.field_service_platform.audit.service;

import com.prashant.field_service_platform.audit.dto.AuditPage;
import com.prashant.field_service_platform.audit.dto.AuditQuery;
import com.prashant.field_service_platform.audit.dto.AuditRecordView;
import com.prashant.field_service_platform.audit.repository.AuditRepository;
import com.prashant.field_service_platform.shared.audit.AuditEntry;
import com.prashant.field_service_platform.shared.audit.AuditPort;
import com.prashant.field_service_platform.shared.error.InvalidRequestException;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The audit trail: stores entries for the other modules (MANDATORY: callers are already in their
 * transaction) and lists them newest first with a keyset cursor, limited to the caller's branches.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuditService implements AuditPort {

  private static final int MAX_USER_AGENT = 255;

  private final AuditRepository repository;

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void record(AuditEntry entry) {
    CurrentUser user = CurrentUser.currentIfPresent().orElse(null);
    HttpServletRequest request = currentRequest();
    repository.insert(
        entry,
        user == null ? null : user.userId(),
        actorRole(user, entry.branchId()),
        MDC.get("traceId"),
        request == null ? null : request.getRemoteAddr(),
        request == null ? null : truncate(request.getHeader("User-Agent")));
  }

  private static final int DEFAULT_SIZE = 20;
  public static final int MAX_SIZE = 100;

  private static final String READ = "audit:read";

  public AuditPage find(AuditQuery query) {
    Set<UUID> scope = CurrentUser.current().branchesWith(READ);
    if (scope.isEmpty()) {
      return new AuditPage(List.of(), null);
    }
    int size = query.size() == null ? DEFAULT_SIZE : query.size();
    if (size < 1 || size > MAX_SIZE) {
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
            size + 1);

    if (rows.size() <= size) {
      return new AuditPage(rows, null);
    }
    List<AuditRecordView> content = rows.subList(0, size);
    AuditRecordView last = content.get(content.size() - 1);
    return new AuditPage(content, new Cursor(last.occurredAt(), last.id()).encode());
  }

  /** The user's role(s) in the branch the action happened in; none for non-branch events. */
  private static @Nullable String actorRole(@Nullable CurrentUser user, @Nullable UUID branchId) {
    if (user == null || branchId == null || !user.branches().containsKey(branchId)) {
      return null;
    }
    return String.join(",", user.branches().get(branchId).roles().stream().sorted().toList());
  }

  private static @Nullable HttpServletRequest currentRequest() {
    RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
    return attributes instanceof ServletRequestAttributes servlet ? servlet.getRequest() : null;
  }

  private static @Nullable String truncate(@Nullable String value) {
    return value == null || value.length() <= MAX_USER_AGENT
        ? value
        : value.substring(0, MAX_USER_AGENT);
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
