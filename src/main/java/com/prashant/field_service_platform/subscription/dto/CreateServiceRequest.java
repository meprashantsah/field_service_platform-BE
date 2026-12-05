package com.prashant.field_service_platform.subscription.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** Subscribe the customer to one version of a plan at one of their addresses. */
public record CreateServiceRequest(
    @NotNull UUID addressId, @NotNull UUID planId, @Min(1) int planVersionNumber) {}
