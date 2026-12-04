/** Demo data for local runs; only active when {@code app.dev-seed.enabled=true}. */
@NullMarked
@ApplicationModule(
    displayName = "Dev seed",
    allowedDependencies = {})
package com.prashant.field_service_platform.devseed;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
