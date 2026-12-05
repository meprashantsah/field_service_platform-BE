package com.prashant.field_service_platform.customer.repository;

import com.prashant.field_service_platform.customer.domain.Customer;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Always query through a BranchScopeSpecification; never call findById directly. Customers are
 * inserted with SQL because the customer number comes from a database sequence (CLAUDE.md section
 * 6).
 */
public interface CustomerRepository
    extends JpaRepository<Customer, UUID>, JpaSpecificationExecutor<Customer> {

  @Query(
      value =
          "SELECT EXISTS (SELECT 1 FROM customer_customer WHERE branch_id = :branch AND phone = :phone)",
      nativeQuery = true)
  boolean phoneTaken(@Param("branch") UUID branchId, @Param("phone") String phone);

  @Query(
      value =
          """
          INSERT INTO customer_customer (branch_id, type, full_name, email, phone, created_by)
          VALUES (:branch, :type, :name, :email, :phone, :by)
          RETURNING id
          """,
      nativeQuery = true)
  UUID insertCustomer(
      @Param("branch") UUID branchId,
      @Param("type") String type,
      @Param("name") String fullName,
      @Param("email") @Nullable String email,
      @Param("phone") String phone,
      @Param("by") @Nullable UUID createdBy);
}
