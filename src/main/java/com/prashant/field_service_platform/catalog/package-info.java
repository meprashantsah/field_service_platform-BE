/** Plans and their versions: the admin creates and publishes them, everyone else reads them. */
@NullMarked
@ApplicationModule(
    displayName = "Catalog",
    allowedDependencies = {"shared"})
package com.prashant.field_service_platform.catalog;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
