package com.prashant.field_service_platform.identity.facade;

import java.util.UUID;

/** The little of a user that other modules may show, e.g. in a picker. */
public record UserView(UUID id, String fullName) {}
