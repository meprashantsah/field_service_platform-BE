package com.prashant.field_service_platform.audit.service;

import com.prashant.field_service_platform.audit.repository.AuditRepository;
import com.prashant.field_service_platform.shared.audit.AuditEntry;
import com.prashant.field_service_platform.shared.audit.AuditPort;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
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
 * Adds who/where to an entry and stores it. MANDATORY: callers are already in their transaction.
 */
@Service
@RequiredArgsConstructor
class AuditService implements AuditPort {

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
}
