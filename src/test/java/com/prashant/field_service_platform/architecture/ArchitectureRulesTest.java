package com.prashant.field_service_platform.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import jakarta.persistence.Entity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.repository.Repository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Layering rules from CLAUDE.md that the compiler cannot enforce. */
@AnalyzeClasses(
    packages = "com.prashant.field_service_platform",
    importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureRulesTest {

  // Rules are vacuously true until the first controller/entity exists (Phase 02+), hence
  // allowEmptyShould.

  @ArchTest
  static final ArchRule controllersDoNotUseRepositories =
      noClasses()
          .that()
          .areAnnotatedWith(RestController.class)
          .or()
          .areAnnotatedWith(Controller.class)
          .should()
          .dependOnClassesThat()
          .areAssignableTo(Repository.class)
          .allowEmptyShould(true);

  @ArchTest
  static final ArchRule noFieldInjection =
      noFields()
          .should()
          .beAnnotatedWith(Autowired.class)
          .because("use constructor injection (@RequiredArgsConstructor)")
          .allowEmptyShould(true);

  @ArchTest
  static final ArchRule entitiesDoNotLeakIntoWebLayer =
      noClasses()
          .that()
          .resideInAnyPackage("..controller..", "..dto..", "..web..")
          .should()
          .dependOnClassesThat()
          .areAnnotatedWith(Entity.class)
          .because("controllers and DTOs use records, never JPA entities")
          .allowEmptyShould(true);

  @ArchTest
  static final ArchRule entitiesDoNotLeakIntoEvents =
      noClasses()
          .that()
          .resideInAPackage("..events..")
          .should()
          .dependOnClassesThat()
          .areAnnotatedWith(Entity.class)
          .because("events are contracts made of ids and facts, never entities")
          .allowEmptyShould(true);

  @ArchTest
  static final ArchRule everyEndpointDeclaresItsPermission =
      methods()
          .that()
          .areMetaAnnotatedWith(RequestMapping.class)
          .and()
          .areDeclaredInClassesThat()
          .areAnnotatedWith(RestController.class)
          .and()
          .areDeclaredInClassesThat()
          .doNotHaveSimpleName("AuthController")
          .should()
          .beAnnotatedWith(PreAuthorize.class)
          .because("default deny: login and refresh are the only public endpoints")
          .allowEmptyShould(true);

  @ArchTest
  static final ArchRule repositoriesLiveInRepositoryPackages =
      classes()
          .that()
          .areAssignableTo(Repository.class)
          .should()
          .resideInAPackage("..repository..")
          .allowEmptyShould(true);
}
