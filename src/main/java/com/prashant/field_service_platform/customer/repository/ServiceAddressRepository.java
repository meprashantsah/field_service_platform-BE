package com.prashant.field_service_platform.customer.repository;

import com.prashant.field_service_platform.customer.domain.ServiceAddress;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** Always query through a BranchScopeSpecification; never call findById directly. */
public interface ServiceAddressRepository
    extends JpaRepository<ServiceAddress, UUID>, JpaSpecificationExecutor<ServiceAddress> {}
