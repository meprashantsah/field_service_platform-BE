package com.prashant.field_service_platform.shared.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.prashant.field_service_platform.shared.error.BusinessRuleViolation;
import com.prashant.field_service_platform.shared.error.ConflictException;
import com.prashant.field_service_platform.shared.error.ForbiddenException;
import com.prashant.field_service_platform.shared.error.NotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Every error leaves the API as RFC 7807 problem+json with a stable code and a trace id. */
@WebMvcTest(ProblemDetailsTest.ThrowingController.class)
@Import({
  GlobalExceptionHandler.class,
  TraceIdFilter.class,
  ProblemDetailsTest.ThrowingController.class,
  ProblemDetailsTest.OpenSecurity.class
})
class ProblemDetailsTest {

  /** Security is tested elsewhere; here every request is allowed through. */
  @TestConfiguration
  static class OpenSecurity {
    @Bean
    SecurityFilterChain open(HttpSecurity http) {
      return http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
          .csrf(csrf -> csrf.disable())
          .build();
    }
  }

  @Autowired private MockMvc mockMvc;

  @Test
  void notFound_is404WithBusinessCode() throws Exception {
    mockMvc
        .perform(get("/test/not-found"))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"))
        .andExpect(jsonPath("$.title").value("Not Found"))
        .andExpect(jsonPath("$.detail").value("Job not found"))
        .andExpect(jsonPath("$.traceId").isNotEmpty());
  }

  @Test
  void conflict_is409() throws Exception {
    mockMvc
        .perform(get("/test/conflict"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE_KEY"));
  }

  @Test
  void businessRuleViolation_is422() throws Exception {
    mockMvc
        .perform(get("/test/rule"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
  }

  @Test
  void forbidden_is403() throws Exception {
    mockMvc
        .perform(get("/test/forbidden"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACTION_NOT_ALLOWED"));
  }

  @Test
  void optimisticLockFailure_is409VersionConflict() throws Exception {
    mockMvc
        .perform(get("/test/stale"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
  }

  @Test
  void invalidBody_is400WithFieldErrors() throws Exception {
    mockMvc
        .perform(
            post("/test/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value("name"))
        .andExpect(jsonPath("$.errors[0].message").isNotEmpty())
        .andExpect(jsonPath("$.traceId").isNotEmpty());
  }

  @Test
  void malformedJson_is400() throws Exception {
    mockMvc
        .perform(
            post("/test/validate").contentType(MediaType.APPLICATION_JSON).content("{not json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
  }

  @Test
  void unexpectedFailure_is500AndLeaksNothing() throws Exception {
    mockMvc
        .perform(get("/test/boom"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        .andExpect(content().string(not(containsString("secret-table"))))
        .andExpect(content().string(not(containsString("RuntimeException"))));
  }

  @Test
  void wrongMethod_isProblemJsonWithCode() throws Exception {
    mockMvc
        .perform(post("/test/not-found"))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
  }

  @Test
  void safeIncomingRequestIdIsReusedAsTraceId() throws Exception {
    MvcResult result =
        mockMvc
            .perform(get("/test/not-found").header("X-Request-Id", "client-req-12345"))
            .andExpect(header().string("X-Request-Id", "client-req-12345"))
            .andExpect(jsonPath("$.traceId").value("client-req-12345"))
            .andReturn();

    assertThat(result.getResponse().getHeader("X-Request-Id")).isEqualTo("client-req-12345");
  }

  @Test
  void unsafeIncomingRequestIdIsReplaced() throws Exception {
    mockMvc
        .perform(get("/test/not-found").header("X-Request-Id", "bad id\twith spaces"))
        .andExpect(jsonPath("$.traceId").value(not("bad id\twith spaces")))
        .andExpect(jsonPath("$.traceId").isNotEmpty());
  }

  @RestController
  static class ThrowingController {

    record Body(@NotBlank String name) {}

    @GetMapping("/test/not-found")
    void notFound() {
      throw new NotFoundException("JOB_NOT_FOUND", "Job not found");
    }

    @GetMapping("/test/conflict")
    void conflict() {
      throw new ConflictException("DUPLICATE_KEY", "Already exists");
    }

    @GetMapping("/test/rule")
    void rule() {
      throw new BusinessRuleViolation("ILLEGAL_TRANSITION", "Cannot do that now");
    }

    @GetMapping("/test/forbidden")
    void forbidden() {
      throw new ForbiddenException("ACTION_NOT_ALLOWED", "Not allowed");
    }

    @GetMapping("/test/stale")
    void stale() {
      throw new ObjectOptimisticLockingFailureException("Job", "id");
    }

    @GetMapping("/test/boom")
    void boom() {
      throw new RuntimeException("insert into secret-table failed");
    }

    @PostMapping("/test/validate")
    void validate(@Valid @RequestBody Body body) {}
  }
}
