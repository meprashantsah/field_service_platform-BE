package com.prashant.field_service_platform.branch.repository;

import com.prashant.field_service_platform.branch.domain.Branch;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BranchRepository extends JpaRepository<Branch, UUID> {}
