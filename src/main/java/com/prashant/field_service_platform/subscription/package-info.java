/** A customer's services: selling a plan at an address, and lookups for installation. */
@NullMarked
@ApplicationModule(
    displayName = "Subscription",
    allowedDependencies = {"shared", "customer::facade", "catalog::facade"})
package com.prashant.field_service_platform.subscription;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
