package com.prashant.field_service_platform.subscription.repository;

import com.prashant.field_service_platform.subscription.domain.CustomerService;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Always query through a BranchScopeSpecification; never call findById directly. */
public interface CustomerServiceRepository
    extends JpaRepository<CustomerService, UUID>, JpaSpecificationExecutor<CustomerService> {

  /**
   * Is there already a pending or active service of this plan at this address (suspended ones do
   * not count)?
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT EXISTS (SELECT 1 FROM subscription_service
                         WHERE customer_id = :customer AND address_id = :address AND plan_id = :plan
                           AND status IN ('PENDING', 'ACTIVE'))
          """)
  boolean liveServiceExists(
      @Param("customer") UUID customerId,
      @Param("address") UUID addressId,
      @Param("plan") UUID planId);

  /**
   * Inserts a PENDING service with the plan version's terms copied in. Plain SQL because the
   * service number comes from a sequence and the benefits go into a jsonb column.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          INSERT INTO subscription_service
            (customer_id, branch_id, address_id, plan_id, plan_version_id,
             terms_price_amount, terms_currency, terms_billing_period, terms_contract_months,
             terms_installation_required, terms_payment_required, terms_benefits, created_by)
          VALUES
            (:customer, :branch, :address, :plan, :version,
             :price, :currency, :period, :months,
             :installation, :payment, CAST(:benefits AS jsonb), :by)
          RETURNING id
          """)
  UUID insertService(
      @Param("customer") UUID customerId,
      @Param("branch") UUID branchId,
      @Param("address") UUID addressId,
      @Param("plan") UUID planId,
      @Param("version") UUID planVersionId,
      @Param("price") BigDecimal price,
      @Param("currency") String currency,
      @Param("period") String billingPeriod,
      @Param("months") int contractMonths,
      @Param("installation") boolean installationRequired,
      @Param("payment") boolean paymentRequired,
      @Param("benefits") String benefitsJson,
      @Param("by") UUID createdBy);
}
