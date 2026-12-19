package com.upiengine.ledger.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.upiengine.ledger.support.PostgresIntegrationTest;
import org.springframework.boot.test.context.SpringBootTest;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@AnalyzeClasses(packages = "com.upiengine.ledger", importOptions = ImportOption.OnlyIncludeTests.class)
class IntegrationTestBaseRuleTest {

    /**
     * Integration tests must use the shared restricted-role Postgres base so the ledger_app
     * role/privilege assertions apply. Explicit allowlist:
     * - FailureChaosIT: fixed-port container required to preserve JDBC URL across Docker stop/start.
     * - PostgresFlywayStartupIT: validates Flyway/migrator/app role bootstrap with its own container wiring.
     */
    @ArchTest
    static final ArchRule springBootTestsMustUseSharedBase = classes()
            .that().areAnnotatedWith(SpringBootTest.class)
            .and().areNotAssignableTo(PostgresIntegrationTest.class)
            .should().haveSimpleName("FailureChaosIT")
            .orShould().haveSimpleName("PostgresFlywayStartupIT")
            .as("Spring Boot integration tests must extend PostgresIntegrationTest (allowlisted: FailureChaosIT, PostgresFlywayStartupIT)");
}
