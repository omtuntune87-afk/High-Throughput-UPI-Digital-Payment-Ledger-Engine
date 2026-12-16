package com.upiengine.ledger.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

@AnalyzeClasses(packages = "com.upiengine.ledger", importOptions = ImportOption.DoNotIncludeTests.class)
class PackageBoundaryTest {

    @ArchTest
    static final ArchRule commonMustNotDependOnOtherAppPackages = noClasses()
            .that().resideInAPackage("com.upiengine.ledger.common..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.upiengine.ledger.auth..",
                    "com.upiengine.ledger.user..",
                    "com.upiengine.ledger.account..",
                    "com.upiengine.ledger.payment..",
                    "com.upiengine.ledger.ledger..",
                    "com.upiengine.ledger.refund..",
                    "com.upiengine.ledger.fraud..",
                    "com.upiengine.ledger.reconciliation..",
                    "com.upiengine.ledger.audit..",
                    "com.upiengine.ledger.notification..",
                    "com.upiengine.ledger.reporting..",
                    "com.upiengine.ledger.admin..",
                    "com.upiengine.ledger.config..");

    @ArchTest
    static final ArchRule configMustNotDependOnBusinessModules = noClasses()
            .that().resideInAPackage("com.upiengine.ledger.config..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.upiengine.ledger.auth..",
                    "com.upiengine.ledger.user..",
                    "com.upiengine.ledger.account..",
                    "com.upiengine.ledger.payment..",
                    "com.upiengine.ledger.ledger..",
                    "com.upiengine.ledger.refund..",
                    "com.upiengine.ledger.fraud..",
                    "com.upiengine.ledger.reconciliation..",
                    "com.upiengine.ledger.audit..",
                    "com.upiengine.ledger.notification..",
                    "com.upiengine.ledger.reporting..",
                    "com.upiengine.ledger.admin..");

    @ArchTest
    static final ArchRule topLevelPackagesShouldBeFreeOfCycles = slices()
            .matching("com.upiengine.ledger.(*)..")
            .should().beFreeOfCycles();
}
