package com.prashant.field_service_platform.subscription.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** One service a customer bought, at one address. Read-only in this phase. */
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

  @Column(name = "plan_version_id")
  private UUID planVersionId;

  private String status;
}
