package com.prashant.field_service_platform.shared.idempotency;

import com.prashant.field_service_platform.shared.security.CurrentUser;
import com.prashant.field_service_platform.shared.web.Problems;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Makes retried POSTs safe. A POST with an {@code Idempotency-Key} runs once per (user, path, key):
 * the same key and body replays the stored response, a different body is rejected (422), and a
 * duplicate that arrives while the first is still running gets 409.
 */
@RequiredArgsConstructor
class IdempotencyFilter extends OncePerRequestFilter {

  static final String KEY_HEADER = "Idempotency-Key";
  static final String REPLAYED_HEADER = "Idempotency-Replayed";

  private static final Pattern VALID_KEY = Pattern.compile("[A-Za-z0-9_-]{8,100}");
  private static final Duration KEEP_FOR = Duration.ofHours(24);
  private static final int MAX_BODY_BYTES = 1024 * 1024;

  private final IdempotencyStore store;
  private final Clock clock;
  private final JsonMapper jsonMapper;

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String key = request.getHeader(KEY_HEADER);
    Optional<CurrentUser> user = CurrentUser.currentIfPresent();
    if (!"POST".equals(request.getMethod()) || key == null || user.isEmpty()) {
      chain.doFilter(request, response);
      return;
    }
    if (!VALID_KEY.matcher(key).matches()) {
      reject(
          response,
          HttpStatus.BAD_REQUEST,
          "INVALID_IDEMPOTENCY_KEY",
          "Idempotency-Key must be 8-100 letters, digits, '-' or '_'.");
      return;
    }
    byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
    if (body.length > MAX_BODY_BYTES) {
      reject(
          response,
          HttpStatus.CONTENT_TOO_LARGE,
          "PAYLOAD_TOO_LARGE",
          "Request body is too large.");
      return;
    }

    String scope = user.get().userId() + ":POST:" + request.getRequestURI();
    String hash = sha256(body);
    if (!store.tryStart(scope, key, hash, clock.instant().plus(KEEP_FOR))) {
      replayOrReject(scope, key, hash, response);
      return;
    }
    runOnce(scope, key, new CachedBodyRequest(request, body), response, chain);
  }

  private void runOnce(
      String scope,
      String key,
      CachedBodyRequest request,
      HttpServletResponse response,
      FilterChain chain)
      throws ServletException, IOException {
    ContentCachingResponseWrapper wrapped = new ContentCachingResponseWrapper(response);
    boolean finished = false;
    try {
      chain.doFilter(request, wrapped);
      if (wrapped.getStatus() >= 500) {
        store.release(scope, key); // let the client retry after a server error
      } else {
        store.complete(scope, key, wrapped.getStatus(), jsonBody(wrapped), clock.instant());
      }
      finished = true;
    } finally {
      if (!finished) {
        store.release(scope, key);
      }
      wrapped.copyBodyToResponse();
    }
  }

  private void replayOrReject(String scope, String key, String hash, HttpServletResponse response)
      throws IOException {
    IdempotencyStore.Entry stored = store.find(scope, key).orElse(null);
    if (stored != null && !stored.requestHash().equals(hash)) {
      reject(
          response,
          HttpStatus.UNPROCESSABLE_CONTENT,
          "IDEMPOTENCY_KEY_REUSED",
          "This Idempotency-Key was already used with a different request body.");
    } else if (stored == null || stored.responseStatus() == null) {
      reject(
          response,
          HttpStatus.CONFLICT,
          "IDEMPOTENCY_IN_PROGRESS",
          "A request with this Idempotency-Key is still being processed.");
    } else {
      response.setStatus(stored.responseStatus());
      response.setHeader(REPLAYED_HEADER, "true");
      if (stored.body() != null) {
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(stored.body());
      }
    }
  }

  private void reject(HttpServletResponse response, HttpStatus status, String code, String detail)
      throws IOException {
    Problems.write(jsonMapper, response, status, code, detail);
  }

  private static @Nullable String jsonBody(ContentCachingResponseWrapper response) {
    String type = response.getContentType();
    byte[] content = response.getContentAsByteArray();
    boolean isJson = type != null && type.contains("json");
    return isJson && content.length > 0 ? new String(content, StandardCharsets.UTF_8) : null;
  }

  private static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
