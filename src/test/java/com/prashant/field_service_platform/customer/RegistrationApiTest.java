package com.prashant.field_service_platform.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The office registers customers and sells them a plan; everything stays inside the branch. */
class RegistrationApiTest extends AbstractPostgresIntegrationTest {

  private static final String CUSTOMERS = "/api/v1/customers";
  private static final String NORTH_MANAGER = "manager.north@example.test";
  private static final String SOUTH_MANAGER = "manager.south@example.test";

  /** The database is shared: remove what these tests made (other tests count pending services). */
  @AfterEach
  void removeRegistrations() {
    String mine = "(SELECT id FROM customer_customer WHERE full_name LIKE 'Reg Test %')";
    jdbc.sql("DELETE FROM subscription_service WHERE customer_id IN " + mine).update();
    jdbc.sql("DELETE FROM customer_service_address WHERE customer_id IN " + mine).update();
    jdbc.sql("DELETE FROM customer_customer WHERE full_name LIKE 'Reg Test %'").update();
    jdbc.sql("DELETE FROM catalog_plan_version WHERE status = 'DRAFT'").update();
  }

  @Test
  void manager_registersACustomer_thenSellsAPlan_andTheServiceWaitsForInstallation()
      throws Exception {
    String token = bearer(login(NORTH_MANAGER));
    String body =
        register(token, "North", "Reg Test Asha", phone())
            .andExpect(status().isCreated())
            .andExpect(header().exists("Location"))
            .andExpect(jsonPath("$.customerNumber").value(org.hamcrest.Matchers.startsWith("CUS-")))
            .andExpect(jsonPath("$.status").value("ACTIVE"))
            .andExpect(jsonPath("$.addresses.length()").value(1))
            .andExpect(jsonPath("$.addresses[0].label").value("Home"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String customerId = JsonPath.read(body, "$.id");
    String addressId = JsonPath.read(body, "$.addresses[0].id");
    assertThat(auditCount("customer.registered", customerId)).isEqualTo(1);

    mvc.perform(get("/api/v1/plans").header("Authorization", token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].code").value("HOME-100"))
        .andExpect(jsonPath("$[0].price.amount").value("799.0000"));

    String service =
        sell(token, customerId, addressId, planId(), 1)
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.serviceNumber").value(org.hamcrest.Matchers.startsWith("SVC-")))
            .andExpect(jsonPath("$.terms.planName").value("Home Fibre 100"))
            .andExpect(jsonPath("$.terms.price.amount").value("799.0000"))
            .andExpect(jsonPath("$.terms.contractMonths").value(12))
            .andExpect(jsonPath("$.terms.installationRequired").value(true))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String serviceId = JsonPath.read(service, "$.id");
    assertThat(auditCount("subscription.service.created", serviceId)).isEqualTo(1);

    // It is now one of the services the office can create an installation job for.
    mvc.perform(
            get("/api/v1/installation-jobs/pending-services")
                .param("size", "100")
                .header("Authorization", token))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.items[?(@.serviceId=='" + serviceId + "')].customerName")
                .value("Reg Test Asha"));
  }

  @Test
  void register_rejectsBadInput() throws Exception {
    String token = bearer(login(NORTH_MANAGER));

    mvc.perform(
            post(CUSTOMERS)
                .header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"branchId":"%s","fullName":"","phone":"12ab",
                     "address":{"label":"Home","line1":"1 Road","city":"Delhi","postalCode":"110001"}}
                    """
                        .formatted(branch("BR-NORTH"))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    mvc.perform(
            post(CUSTOMERS)
                .header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"branchId\":\"%s\",\"fullName\":\"Reg Test No Address\",\"phone\":\"%s\"}"
                        .formatted(branch("BR-NORTH"), phone())))
        .andExpect(status().isBadRequest());
    mvc.perform(get(CUSTOMERS).param("size", "101").header("Authorization", token))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_PAGE_REQUEST"));
  }

  @Test
  void register_samePhoneInTheSameBranch_isAConflict_butAnotherBranchMayUseIt() throws Exception {
    String phone = phone();
    register(bearer(login(NORTH_MANAGER)), "North", "Reg Test One", phone)
        .andExpect(status().isCreated());

    register(bearer(login(NORTH_MANAGER)), "North", "Reg Test Two", phone)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CUSTOMER_PHONE_EXISTS"));
    register(bearer(login(SOUTH_MANAGER)), "South", "Reg Test Three", phone)
        .andExpect(status().isCreated());
  }

  @Test
  void register_withTheSameIdempotencyKey_replaysTheFirstResultWithoutASecondCustomer()
      throws Exception {
    String token = bearer(login(NORTH_MANAGER));
    String key = UUID.randomUUID().toString();
    String phone = phone();

    String first =
        register(token, "North", "Reg Test Retry", phone, key)
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String second =
        register(token, "North", "Reg Test Retry", phone, key)
            .andExpect(status().isCreated())
            .andExpect(header().string("Idempotency-Replayed", "true"))
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(JsonPath.<String>read(second, "$.id"))
        .isEqualTo(JsonPath.<String>read(first, "$.id"));
    assertThat(
            jdbc.sql("SELECT count(*) FROM customer_customer WHERE full_name = 'Reg Test Retry'")
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  @Test
  void register_isLimitedToTheCallersBranchesAndToStaffWhoMayRegister() throws Exception {
    // A North manager cannot register into South: it looks like the branch does not exist.
    register(bearer(login(NORTH_MANAGER)), "South", "Reg Test Wrong Branch", phone())
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("BRANCH_NOT_FOUND"));
    // Engineers and the administrator hold no customer permissions.
    register(bearer(login("engineer1@example.test")), "North", "Reg Test Eng", phone())
        .andExpect(status().isForbidden());
    register(bearer(login("admin@example.test")), "North", "Reg Test Admin", phone())
        .andExpect(status().isForbidden());
    mvc.perform(post(CUSTOMERS).contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnauthorized());
    assertThat(
            jdbc.sql("SELECT count(*) FROM customer_customer WHERE full_name LIKE 'Reg Test %'")
                .query(Integer.class)
                .single())
        .isZero();
  }

  @Test
  void aCustomerOfAnotherBranch_isNotFoundForEveryRequest() throws Exception {
    String northToken = bearer(login(NORTH_MANAGER));
    String southToken = bearer(login(SOUTH_MANAGER));
    String body =
        register(northToken, "North", "Reg Test Hidden", phone())
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String customerId = JsonPath.read(body, "$.id");
    String addressId = JsonPath.read(body, "$.addresses[0].id");

    mvc.perform(get(CUSTOMERS + "/" + customerId).header("Authorization", southToken))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
    mvc.perform(get(CUSTOMERS + "/" + customerId + "/services").header("Authorization", southToken))
        .andExpect(status().isNotFound());
    addAddress(southToken, customerId).andExpect(status().isNotFound());
    sell(southToken, customerId, addressId, planId(), 1).andExpect(status().isNotFound());
    mvc.perform(get(CUSTOMERS).param("size", "100").header("Authorization", southToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[?(@.id=='" + customerId + "')]").isEmpty());
  }

  @Test
  void aCustomerCanHaveSeveralAddressesAndServices_eachOnItsOwn() throws Exception {
    String token = bearer(login(NORTH_MANAGER));
    String body =
        register(token, "North", "Reg Test Many", phone())
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String customerId = JsonPath.read(body, "$.id");
    String home = JsonPath.read(body, "$.addresses[0].id");
    String shop =
        JsonPath.read(
            addAddress(token, customerId)
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            "$.id");

    String first = serviceId(sell(token, customerId, home, planId(), 1));
    String second = serviceId(sell(token, customerId, shop, planId(), 1));

    assertThat(first).isNotEqualTo(second);
    mvc.perform(get(CUSTOMERS + "/" + customerId).header("Authorization", token))
        .andExpect(jsonPath("$.addresses.length()").value(2));
    mvc.perform(get(CUSTOMERS + "/" + customerId + "/services").header("Authorization", token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalItems").value(2));
    // The first service still sits at the first address.
    assertThat(
            jdbc.sql("SELECT address_id FROM subscription_service WHERE id = :id")
                .param("id", UUID.fromString(first))
                .query(UUID.class)
                .single()
                .toString())
        .isEqualTo(home);
  }

  @Test
  void samePlanAtTheSameAddress_isRefusedWhilePendingOrActive_butAllowedAfterSuspendOrCancel()
      throws Exception {
    String token = bearer(login(NORTH_MANAGER));
    String customerId = customerWithAddress(token, "Reg Test Twice");
    String address = firstAddress(token, customerId);

    String first = serviceId(sell(token, customerId, address, planId(), 1));
    sell(token, customerId, address, planId(), 1)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SERVICE_ALREADY_EXISTS"));

    // Suspended: the customer may buy it again.
    jdbc.sql(
            "UPDATE subscription_service SET status = 'SUSPENDED', activated_at = now() WHERE id = :id")
        .param("id", UUID.fromString(first))
        .update();
    String second = serviceId(sell(token, customerId, address, planId(), 1));
    sell(token, customerId, address, planId(), 1).andExpect(status().isConflict());

    // Cancelled: also free again.
    jdbc.sql(
            "UPDATE subscription_service SET status = 'CANCELLED', cancelled_at = now() WHERE id = :id")
        .param("id", UUID.fromString(second))
        .update();
    serviceId(sell(token, customerId, address, planId(), 1));
    assertThat(
            jdbc.sql("SELECT count(*) FROM subscription_service WHERE customer_id = :id")
                .param("id", UUID.fromString(customerId))
                .query(Integer.class)
                .single())
        .isEqualTo(3);
  }

  @Test
  void twoSimultaneousSalesOfTheSamePlanHere_createOnlyOneService() throws Exception {
    String token = bearer(login(NORTH_MANAGER));
    String customerId = customerWithAddress(token, "Reg Test Race");
    String address = firstAddress(token, customerId);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Callable<Integer> sale =
          () -> sell(token, customerId, address, planId(), 1).andReturn().getResponse().getStatus();
      List<Future<Integer>> results = pool.invokeAll(List.of(sale, sale));
      assertThat(List.of(results.get(0).get(), results.get(1).get()))
          .containsExactlyInAnyOrder(201, 409);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void aService_needsAnAddressOfThatCustomerAndAPlanThatCanBeSold() throws Exception {
    String token = bearer(login(NORTH_MANAGER));
    String one = customerWithAddress(token, "Reg Test One A");
    String other = customerWithAddress(token, "Reg Test Other A");
    String otherAddress =
        JsonPath.read(
            mvc.perform(get(CUSTOMERS + "/" + other).header("Authorization", token))
                .andReturn()
                .getResponse()
                .getContentAsString(),
            "$.addresses[0].id");

    // Someone else's address.
    sell(token, one, otherAddress, planId(), 1)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("ADDRESS_NOT_FOUND"));
    // A plan that does not exist, and a version that is not published.
    String address = firstAddress(token, one);
    sell(token, one, address, UUID.randomUUID().toString(), 1)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PLAN_NOT_FOUND"));
    jdbc.sql(
            """
            INSERT INTO catalog_plan_version
              (plan_id, version_number, status, price_amount, currency, billing_period)
            VALUES (:plan, 2, 'DRAFT', 999, 'INR', 'MONTHLY')
            """)
        .param("plan", UUID.fromString(planId()))
        .update();
    sell(token, one, address, planId(), 2)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PLAN_VERSION_NOT_AVAILABLE"));
    // Bad input.
    sell(token, one, address, planId(), 0).andExpect(status().isBadRequest());
    assertThat(
            jdbc.sql("SELECT count(*) FROM subscription_service WHERE customer_id = :id")
                .param("id", UUID.fromString(one))
                .query(Integer.class)
                .single())
        .isZero();
  }

  @Test
  void list_isPagedAndSearchesByNameOrPhonePrefix() throws Exception {
    String token = bearer(login(NORTH_MANAGER));
    String phone = phone();
    register(token, "North", "Reg Test Zeta", phone).andExpect(status().isCreated());
    register(token, "North", "Reg Test Zoe", phone()).andExpect(status().isCreated());

    mvc.perform(get(CUSTOMERS).param("q", "reg test z").header("Authorization", token))
        .andExpect(jsonPath("$.totalItems").value(2));
    mvc.perform(get(CUSTOMERS).param("q", phone).header("Authorization", token))
        .andExpect(jsonPath("$.totalItems").value(1))
        .andExpect(jsonPath("$.items[0].fullName").value("Reg Test Zeta"));
    mvc.perform(
            get(CUSTOMERS)
                .param("q", "reg test z")
                .param("size", "1")
                .header("Authorization", token))
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.totalPages").value(2));
  }

  // ------------------------------------------------------------------ helpers

  private ResultActions register(String token, String branch, String name, String phone)
      throws Exception {
    return register(token, branch, name, phone, null);
  }

  private ResultActions register(
      String token, String branch, String name, String phone, String idempotencyKey)
      throws Exception {
    MockHttpServletRequestBuilder request =
        post(CUSTOMERS)
            .header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"branchId":"%s","fullName":"%s","email":"person@example.test","phone":"%s",
                 "address":{"label":"Home","line1":"12 Lake View Road","city":"Delhi",
                            "postalCode":"110001"}}
                """
                    .formatted(
                        branch("North".equals(branch) ? "BR-NORTH" : "BR-SOUTH"), name, phone));
    if (idempotencyKey != null) {
      request.header("Idempotency-Key", idempotencyKey);
    }
    return mvc.perform(request);
  }

  private ResultActions addAddress(String token, String customerId) throws Exception {
    return mvc.perform(
        post(CUSTOMERS + "/" + customerId + "/addresses")
            .header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"label\":\"Shop\",\"line1\":\"4 Market Street\",\"city\":\"Delhi\",\"postalCode\":\"110002\"}"));
  }

  private ResultActions sell(
      String token, String customerId, String addressId, String planId, int version)
      throws Exception {
    return mvc.perform(
        post(CUSTOMERS + "/" + customerId + "/services")
            .header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"addressId\":\"%s\",\"planId\":\"%s\",\"planVersionNumber\":%d}"
                    .formatted(addressId, planId, version)));
  }

  private static String serviceId(ResultActions sold) throws Exception {
    return JsonPath.read(
        sold.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),
        "$.id");
  }

  private String customerWithAddress(String token, String name) throws Exception {
    return JsonPath.read(
        register(token, "North", name, phone())
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString(),
        "$.id");
  }

  private String firstAddress(String token, String customerId) throws Exception {
    return JsonPath.read(
        mvc.perform(get(CUSTOMERS + "/" + customerId).header("Authorization", token))
            .andReturn()
            .getResponse()
            .getContentAsString(),
        "$.addresses[0].id");
  }

  private String planId() {
    return jdbc.sql("SELECT id FROM catalog_plan WHERE code = 'HOME-100'")
        .query(UUID.class)
        .single()
        .toString();
  }

  private UUID branch(String code) {
    return jdbc.sql("SELECT id FROM branch_branch WHERE code = :code")
        .param("code", code)
        .query(UUID.class)
        .single();
  }

  private int auditCount(String action, String entityId) {
    return jdbc.sql("SELECT count(*) FROM audit_record WHERE action = :a AND entity_id = :id")
        .param("a", action)
        .param("id", UUID.fromString(entityId))
        .query(Integer.class)
        .single();
  }

  /** A valid, unique phone number. */
  private static String phone() {
    return "+91" + (7_000_000_000L + ThreadLocalRandom.current().nextLong(1_000_000_000L));
  }
}
