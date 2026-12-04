/**
 * Tiny shared kernel: error model, clock, trace id, base entity, paging. No business logic.
 *
 * <p>Declared OPEN so every module may use its types without named interfaces.
 */
@NullMarked
@ApplicationModule(displayName = "Shared kernel", type = ApplicationModule.Type.OPEN)
package com.prashant.field_service_platform.shared;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
