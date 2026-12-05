package com.prashant.field_service_platform.customer.repository;

import com.prashant.field_service_platform.customer.domain.ServiceAddress;
import java.math.BigDecimal;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Always query through a BranchScopeSpecification; never call findById directly. */
public interface ServiceAddressRepository
    extends JpaRepository<ServiceAddress, UUID>, JpaSpecificationExecutor<ServiceAddress> {

  @Query(
      value =
          """
          INSERT INTO customer_service_address
            (customer_id, branch_id, label, line1, line2, city, state, postal_code, country,
             latitude, longitude, access_notes)
          VALUES
            (:customer, :branch, :label, :line1, :line2, :city, :state, :postal, :country,
             :lat, :lon, :notes)
          RETURNING id
          """,
      nativeQuery = true)
  UUID insertAddress(
      @Param("customer") UUID customerId,
      @Param("branch") UUID branchId,
      @Param("label") String label,
      @Param("line1") String line1,
      @Param("line2") @Nullable String line2,
      @Param("city") String city,
      @Param("state") @Nullable String state,
      @Param("postal") String postalCode,
      @Param("country") String country,
      @Param("lat") @Nullable BigDecimal latitude,
      @Param("lon") @Nullable BigDecimal longitude,
      @Param("notes") @Nullable String accessNotes);
}
