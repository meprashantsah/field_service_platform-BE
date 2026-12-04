/** Installation jobs, completion and offline sync. Skeleton - built in Phases 03 and 04. */
@NullMarked
@ApplicationModule(
    displayName = "Installation",
    allowedDependencies = {"shared", "branch", "identity", "audit", "customer", "subscription"})
package com.prashant.field_service_platform.installation;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
