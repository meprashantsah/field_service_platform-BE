package com.prashant.field_service_platform.shared.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Import(IdempotencyTest.CounterEndpoint.class)
class IdempotencyTest extends AbstractPostgresIntegrationTest {

  static final AtomicInteger EXECUTIONS = new AtomicInteger();

  @TestConfiguration
  @RestController
  static class CounterEndpoint {
    @PostMapping(value = "/api/v1/test/counter", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    String increment(@RequestBody String body) throws InterruptedException {
      Thread.sleep(300); // keeps the first call in flight while duplicates arrive
      return "{\"execution\":" + EXECUTIONS.incrementAndGet() + "}";
    }
  }

  private String token;

  @BeforeEach
  void setUp() throws Exception {
    EXECUTIONS.set(0);
    token = bearer(login("manager.north@example.test"));
  }

  @Test
  void sameKeyAndBody_replaysTheFirstResponseWithoutRunningAgain() throws Exception {
    String key = newKey();

    call(key, "{\"a\":1}").andExpect(status().isOk()).andExpect(jsonPath("$.execution").value(1));
    call(key, "{\"a\":1}")
        .andExpect(status().isOk())
        .andExpect(header().string("Idempotency-Replayed", "true"))
        .andExpect(jsonPath("$.execution").value(1));

    assertThat(EXECUTIONS.get()).isEqualTo(1);
  }

  @Test
  void sameKeyWithADifferentBody_isRejected() throws Exception {
    String key = newKey();
    call(key, "{\"a\":1}").andExpect(status().isOk());

    call(key, "{\"a\":2}")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    assertThat(EXECUTIONS.get()).isEqualTo(1);
  }

  @Test
  void invalidKey_isRejected() throws Exception {
    call("short", "{}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));
  }

  @Test
  void concurrentDuplicates_runOnceAndTheOthersAreToldToRetry() throws Exception {
    String key = newKey();
    int callers = 5;
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(callers);
    List<Future<Integer>> results = new ArrayList<>();
    for (int i = 0; i < callers; i++) {
      Callable<Integer> task =
          () -> {
            start.await();
            return call(key, "{\"a\":1}").andReturn().getResponse().getStatus();
          };
      results.add(pool.submit(task));
    }
    start.countDown();

    List<Integer> statuses = new ArrayList<>();
    for (Future<Integer> result : results) {
      statuses.add(result.get());
    }
    pool.shutdown();

    assertThat(EXECUTIONS.get()).isEqualTo(1);
    assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
    assertThat(statuses).filteredOn(s -> s == 409).hasSize(callers - 1);
  }

  private org.springframework.test.web.servlet.ResultActions call(String key, String body)
      throws Exception {
    return mvc.perform(
        post("/api/v1/test/counter")
            .header("Authorization", token)
            .header("Idempotency-Key", key)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static String newKey() {
    return UUID.randomUUID().toString();
  }
}
