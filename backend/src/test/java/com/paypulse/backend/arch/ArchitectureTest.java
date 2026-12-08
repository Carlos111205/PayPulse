package com.paypulse.backend.arch;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RestController;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

/**
 * Architecture fitness functions. These lock in the layered boundaries the whole
 * design leans on, so a careless import fails the build rather than slowly
 * rotting the architecture.
 */
class ArchitectureTest {

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.paypulse.backend");
    }

    @Test
    void domainLayerIsIndependentOfFrameworksAndHigherLayers() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("..domain..")
                .should().dependOnClassesThat()
                .resideInAnyPackage("com.paypulse.backend..service..", "com.paypulse.backend..repo..",
                        "com.paypulse.backend..web..");
        rule.check(classes);
    }

    @Test
    void servicesDoNotDependOnWebLayer() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("..service..")
                .should().dependOnClassesThat().resideInAPackage("com.paypulse.backend..web..");
        rule.check(classes);
    }

    @Test
    void repositoriesDoNotDependOnServicesOrWeb() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("..repo..")
                .should().dependOnClassesThat()
                .resideInAnyPackage("com.paypulse.backend..service..", "com.paypulse.backend..web..");
        rule.check(classes);
    }

    @Test
    void restControllersAreNamedController() {
        ArchRule rule = classes()
                .that().areAnnotatedWith(RestController.class)
                .should().haveSimpleNameEndingWith("Controller");
        rule.check(classes);
    }

    @Test
    void moneyPackageNeverUsesFloatingPoint() {
        ArchRule fieldsRule = noFields()
                .that().areDeclaredInClassesThat().resideInAPackage("..money..")
                .should().haveRawType(double.class).orShould().haveRawType(float.class);
        fieldsRule.check(classes);
    }
}
