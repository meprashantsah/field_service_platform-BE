/** Installation jobs, completion and offline sync. Skeleton - built in Phases 03 and 04. */
@NullMarked
@ApplicationModule(
    displayName = "Installation",
    allowedDependencies = {
      "shared",
      "branch::facade",
      "identity::facade",
      "audit",
      "customer::facade",
      "subscription::facade"
    })
package com.prashant.field_service_platform.installation;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
