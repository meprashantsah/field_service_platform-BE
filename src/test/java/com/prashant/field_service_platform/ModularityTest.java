package com.prashant.field_service_platform;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/** Fails the build when a module reaches into another module's internals or creates a cycle. */
class ModularityTest {

  private static final ApplicationModules MODULES =
      ApplicationModules.of(FieldServicePlatformApplication.class);

  @Test
  void moduleBoundariesAreRespected() {
    MODULES.verify();
  }
}
