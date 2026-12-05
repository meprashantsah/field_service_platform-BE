package com.prashant.field_service_platform.customer.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** A customer, owned by exactly one branch. Written with SQL (CustomerWriteRepository). */
@Entity
@Table(name = "customer_customer")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Customer {

  @Id private UUID id;

  @Column(name = "customer_number")
  private String customerNumber;

  @Column(name = "branch_id")
  private UUID branchId;

  @Column(name = "full_name")
  private String fullName;

  private String email;
  private String phone;
  private String status;
  private String type;

  @Column(name = "created_at")
  private Instant createdAt;
}
