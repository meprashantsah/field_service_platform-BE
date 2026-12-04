package com.prashant.field_service_platform.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class AuthFlowTest extends AbstractPostgresIntegrationTest {

  private static final String EMAIL = "office.north@example.test";

  @BeforeEach
  @AfterEach
  void reset() {
    unlockAllUsers();
  }

  @Test
  void login_returnsTokensAndMeShowsOnlyOwnBranchGrants() throws Exception {
    String token = login("manager.north@example.test");

    mvc.perform(get("/api/v1/me").header("Authorization", bearer(token)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.grants.length()").value(1))
        .andExpect(jsonPath("$.grants[0].branchCode").value("BR-NORTH"))
        .andExpect(jsonPath("$.grants[0].role").value("BRANCH_MANAGER"))
        .andExpect(jsonPath("$.permissions").isArray())
        .andExpect(jsonPath("$.permissions[?(@ == 'customer:read')]").isNotEmpty());
  }

  @Test
  void wrongPasswordAndUnknownEmail_giveTheSameAnswer() throws Exception {
    String wrongPassword = failedLogin(EMAIL, "wrong-password");
    String unknownEmail = failedLogin("nobody@example.test", "wrong-password");

    assertThat(JsonPath.<String>read(wrongPassword, "$.code")).isEqualTo("INVALID_CREDENTIALS");
    assertThat(JsonPath.<String>read(unknownEmail, "$.code")).isEqualTo("INVALID_CREDENTIALS");
    assertThat(JsonPath.<String>read(wrongPassword, "$.detail"))
        .isEqualTo(JsonPath.<String>read(unknownEmail, "$.detail"));
  }

  @Test
  void fiveFailedLogins_lockTheAccountEvenForTheRightPassword() throws Exception {
    for (int i = 0; i < 5; i++) {
      failedLogin(EMAIL, "wrong-password");
    }

    mvc.perform(
            post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(credentials(EMAIL, DEMO_PASSWORD)))
        .andExpect(status().isLocked())
        .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
  }

  @Test
  void refresh_rotatesTheTokenAndReuseRevokesTheWholeFamily() throws Exception {
    String first = JsonPath.read(loginBody(EMAIL, DEMO_PASSWORD), "$.refreshToken");

    String second = JsonPath.read(refresh(first, 200), "$.refreshToken");
    assertThat(second).isNotEqualTo(first);

    // The old token is single use: presenting it again is treated as theft...
    refresh(first, 401);
    // ...so the newer token of the same login is dead too.
    refresh(second, 401);
  }

  @Test
  void logout_revokesRefreshTokens() throws Exception {
    String body = loginBody(EMAIL, DEMO_PASSWORD);
    String access = JsonPath.read(body, "$.accessToken");
    String refresh = JsonPath.read(body, "$.refreshToken");

    mvc.perform(post("/api/v1/auth/logout").header("Authorization", bearer(access)))
        .andExpect(status().isNoContent());

    refresh(refresh, 401);
  }

  @Test
  void missingOrTamperedToken_isRejectedAsProblemJson() throws Exception {
    mvc.perform(get("/api/v1/me"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

    String token = login(EMAIL);
    mvc.perform(get("/api/v1/me").header("Authorization", bearer(token + "x")))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
  }

  @Test
  void disabledUser_cannotUseAnAlreadyIssuedToken() throws Exception {
    String token = login("engineer2@example.test");
    jdbc.sql("UPDATE identity_user SET status = 'DISABLED' WHERE email = 'engineer2@example.test'")
        .update();

    mvc.perform(get("/api/v1/me").header("Authorization", bearer(token)))
        .andExpect(status().isUnauthorized());
  }

  private String failedLogin(String email, String password) throws Exception {
    return mvc.perform(
            post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(credentials(email, password)))
        .andExpect(status().isUnauthorized())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private String refresh(String refreshToken, int expectedStatus) throws Exception {
    return mvc.perform(
            post("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
        .andExpect(status().is(expectedStatus))
        .andReturn()
        .getResponse()
        .getContentAsString();
  }
}
