package com.prashant.field_service_platform.customer.repository;

import com.prashant.field_service_platform.customer.domain.Customer;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** Always query through a BranchScopeSpecification; never call findById directly. */
public interface CustomerRepository
    extends JpaRepository<Customer, UUID>, JpaSpecificationExecutor<Customer> {}
