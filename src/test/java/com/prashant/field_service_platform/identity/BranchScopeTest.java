package com.prashant.field_service_platform.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.prashant.field_service_platform.customer.facade.CustomerFacade;
import com.prashant.field_service_platform.shared.error.NotFoundException;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import com.prashant.field_service_platform.shared.security.CurrentUser.BranchAccess;
import com.prashant.field_service_platform.subscription.facade.SubscriptionFacade;
import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** A record in another branch behaves as if it did not exist. */
class BranchScopeTest extends AbstractPostgresIntegrationTest {

  private static final Set<String> READ = Set.of("customer:read", "service:read");

  @Autowired private CustomerFacade customers;
  @Autowired private SubscriptionFacade subscriptions;

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void managerSeesOwnBranchRecords() {
    actAs(Map.of(branch("BR-NORTH"), new BranchAccess(Set.of("BRANCH_MANAGER"), READ)));

    assertThat(customers.getCustomer(customerIn("BR-NORTH")).branchId())
        .isEqualTo(branch("BR-NORTH"));
    assertThat(customers.getAddress(addressIn("BR-NORTH")).branchId())
        .isEqualTo(branch("BR-NORTH"));
    assertThat(subscriptions.getService(serviceIn("BR-NORTH")).branchId())
        .isEqualTo(branch("BR-NORTH"));
  }

  @Test
  void managerCannotReadOtherBranchRecordsByTheirId() {
    actAs(Map.of(branch("BR-NORTH"), new BranchAccess(Set.of("BRANCH_MANAGER"), READ)));
    UUID customer = customerIn("BR-SOUTH");
    UUID address = addressIn("BR-SOUTH");
    UUID service = serviceIn("BR-SOUTH");

    assertThatThrownBy(() -> customers.getCustomer(customer)).isInstanceOf(NotFoundException.class);
    assertThatThrownBy(() -> customers.getAddress(address)).isInstanceOf(NotFoundException.class);
    assertThatThrownBy(() -> subscriptions.getService(service))
        .isInstanceOf(NotFoundException.class);
  }

  @Test
  void roleWithoutTheReadPermissionInThatBranchSeesNothing() {
    // Admin-style grant: permissions exist in the branch, but not customer:read.
    actAs(
        Map.of(
            branch("BR-NORTH"),
            new BranchAccess(Set.of("ADMIN"), Set.of("user:manage", "audit:read"))));
    UUID customer = customerIn("BR-NORTH");

    assertThatThrownBy(() -> customers.getCustomer(customer)).isInstanceOf(NotFoundException.class);
  }

  @Test
  void aUserWithNoGrantsSeesNothing() {
    actAs(Map.of());
    UUID customer = customerIn("BR-NORTH");

    assertThatThrownBy(() -> customers.getCustomer(customer)).isInstanceOf(NotFoundException.class);
  }

  @Test
  void seededRolesMatchTheDocumentedMatrix() {
    List<String> engineerPermissions =
        jdbc.sql(
                """
                SELECT rp.permission_code FROM identity_role_permission rp
                JOIN identity_role r ON r.id = rp.role_id WHERE r.code = 'FIELD_ENGINEER'
                """)
            .query(String.class)
            .list();

    assertThat(engineerPermissions)
        .containsExactlyInAnyOrder("installation:read-assigned", "installation:complete");
  }

  private void actAs(Map<UUID, BranchAccess> branches) {
    CurrentUser user = new CurrentUser(UUID.randomUUID(), "Test User", branches);
    SecurityContextHolder.getContext()
        .setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
  }

  private UUID branch(String code) {
    return jdbc.sql("SELECT id FROM branch_branch WHERE code = :code")
        .param("code", code)
        .query(UUID.class)
        .single();
  }

  private UUID customerIn(String branchCode) {
    return jdbc.sql(
            """
            SELECT c.id FROM customer_customer c JOIN branch_branch b ON b.id = c.branch_id
            WHERE b.code = :code LIMIT 1
            """)
        .param("code", branchCode)
        .query(UUID.class)
        .single();
  }

  private UUID addressIn(String branchCode) {
    return jdbc.sql(
            """
            SELECT a.id FROM customer_service_address a JOIN branch_branch b ON b.id = a.branch_id
            WHERE b.code = :code LIMIT 1
            """)
        .param("code", branchCode)
        .query(UUID.class)
        .single();
  }

  private UUID serviceIn(String branchCode) {
    return jdbc.sql(
            """
            SELECT s.id FROM subscription_service s JOIN branch_branch b ON b.id = s.branch_id
            WHERE b.code = :code LIMIT 1
            """)
        .param("code", branchCode)
        .query(UUID.class)
        .single();
  }
}
