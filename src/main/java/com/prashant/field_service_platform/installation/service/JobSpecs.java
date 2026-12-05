package com.prashant.field_service_platform.installation.service;

import com.prashant.field_service_platform.installation.domain.InstallationJob;
import com.prashant.field_service_platform.installation.enums.JobStatus;
import com.prashant.field_service_platform.shared.error.NotFoundException;
import com.prashant.field_service_platform.shared.security.BranchScopeSpecification;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.domain.Specification;

/** The query filters, including the access rules (who may see or change which job). */
final class JobSpecs {

  static final String READ = "installation:read";
  static final String READ_ASSIGNED = "installation:read-assigned";
  static final String MANAGE = "installation:manage";
  static final String COMPLETE = "installation:complete";
  static final String REVIEW = "installation:review";

  private JobSpecs() {}

  /** Missing and out-of-scope jobs look the same to the caller. */
  static NotFoundException notFound() {
    return new NotFoundException("JOB_NOT_FOUND", "Job not found.");
  }

  static Specification<InstallationJob> byId(UUID id) {
    return (root, query, builder) -> builder.equal(root.get("id"), id);
  }

  /** Jobs in the branches where the caller holds this permission. */
  static Specification<InstallationJob> inBranchesWith(CurrentUser user, String permission) {
    return BranchScopeSpecification.inBranches(user.branchesWith(permission));
  }

  /**
   * What the caller may open: every job in their office branches, plus (as an engineer) the jobs
   * assigned to them in their engineer branches.
   */
  static Specification<InstallationJob> visibleTo(CurrentUser user) {
    Specification<InstallationJob> mine =
        BranchScopeSpecification.<InstallationJob>inBranches(user.branchesWith(READ_ASSIGNED))
            .and((root, query, builder) ->
                builder.equal(root.get("assignedEngineerId"), user.userId()));
    return inBranchesWith(user, READ).or(mine);
  }

  /** The jobs this engineer may work on: assigned to them, in a branch where they may complete. */
  static Specification<InstallationJob> workableBy(CurrentUser user) {
    return BranchScopeSpecification.<InstallationJob>inBranches(user.branchesWith(COMPLETE))
        .and(
            (root, query, builder) -> builder.equal(root.get("assignedEngineerId"), user.userId()));
  }

  static Specification<InstallationJob> hasStatus(@Nullable JobStatus status) {
    return (root, query, builder) ->
        status == null ? builder.conjunction() : builder.equal(root.get("status"), status);
  }

  static Specification<InstallationJob> assignedTo(@Nullable UUID engineerId) {
    return (root, query, builder) ->
        engineerId == null
            ? builder.conjunction()
            : builder.equal(root.get("assignedEngineerId"), engineerId);
  }

  static Specification<InstallationJob> forCustomer(@Nullable UUID customerId) {
    return (root, query, builder) ->
        customerId == null
            ? builder.conjunction()
            : builder.equal(root.get("customerId"), customerId);
  }

  static Specification<InstallationJob> scheduledFrom(@Nullable Instant from) {
    return (root, query, builder) ->
        from == null
            ? builder.conjunction()
            : builder.greaterThanOrEqualTo(root.<Instant>get("scheduledStart"), from);
  }

  static Specification<InstallationJob> scheduledBefore(@Nullable Instant to) {
    return (root, query, builder) ->
        to == null
            ? builder.conjunction()
            : builder.lessThan(root.<Instant>get("scheduledStart"), to);
  }

  static Specification<InstallationJob> forService(UUID serviceId) {
    return (root, query, builder) -> builder.equal(root.get("serviceId"), serviceId);
  }

  static Specification<InstallationJob> notCancelled() {
    return (root, query, builder) -> builder.notEqual(root.get("status"), JobStatus.CANCELLED);
  }
}
