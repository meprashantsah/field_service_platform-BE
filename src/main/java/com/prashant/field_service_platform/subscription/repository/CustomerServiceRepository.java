package com.prashant.field_service_platform.subscription.repository;

import com.prashant.field_service_platform.subscription.domain.CustomerService;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** Always query through a BranchScopeSpecification; never call findById directly. */
public interface CustomerServiceRepository
    extends JpaRepository<CustomerService, UUID>, JpaSpecificationExecutor<CustomerService> {}
