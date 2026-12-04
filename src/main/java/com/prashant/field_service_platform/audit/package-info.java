/** Append-only audit trail: writes records for other modules and serves the audit list. */
@NullMarked
@ApplicationModule(
    displayName = "Audit",
    allowedDependencies = {"shared"})
package com.prashant.field_service_platform.audit;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
