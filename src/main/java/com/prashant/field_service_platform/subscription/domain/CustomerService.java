package com.prashant.field_service_platform.subscription.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One service a customer bought, at one address, with the terms copied from the plan version at
 * purchase. Created with SQL (ServiceWriteRepository); read through JPA.
 */
@Entity
@Table(name = "subscription_service")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CustomerService {

  @Id private UUID id;

  @Column(name = "service_number")
  private String serviceNumber;

  @Column(name = "customer_id")
  private UUID customerId;

  @Column(name = "branch_id")
  private UUID branchId;

  @Column(name = "address_id")
  private UUID addressId;

  @Column(name = "plan_id")
  private UUID planId;

  @Column(name = "plan_version_id")
  private UUID planVersionId;

  private String status;

  @Column(name = "terms_price_amount")
  private BigDecimal termsPriceAmount;

  // The column is char(3), which Hibernate validates as CHAR, not VARCHAR.
  @Column(name = "terms_currency")
  @JdbcTypeCode(SqlTypes.CHAR)
  private String termsCurrency;

  @Column(name = "terms_billing_period")
  private String termsBillingPeriod;

  @Column(name = "terms_contract_months")
  private int termsContractMonths;

  @Column(name = "terms_installation_required")
  private boolean termsInstallationRequired;

  @Column(name = "terms_payment_required")
  private boolean termsPaymentRequired;

  /** JSON text; the column is jsonb, so it is cast on the way out. */
  @Column(name = "terms_benefits", columnDefinition = "jsonb")
  @ColumnTransformer(read = "terms_benefits::text", write = "CAST(? AS jsonb)")
  private String termsBenefits;

  @Column(name = "created_at")
  private Instant createdAt;
}
