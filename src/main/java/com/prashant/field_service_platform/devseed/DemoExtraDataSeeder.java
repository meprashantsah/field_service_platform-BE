package com.prashant.field_service_platform.devseed;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Optional extra demo data for trying the screens: more plans, customers in every service state and
 * jobs in every job state. Off by default so the tests keep their small, fixed data. Runs after
 * {@link DevDataSeeder} and once: it does nothing if its first customer already exists.
 */
@Slf4j
@Component
@Order(2)
@RequiredArgsConstructor
@ConditionalOnProperty(
    name = {"app.dev-seed.enabled", "app.dev-seed.extra"},
    havingValue = "true")
class DemoExtraDataSeeder implements ApplicationRunner {

  private final JdbcClient jdbc;
  private final TransactionTemplate transaction;

  private record Plan(UUID id, UUID versionId, String price, int months) {}

  /** A customer's address; the snapshot is what a job copies from it. */
  private record Place(UUID customer, UUID branch, UUID address, String snapshot) {}

  @Override
  public void run(ApplicationArguments args) {
    boolean seeded =
        jdbc.sql("SELECT count(*) FROM customer_customer WHERE phone = '9100000001'")
                .query(Integer.class)
                .single()
            > 0;
    if (seeded) {
      log.info("Extra demo data skipped: already present");
      return;
    }
    transaction.executeWithoutResult(status -> seed());
    log.info("Extra demo data loaded");
  }

  private void seed() {
    UUID north = idOf("branch_branch", "code", "BR-NORTH");
    UUID south = idOf("branch_branch", "code", "BR-SOUTH");
    UUID managerNorth = idOf("identity_user", "email", "manager.north@example.test");
    UUID managerSouth = idOf("identity_user", "email", "manager.south@example.test");
    UUID esha = idOf("identity_user", "email", "engineer1@example.test");
    UUID eli = idOf("identity_user", "email", "engineer2@example.test");

    Plan home100 = existingPlan("HOME-100", "799.0000", 12);
    Plan home300 = publishedPlan("HOME-300", "Home Fibre 300", "1199.0000", 12);
    Plan basic50 = publishedPlan("BASIC-50", "Basic Broadband 50", "499.0000", 0);
    Plan business500 = publishedPlan("BIZ-500", "Business Fibre 500", "2499.0000", 24);
    draftPlan("HOME-1000", "Home Fibre 1000", "1999.0000");

    // North: waiting for an installation.
    Place anjali = place(north, "Anjali Mehta", "9100000001", "Home", "14 Park Lane", "Delhi");
    service(anjali, home300, "PENDING");
    Place sandeep = place(north, "Sandeep Gupta", "9100000002", "Home", "7 Green Park", "Delhi");
    service(sandeep, basic50, "PENDING");
    Place shop = anotherAddress(sandeep, "Shop", "22 Market Road", "Delhi");
    service(shop, business500, "PENDING");

    // North: jobs in each state.
    Place neha = place(north, "Neha Kapoor", "9100000003", "Home", "3 Rose Avenue", "Delhi");
    job(neha, service(neha, home100, "PENDING"), "SCHEDULED", null, managerNorth, 26, 2, null);
    Place vikram = place(north, "Vikram Singh", "9100000004", "Home", "58 Hill View", "Delhi");
    UUID today =
        job(
            vikram,
            service(vikram, home300, "PENDING"),
            "ASSIGNED",
            esha,
            managerNorth,
            1,
            2,
            null);
    assignment(today, vikram, esha, managerNorth);
    Place pooja = place(north, "Pooja Malhotra", "9100000005", "Home", "9 Lake Road", "Delhi");
    UUID tomorrow =
        job(pooja, service(pooja, home100, "PENDING"), "ASSIGNED", esha, managerNorth, 30, 2, null);
    assignment(tomorrow, pooja, esha, managerNorth);
    Place arjun = place(north, "Arjun Bansal", "9100000006", "Home", "41 Temple Street", "Delhi");
    job(
        arjun,
        service(arjun, basic50, "PENDING"),
        "CANCELLED",
        null,
        managerNorth,
        48,
        2,
        "Customer asked to postpone");

    // North: services that are not waiting for anything.
    Place kavita = place(north, "Kavita Joshi", "9100000007", "Home", "16 Sunrise Colony", "Delhi");
    service(kavita, home100, "ACTIVE");
    service(kavita, basic50, "SUSPENDED");
    // Cancelled once, then sold again to the same person at the same address.
    Place rohit = place(north, "Rohit Saxena", "9100000008", "Home", "27 Model Town", "Delhi");
    service(rohit, home100, "CANCELLED");
    service(rohit, home100, "PENDING");

    // South.
    Place lakshmi =
        place(south, "Lakshmi Iyer", "9100000009", "Home", "5 Indiranagar", "Bengaluru");
    UUID southToday =
        job(
            lakshmi,
            service(lakshmi, home300, "PENDING"),
            "ASSIGNED",
            eli,
            managerSouth,
            2,
            2,
            null);
    assignment(southToday, lakshmi, eli, managerSouth);
    Place suresh =
        place(south, "Suresh Reddy", "9100000010", "Office", "88 Whitefield", "Bengaluru");
    job(
        suresh,
        service(suresh, business500, "PENDING"),
        "SCHEDULED",
        null,
        managerSouth,
        27,
        3,
        null);
    Place anita = place(south, "Anita Pillai", "9100000011", "Home", "12 Jayanagar", "Bengaluru");
    service(anita, home100, "PENDING");
    Place manoj = place(south, "Manoj Kumar", "9100000012", "Home", "63 Koramangala", "Bengaluru");
    service(manoj, basic50, "PENDING");
  }

  private UUID idOf(String table, String column, String value) {
    return jdbc.sql("SELECT id FROM " + table + " WHERE " + column + " = :value")
        .param("value", value)
        .query(UUID.class)
        .single();
  }

  private Plan existingPlan(String code, String price, int months) {
    return new Plan(
        idOf("catalog_plan", "code", code),
        jdbc.sql(
                "SELECT v.id FROM catalog_plan_version v JOIN catalog_plan p ON p.id = v.plan_id"
                    + " WHERE p.code = :code AND v.status = 'PUBLISHED'")
            .param("code", code)
            .query(UUID.class)
            .single(),
        price,
        months);
  }

  private Plan publishedPlan(String code, String name, String price, int months) {
    UUID plan = insertPlan(code, name);
    UUID version =
        jdbc.sql(
                """
                INSERT INTO catalog_plan_version
                  (plan_id, version_number, status, price_amount, currency, billing_period,
                   contract_months, installation_required, payment_required, effective_from, published_at)
                VALUES (:plan, 1, 'PUBLISHED', CAST(:price AS numeric), 'INR', 'MONTHLY', :months,
                        true, true, current_date, now())
                RETURNING id
                """)
            .param("plan", plan)
            .param("price", price)
            .param("months", months)
            .query(UUID.class)
            .single();
    return new Plan(plan, version, price, months);
  }

  /** A plan whose first version is not published yet, so the office cannot sell it. */
  private void draftPlan(String code, String name, String price) {
    UUID plan = insertPlan(code, name);
    jdbc.sql(
            """
            INSERT INTO catalog_plan_version
              (plan_id, version_number, status, price_amount, currency, billing_period,
               contract_months, installation_required, payment_required)
            VALUES (:plan, 1, 'DRAFT', CAST(:price AS numeric), 'INR', 'MONTHLY', 12, true, true)
            """)
        .param("plan", plan)
        .param("price", price)
        .update();
  }

  private UUID insertPlan(String code, String name) {
    return jdbc.sql("INSERT INTO catalog_plan (code, name) VALUES (:code, :name) RETURNING id")
        .param("code", code)
        .param("name", name)
        .query(UUID.class)
        .single();
  }

  private Place place(
      UUID branch, String name, String phone, String label, String line1, String city) {
    UUID customer =
        jdbc.sql(
                "INSERT INTO customer_customer (branch_id, full_name, phone)"
                    + " VALUES (:branch, :name, :phone) RETURNING id")
            .param("branch", branch)
            .param("name", name)
            .param("phone", phone)
            .query(UUID.class)
            .single();
    return address(customer, branch, label, line1, city);
  }

  private Place anotherAddress(Place first, String label, String line1, String city) {
    return address(first.customer(), first.branch(), label, line1, city);
  }

  private Place address(UUID customer, UUID branch, String label, String line1, String city) {
    UUID address =
        jdbc.sql(
                """
                INSERT INTO customer_service_address
                  (customer_id, branch_id, label, line1, city, postal_code)
                VALUES (:customer, :branch, :label, :line1, :city, '110001')
                RETURNING id
                """)
            .param("customer", customer)
            .param("branch", branch)
            .param("label", label)
            .param("line1", line1)
            .param("city", city)
            .query(UUID.class)
            .single();
    String snapshot =
        "{\"label\":\"%s\",\"line1\":\"%s\",\"city\":\"%s\",\"postalCode\":\"110001\",\"country\":\"IN\"}"
            .formatted(label, line1, city);
    return new Place(customer, branch, address, snapshot);
  }

  private UUID service(Place place, Plan plan, String status) {
    return jdbc.sql(
            """
            INSERT INTO subscription_service
              (customer_id, branch_id, address_id, plan_id, plan_version_id, status,
               terms_price_amount, terms_currency, terms_billing_period, terms_contract_months,
               terms_installation_required, terms_payment_required,
               activated_at, cancelled_at, cancel_reason)
            VALUES
              (:customer, :branch, :address, :plan, :version, CAST(:status AS varchar),
               CAST(:price AS numeric), 'INR', 'MONTHLY', :months, true, true,
               CASE WHEN CAST(:status AS varchar) IN ('ACTIVE', 'SUSPENDED') THEN now() END,
               CASE WHEN CAST(:status AS varchar) = 'CANCELLED' THEN now() END,
               CASE WHEN CAST(:status AS varchar) = 'CANCELLED' THEN 'Customer moved away' END)
            RETURNING id
            """)
        .param("customer", place.customer())
        .param("branch", place.branch())
        .param("address", place.address())
        .param("plan", plan.id())
        .param("version", plan.versionId())
        .param("status", status)
        .param("price", plan.price())
        .param("months", plan.months())
        .query(UUID.class)
        .single();
  }

  /** A job whose visit starts {@code startsInHours} from now and lasts {@code lengthHours}. */
  private UUID job(
      Place place,
      UUID service,
      String status,
      UUID engineer,
      UUID createdBy,
      int startsInHours,
      int lengthHours,
      String cancelReason) {
    return jdbc.sql(
            """
            INSERT INTO installation_job
              (service_id, customer_id, branch_id, address_snapshot, status, assigned_engineer_id,
               scheduled_start, scheduled_end, cancel_reason, created_by)
            VALUES
              (:service, :customer, :branch, CAST(:snapshot AS jsonb), CAST(:status AS varchar),
               CAST(:engineer AS uuid),
               now() + make_interval(hours => :starts),
               now() + make_interval(hours => :starts + :length),
               CAST(:reason AS varchar), :by)
            RETURNING id
            """)
        .param("service", service)
        .param("customer", place.customer())
        .param("branch", place.branch())
        .param("snapshot", place.snapshot())
        .param("status", status)
        .param("engineer", engineer)
        .param("starts", startsInHours)
        .param("length", lengthHours)
        .param("reason", cancelReason)
        .param("by", createdBy)
        .query(UUID.class)
        .single();
  }

  /** The history row the field app reads to learn a job is now theirs. */
  private void assignment(UUID job, Place place, UUID engineer, UUID assignedBy) {
    jdbc.sql(
            "INSERT INTO installation_job_assignment (job_id, branch_id, engineer_id, assigned_by)"
                + " VALUES (:job, :branch, :engineer, :by)")
        .param("job", job)
        .param("branch", place.branch())
        .param("engineer", engineer)
        .param("by", assignedBy)
        .update();
  }
}
