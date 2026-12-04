package com.prashant.field_service_platform.customer.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A customer's service address; carries the branch id of its customer. Read-only in this phase. */
@Entity
@Table(name = "customer_service_address")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ServiceAddress {

  @Id private UUID id;

  @Column(name = "customer_id")
  private UUID customerId;

  @Column(name = "branch_id")
  private UUID branchId;

  private String label;
  private String line1;
  private String line2;
  private String city;
  private String state;

  @Column(name = "postal_code")
  private String postalCode;

  // The column is char(2), which Hibernate validates as CHAR, not VARCHAR.
  @JdbcTypeCode(SqlTypes.CHAR)
  private String country;

  private BigDecimal latitude;
  private BigDecimal longitude;

  @Column(name = "access_notes")
  private String accessNotes;
}
