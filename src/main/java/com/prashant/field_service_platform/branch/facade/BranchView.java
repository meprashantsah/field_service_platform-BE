package com.prashant.field_service_platform.branch.facade;

import java.util.UUID;

public record BranchView(UUID id, String code, String name, String city) {}
