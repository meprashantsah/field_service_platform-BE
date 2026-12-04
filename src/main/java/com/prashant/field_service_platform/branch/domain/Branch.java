package com.prashant.field_service_platform.branch.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** A company branch: the unit of access control. Read-only in this phase. */
@Entity
@Table(name = "branch_branch")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Branch {

  @Id private UUID id;

  private String code;
  private String name;
  private String city;
}
