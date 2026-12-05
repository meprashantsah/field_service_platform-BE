/** Customers and their addresses: registering them, and lookups for other modules. */
@NullMarked
@ApplicationModule(
    displayName = "Customer",
    allowedDependencies = {"shared", "branch::facade"})
package com.prashant.field_service_platform.customer;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
