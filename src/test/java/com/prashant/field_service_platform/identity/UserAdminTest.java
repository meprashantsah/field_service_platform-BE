package com.prashant.field_service_platform.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** The administrator decides who works where; everything is scoped to the admin's branches. */
class UserAdminTest extends AbstractPostgresIntegrationTest {

  private static final String ADMIN = "admin@example.test";
  private static final String PASSWORD = "Temp#Pass2026";

  /** The database is shared, so remove the accounts made here (other tests count engineers). */
  @AfterEach
  void removeCreatedAccounts() {
    String mine = "id IN (SELECT id FROM identity_user WHERE email LIKE 'staff.%@example.test')";
    jdbc.sql(
            "DELETE FROM identity_refresh_token WHERE user_id IN (SELECT id FROM identity_user WHERE email LIKE 'staff.%@example.test')")
        .update();
    jdbc.sql(
            "DELETE FROM identity_user_branch_grant WHERE user_id IN (SELECT id FROM identity_user WHERE email LIKE 'staff.%@example.test')")
        .update();
    jdbc.sql("DELETE FROM identity_user WHERE " + mine).update();
  }

  @Test
  void admin_createsAManager_whoCanThenSignInAndSeesTheirBranch() throws Exception {
    String email = uniqueEmail();
    String body =
        create(ADMIN, email, "BR-NORTH", "BRANCH_MANAGER")
            .andExpect(status().isCreated())
            .andExpect(header().exists("Location"))
            .andExpect(jsonPath("$.email").value(email))
            .andExpect(jsonPath("$.status").value("ACTIVE"))
            .andExpect(jsonPath("$.grants.length()").value(1))
            .andExpect(jsonPath("$.grants[0].role").value("BRANCH_MANAGER"))
            .andExpect(jsonPath("$.grants[0].branchCode").value("BR-NORTH"))
            .andExpect(jsonPath("$.passwordHash").doesNotExist())
            .andExpect(jsonPath("$.password").doesNotExist())
            .andReturn()
            .getResponse()
            .getContentAsString();

    // The temporary password works straight away and the new role is in effect.
    String token = JsonPath.read(loginBody(email, PASSWORD), "$.accessToken");
    mvc.perform(get("/api/v1/me").header("Authorization", bearer(token)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.grants[0].role").value("BRANCH_MANAGER"));
    String id = JsonPath.read(body, "$.id");
    assertThat(auditCount("identity.user.created", UUID.fromString(id))).isEqualTo(1);
  }

  @Test
  void admin_canCreateEveryStaffRole() throws Exception {
    for (String role : new String[] {"BRANCH_MANAGER", "OFFICE_STAFF", "FIELD_ENGINEER"}) {
      create(ADMIN, uniqueEmail(), "BR-SOUTH", role)
          .andExpect(status().isCreated())
          .andExpect(jsonPath("$.grants[0].role").value(role));
    }
  }

  @Test
  void create_rejectsBadInput() throws Exception {
    mvc.perform(
            post("/api/v1/users")
                .header("Authorization", bearer(login(ADMIN)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"email":"not-an-email","fullName":"","password":"short",
                     "branchId":"%s","role":"FIELD_ENGINEER"}
                    """
                        .formatted(branch("BR-NORTH"))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    // ADMIN is not something an administrator can hand out.
    mvc.perform(
            post("/api/v1/users")
                .header("Authorization", bearer(login(ADMIN)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"email":"%s","fullName":"X Y","password":"%s","branchId":"%s","role":"ADMIN"}
                    """
                        .formatted(uniqueEmail(), PASSWORD, branch("BR-NORTH"))))
        .andExpect(status().isBadRequest());
  }

  @Test
  void create_rejectsADuplicateEmailIgnoringCase() throws Exception {
    String email = uniqueEmail();
    create(ADMIN, email, "BR-NORTH", "OFFICE_STAFF").andExpect(status().isCreated());

    create(ADMIN, email.toUpperCase(java.util.Locale.ROOT), "BR-NORTH", "OFFICE_STAFF")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_USED"));
  }

  @Test
  void nonAdmins_areForbidden() throws Exception {
    String manager = bearer(login("manager.north@example.test"));

    mvc.perform(get("/api/v1/users").header("Authorization", manager))
        .andExpect(status().isForbidden());
    create("manager.north@example.test", uniqueEmail(), "BR-NORTH", "FIELD_ENGINEER")
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/users")).andExpect(status().isUnauthorized());
  }

  @Test
  void anAdminOfOneBranch_cannotSeeOrTouchOtherBranchesOrPeopleThere() throws Exception {
    String northAdminEmail = createNorthOnlyAdmin();
    String northAdmin = bearer(loginWithTempPassword(northAdminEmail));
    String southPerson = createdId(create(ADMIN, uniqueEmail(), "BR-SOUTH", "OFFICE_STAFF"));

    // Cannot create into another branch: it looks like the branch does not exist.
    create(northAdminEmail, uniqueEmail(), "BR-SOUTH", "FIELD_ENGINEER")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("BRANCH_NOT_FOUND"));
    // Cannot see or act on a person who only works in the other branch.
    mvc.perform(
            post("/api/v1/users/" + southPerson + "/disable").header("Authorization", northAdmin))
        .andExpect(status().isNotFound());
    mvc.perform(get("/api/v1/users").param("size", "100").header("Authorization", northAdmin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[?(@.id=='" + southPerson + "')]").isEmpty());
  }

  @Test
  void list_showsOnlyGrantsInTheAdminsBranches() throws Exception {
    String northAdminEmail = createNorthOnlyAdmin();
    // Only an administrator can hold several branches.
    String person = createdId(create(ADMIN, uniqueEmail(), "BR-SOUTH", "OFFICE_STAFF"));
    promoteToAdmin(person);
    addAdminGrant(person, "BR-NORTH");

    // The North-only admin sees the person, but only their North grant.
    mvc.perform(
            get("/api/v1/users")
                .param("size", "100")
                .header("Authorization", bearer(loginWithTempPassword(northAdminEmail))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[?(@.id=='" + person + "')].grants.length()").value(1))
        .andExpect(
            jsonPath("$.items[?(@.id=='" + person + "')].grants[0].branchCode").value("BR-NORTH"));
  }

  @Test
  void list_isPaged() throws Exception {
    create(ADMIN, uniqueEmail(), "BR-NORTH", "OFFICE_STAFF").andExpect(status().isCreated());

    mvc.perform(
            get("/api/v1/users").param("size", "2").header("Authorization", bearer(login(ADMIN))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.size").value(2));
    mvc.perform(
            get("/api/v1/users").param("size", "101").header("Authorization", bearer(login(ADMIN))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_PAGE_REQUEST"));
  }

  @Test
  void aStaffPerson_hasOneBranchAndOneRole_soASecondIsRefusedAndTheOnlyOneStays() throws Exception {
    String admin = bearer(login(ADMIN));
    String person = createdId(create(ADMIN, uniqueEmail(), "BR-NORTH", "OFFICE_STAFF"));

    // Neither the same role again nor another branch or role.
    addGrant(admin, person, "BR-NORTH", "OFFICE_STAFF")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("STAFF_ROLE_ALREADY_ASSIGNED"));
    addGrant(admin, person, "BR-SOUTH", "BRANCH_MANAGER")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("STAFF_ROLE_ALREADY_ASSIGNED"));
    // The only grant stays.
    mvc.perform(
            delete("/api/v1/users/" + person + "/grants/" + firstGrantId(person))
                .header("Authorization", admin))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("LAST_GRANT_CANNOT_BE_REMOVED"));

    assertThat(auditCount("identity.user.grant-added", UUID.fromString(person))).isZero();
  }

  @Test
  void anAdministrator_mayHoldManyBranches_andOneStaffRoleOnTop() throws Exception {
    String admin = bearer(login(ADMIN));
    String person = createdId(create(ADMIN, uniqueEmail(), "BR-NORTH", "OFFICE_STAFF"));
    promoteToAdmin(person);
    addAdminGrant(person, "BR-SOUTH");

    addGrant(admin, person, "BR-NORTH", "BRANCH_MANAGER")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.grants.length()").value(3));
    addGrant(admin, person, "BR-SOUTH", "FIELD_ENGINEER")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("STAFF_ROLE_ALREADY_ASSIGNED"));
    String staffGrant =
        jdbc.sql(
                """
                SELECT g.id FROM identity_user_branch_grant g
                JOIN identity_role r ON r.id = g.role_id
                WHERE g.user_id = :id AND r.code = 'BRANCH_MANAGER'
                """)
            .param("id", UUID.fromString(person))
            .query(UUID.class)
            .single()
            .toString();
    mvc.perform(
            delete("/api/v1/users/" + person + "/grants/" + staffGrant)
                .header("Authorization", admin))
        .andExpect(status().isNoContent());

    assertThat(auditCount("identity.user.grant-added", UUID.fromString(person))).isEqualTo(1);
    assertThat(auditCount("identity.user.grant-removed", UUID.fromString(person))).isEqualTo(1);
  }

  @Test
  void theDatabaseItselfRefusesASecondStaffGrant_butAllowsManyAdminGrants() throws Exception {
    String person = createdId(create(ADMIN, uniqueEmail(), "BR-NORTH", "FIELD_ENGINEER"));

    assertThatThrownBy(() -> insertGrantByRole(person, "BR-SOUTH", "BRANCH_MANAGER"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("identity_one_staff_grant");
    // Changing the existing grant's role is an update of the same row, so it is fine.
    jdbc.sql(
            """
            UPDATE identity_user_branch_grant
            SET role_id = (SELECT id FROM identity_role WHERE code = 'BRANCH_MANAGER')
            WHERE user_id = :id
            """)
        .param("id", UUID.fromString(person))
        .update();

    promoteToAdmin(person);
    insertGrantByRole(person, "BR-SOUTH", "ADMIN");
    assertThat(
            jdbc.sql("SELECT count(*) FROM identity_user_branch_grant WHERE user_id = :id")
                .param("id", UUID.fromString(person))
                .query(Integer.class)
                .single())
        .isEqualTo(2);
  }

  @Test
  void aGrantOfAnotherPerson_isNotFoundThroughThisPersonsPath() throws Exception {
    String admin = bearer(login(ADMIN));
    String one = createdId(create(ADMIN, uniqueEmail(), "BR-NORTH", "OFFICE_STAFF"));
    String other = createdId(create(ADMIN, uniqueEmail(), "BR-NORTH", "OFFICE_STAFF"));

    mvc.perform(
            delete("/api/v1/users/" + one + "/grants/" + firstGrantId(other))
                .header("Authorization", admin))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("GRANT_NOT_FOUND"));
  }

  @Test
  void aRole_canHaveItsBranchAndItsRoleChangedSeparately() throws Exception {
    String admin = bearer(login(ADMIN));
    String person = createdId(create(ADMIN, uniqueEmail(), "BR-NORTH", "OFFICE_STAFF"));
    String grant = firstGrantId(person);

    // Only the role.
    change(admin, person, grant, "BR-NORTH", "FIELD_ENGINEER")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.grants.length()").value(1))
        .andExpect(jsonPath("$.grants[0].id").value(grant))
        .andExpect(jsonPath("$.grants[0].role").value("FIELD_ENGINEER"))
        .andExpect(jsonPath("$.grants[0].branchCode").value("BR-NORTH"));
    // Only the branch.
    change(admin, person, grant, "BR-SOUTH", "FIELD_ENGINEER")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.grants[0].role").value("FIELD_ENGINEER"))
        .andExpect(jsonPath("$.grants[0].branchCode").value("BR-SOUTH"));
    // The same values again change nothing and are not audited.
    change(admin, person, grant, "BR-SOUTH", "FIELD_ENGINEER").andExpect(status().isOk());

    assertThat(auditCount("identity.user.grant-changed", UUID.fromString(person))).isEqualTo(2);
  }

  @Test
  void changingARole_staysInsideTheAdminsBranchesAndNeverTouchesAdminRoles() throws Exception {
    String northAdminEmail = createNorthOnlyAdmin();
    String northAdmin = bearer(loginWithTempPassword(northAdminEmail));
    String person = createdId(create(ADMIN, uniqueEmail(), "BR-NORTH", "OFFICE_STAFF"));

    // Cannot move someone into a branch the admin does not administer.
    change(northAdmin, person, firstGrantId(person), "BR-SOUTH", "OFFICE_STAFF")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("BRANCH_NOT_FOUND"));
    // A grant of someone else is not found through this person's path.
    String other = createdId(create(ADMIN, uniqueEmail(), "BR-NORTH", "OFFICE_STAFF"));
    change(northAdmin, person, firstGrantId(other), "BR-NORTH", "FIELD_ENGINEER")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("GRANT_NOT_FOUND"));
    // An administrator role is not editable here, and neither is the admin's own access.
    String adminId = userId(northAdminEmail);
    change(bearer(login(ADMIN)), adminId, firstGrantId(adminId), "BR-NORTH", "OFFICE_STAFF")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("ADMIN_ROLE_CANNOT_BE_CHANGED"));
    change(northAdmin, adminId, firstGrantId(adminId), "BR-NORTH", "OFFICE_STAFF")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("CANNOT_CHANGE_OWN_ACCESS"));
    // Without the permission it is forbidden.
    change(
            bearer(login("manager.north@example.test")),
            person,
            firstGrantId(person),
            "BR-NORTH",
            "OFFICE_STAFF")
        .andExpect(status().isForbidden());
  }

  @Test
  void admin_cannotDisableOrReduceThemself() throws Exception {
    String admin = bearer(login(ADMIN));
    String me =
        JsonPath.read(
            mvc.perform(get("/api/v1/me").header("Authorization", admin))
                .andReturn()
                .getResponse()
                .getContentAsString(),
            "$.id");

    mvc.perform(post("/api/v1/users/" + me + "/disable").header("Authorization", admin))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("CANNOT_DISABLE_YOURSELF"));
    mvc.perform(
            delete("/api/v1/users/" + me + "/grants/" + firstGrantId(me))
                .header("Authorization", admin))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("CANNOT_CHANGE_OWN_ACCESS"));
  }

  @Test
  void disabling_blocksLoginAndTokens_andEnablingRestoresThem() throws Exception {
    String admin = bearer(login(ADMIN));
    String email = uniqueEmail();
    String person = createdId(create(ADMIN, email, "BR-NORTH", "FIELD_ENGINEER"));
    String signedIn = loginBody(email, PASSWORD);
    String accessToken = JsonPath.read(signedIn, "$.accessToken");
    String refreshToken = JsonPath.read(signedIn, "$.refreshToken");

    mvc.perform(post("/api/v1/users/" + person + "/disable").header("Authorization", admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DISABLED"));
    // Disabling twice changes nothing and is not audited twice.
    mvc.perform(post("/api/v1/users/" + person + "/disable").header("Authorization", admin))
        .andExpect(status().isOk());
    assertThat(auditCount("identity.user.disabled", UUID.fromString(person))).isEqualTo(1);

    mvc.perform(
            post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(credentials(email, PASSWORD)))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            post("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
        .andExpect(status().isUnauthorized());
    mvc.perform(get("/api/v1/me").header("Authorization", bearer(accessToken)))
        .andExpect(status().isUnauthorized());

    mvc.perform(post("/api/v1/users/" + person + "/enable").header("Authorization", admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"));
    loginBody(email, PASSWORD);
    assertThat(auditCount("identity.user.enabled", UUID.fromString(person))).isEqualTo(1);
  }

  @Test
  void create_withTheSameIdempotencyKey_replaysTheFirstResultWithoutASecondAccount()
      throws Exception {
    String email = uniqueEmail();
    String key = UUID.randomUUID().toString();
    String json = createJson(email, "BR-NORTH", "OFFICE_STAFF");
    String token = bearer(login(ADMIN));

    String first =
        mvc.perform(
                post("/api/v1/users")
                    .header("Authorization", token)
                    .header("Idempotency-Key", key)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String replay =
        mvc.perform(
                post("/api/v1/users")
                    .header("Authorization", token)
                    .header("Idempotency-Key", key)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(JsonPath.<String>read(replay, "$.id"))
        .isEqualTo(JsonPath.<String>read(first, "$.id"));
    assertThat(
            jdbc.sql("SELECT count(*) FROM identity_user WHERE lower(email) = :e")
                .param("e", email.toLowerCase(java.util.Locale.ROOT))
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  // ------------------------------------------------------------------ helpers

  private ResultActions change(
      String token, String userId, String grantId, String branchCode, String role)
      throws Exception {
    return mvc.perform(
        put("/api/v1/users/" + userId + "/grants/" + grantId)
            .header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(grantJson(branchCode, role)));
  }

  private String userId(String email) {
    return jdbc.sql("SELECT id FROM identity_user WHERE email = :e")
        .param("e", email)
        .query(UUID.class)
        .single()
        .toString();
  }

  private String loginWithTempPassword(String email) throws Exception {
    return JsonPath.read(loginBody(email, PASSWORD), "$.accessToken");
  }

  private ResultActions addGrant(String token, String userId, String branchCode, String role)
      throws Exception {
    return mvc.perform(
        post("/api/v1/users/" + userId + "/grants")
            .header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(grantJson(branchCode, role)));
  }

  /** A real admin account that only administers BR-NORTH. */
  private String createNorthOnlyAdmin() throws Exception {
    String email = uniqueEmail();
    promoteToAdmin(createdId(create(ADMIN, email, "BR-NORTH", "OFFICE_STAFF")));
    return email;
  }

  /** Turns the person's only grant into an ADMIN grant (the API never hands out ADMIN). */
  private void promoteToAdmin(String userId) {
    jdbc.sql(
            """
            UPDATE identity_user_branch_grant
            SET role_id = (SELECT id FROM identity_role WHERE code = 'ADMIN')
            WHERE user_id = :id
            """)
        .param("id", UUID.fromString(userId))
        .update();
  }

  private void addAdminGrant(String userId, String branchCode) {
    insertGrantByRole(userId, branchCode, "ADMIN");
  }

  private void insertGrantByRole(String userId, String branchCode, String role) {
    jdbc.sql(
            """
            INSERT INTO identity_user_branch_grant (user_id, branch_id, role_id)
            SELECT :user, :branch, id FROM identity_role WHERE code = :role
            """)
        .param("user", UUID.fromString(userId))
        .param("branch", branch(branchCode))
        .param("role", role)
        .update();
  }

  private ResultActions create(String actor, String email, String branchCode, String role)
      throws Exception {
    // Accounts made by these tests have the temporary password; seeded ones the demo password.
    String token = actor.startsWith("staff.") ? loginWithTempPassword(actor) : login(actor);
    return mvc.perform(
        post("/api/v1/users")
            .header("Authorization", bearer(token))
            .contentType(MediaType.APPLICATION_JSON)
            .content(createJson(email, branchCode, role)));
  }

  private String createJson(String email, String branchCode, String role) {
    return """
    {"email":"%s","fullName":"Test Person","phone":"+919800000000","password":"%s",
     "branchId":"%s","role":"%s"}
    """
        .formatted(email, PASSWORD, branch(branchCode), role);
  }

  private String grantJson(String branchCode, String role) {
    return "{\"branchId\":\"%s\",\"role\":\"%s\"}".formatted(branch(branchCode), role);
  }

  private static String createdId(ResultActions result) throws Exception {
    return JsonPath.read(
        result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),
        "$.id");
  }

  private String firstGrantId(String userId) {
    return jdbc.sql(
            "SELECT id FROM identity_user_branch_grant WHERE user_id = :id ORDER BY created_at, id LIMIT 1")
        .param("id", UUID.fromString(userId))
        .query(UUID.class)
        .single()
        .toString();
  }

  private int auditCount(String action, UUID entityId) {
    return jdbc.sql("SELECT count(*) FROM audit_record WHERE action = :a AND entity_id = :id")
        .param("a", action)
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

  private static String uniqueEmail() {
    return "staff." + UUID.randomUUID() + "@example.test";
  }
}
