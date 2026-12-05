package com.prashant.field_service_platform.devseed;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Loads demo branches, users, a plan and a few customers with pending services. It writes straight
 * to the tables (dev only, so it needs no module APIs) and runs once: it does nothing if the demo
 * admin already exists.
 */
@Slf4j
@Component
@Order(1)
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.dev-seed.enabled", havingValue = "true")
class DevDataSeeder implements ApplicationRunner {

  static final String DEMO_PASSWORD = "Demo@1234";

  private final JdbcClient jdbc;
  private final PasswordEncoder passwordEncoder;
  private final TransactionTemplate transaction;

  @Override
  public void run(ApplicationArguments args) {
    boolean seeded =
        jdbc.sql("SELECT count(*) FROM identity_user WHERE email = 'admin@example.test'")
                .query(Integer.class)
                .single()
            > 0;
    if (seeded) {
      log.info("Dev seed skipped: demo data already present");
      return;
    }
    transaction.executeWithoutResult(status -> seed());
    log.info("Dev seed loaded: demo accounts use the password documented in the README");
  }

  private void seed() {
    UUID north = branch("BR-NORTH", "North Branch", "Delhi");
    UUID south = branch("BR-SOUTH", "South Branch", "Bengaluru");

    String hash = passwordEncoder.encode(DEMO_PASSWORD);
    UUID admin = user("admin@example.test", "Asha Admin", hash);
    UUID managerNorth = user("manager.north@example.test", "Nikhil North", hash);
    UUID managerSouth = user("manager.south@example.test", "Meera South", hash);
    UUID officeNorth = user("office.north@example.test", "Om Office", hash);
    UUID engineer1 = user("engineer1@example.test", "Esha Engineer", hash);
    UUID engineer2 = user("engineer2@example.test", "Eli Engineer", hash);
    UUID engineer3 = user("engineer3@example.test", "Rhea Engineer", hash);

    grant(admin, north, "ADMIN");
    grant(admin, south, "ADMIN");
    grant(managerNorth, north, "BRANCH_MANAGER");
    grant(managerSouth, south, "BRANCH_MANAGER");
    grant(officeNorth, north, "OFFICE_STAFF");
    grant(engineer1, north, "FIELD_ENGINEER");
    grant(engineer2, south, "FIELD_ENGINEER");
    grant(engineer3, south, "FIELD_ENGINEER");

    UUID plan = UUID.randomUUID();
    UUID planVersion = UUID.randomUUID();
    jdbc.sql("INSERT INTO catalog_plan (id, code, name) VALUES (:id, 'HOME-100', 'Home Fibre 100')")
        .param("id", plan)
        .update();
    jdbc.sql(
            """
            INSERT INTO catalog_plan_version
              (id, plan_id, version_number, status, price_amount, currency, billing_period,
               contract_months, installation_required, payment_required, effective_from, published_at)
            VALUES
              (:id, :plan, 1, 'PUBLISHED', 799.0000, 'INR', 'MONTHLY', 12, true, true,
               current_date, now())
            """)
        .param("id", planVersion)
        .param("plan", plan)
        .update();

    customerWithService(
        north, plan, planVersion, "Rahul Sharma", "9000000001", "Sector 21", "Delhi");
    customerWithService(north, plan, planVersion, "Priya Verma", "9000000002", "Block C", "Delhi");
    customerWithService(
        south, plan, planVersion, "Karthik Rao", "9000000003", "MG Road", "Bengaluru");
    customerWithService(
        south, plan, planVersion, "Divya Nair", "9000000004", "HSR Layout", "Bengaluru");
  }

  private UUID branch(String code, String name, String city) {
    UUID id = UUID.randomUUID();
    jdbc.sql("INSERT INTO branch_branch (id, code, name, city) VALUES (:id, :code, :name, :city)")
        .param("id", id)
        .param("code", code)
        .param("name", name)
        .param("city", city)
        .update();
    return id;
  }

  private UUID user(String email, String fullName, String passwordHash) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            "INSERT INTO identity_user (id, email, password_hash, full_name)"
                + " VALUES (:id, :email, :hash, :name)")
        .param("id", id)
        .param("email", email)
        .param("hash", passwordHash)
        .param("name", fullName)
        .update();
    return id;
  }

  private void grant(UUID userId, UUID branchId, String roleCode) {
    jdbc.sql(
            """
            INSERT INTO identity_user_branch_grant (user_id, branch_id, role_id)
            SELECT :user, :branch, id FROM identity_role WHERE code = :role
            """)
        .param("user", userId)
        .param("branch", branchId)
        .param("role", roleCode)
        .update();
  }

  private void customerWithService(
      UUID branchId,
      UUID plan,
      UUID planVersion,
      String name,
      String phone,
      String line1,
      String city) {
    UUID customer = UUID.randomUUID();
    UUID address = UUID.randomUUID();
    jdbc.sql(
            "INSERT INTO customer_customer (id, branch_id, full_name, phone)"
                + " VALUES (:id, :branch, :name, :phone)")
        .param("id", customer)
        .param("branch", branchId)
        .param("name", name)
        .param("phone", phone)
        .update();
    jdbc.sql(
            """
            INSERT INTO customer_service_address
              (id, customer_id, branch_id, label, line1, city, postal_code)
            VALUES (:id, :customer, :branch, 'Home', :line1, :city, '110001')
            """)
        .param("id", address)
        .param("customer", customer)
        .param("branch", branchId)
        .param("line1", line1)
        .param("city", city)
        .update();
    jdbc.sql(
            """
            INSERT INTO subscription_service
              (customer_id, branch_id, address_id, plan_id, plan_version_id,
               terms_price_amount, terms_currency, terms_billing_period, terms_contract_months,
               terms_installation_required, terms_payment_required)
            VALUES
              (:customer, :branch, :address, :plan, :planVersion,
               799.0000, 'INR', 'MONTHLY', 12, true, true)
            """)
        .param("customer", customer)
        .param("branch", branchId)
        .param("address", address)
        .param("plan", plan)
        .param("planVersion", planVersion)
        .update();
  }
}
