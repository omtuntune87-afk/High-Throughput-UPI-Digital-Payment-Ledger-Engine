package com.upiengine.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import com.upiengine.ledger.common.web.CorrelationIdFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Testcontainers
class PostgresFlywayStartupIT {

    private static final String DB_NAME = "ledger";
    private static final String ADMIN_USER = "postgres";
    private static final String ADMIN_PASSWORD = "postgres";
    private static final String MIGRATOR_USER = "ledger_migrator";
    private static final String MIGRATOR_PASSWORD = "ledger_migrator";
    private static final String APP_USER = "ledger_app";
    private static final String APP_PASSWORD = "ledger_app";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName(DB_NAME)
            .withUsername(ADMIN_USER)
            .withPassword(ADMIN_PASSWORD)
            .withEnv("LEDGER_MIGRATOR_USER", MIGRATOR_USER)
            .withEnv("LEDGER_MIGRATOR_PASSWORD", MIGRATOR_PASSWORD)
            .withEnv("LEDGER_APP_USER", APP_USER)
            .withEnv("LEDGER_APP_PASSWORD", APP_PASSWORD)
            .withCopyFileToContainer(
                    MountableFile.forHostPath(Path.of("docker/postgres/init/01-create-roles.sh").toAbsolutePath(), 0755),
                    "/docker-entrypoint-initdb.d/01-create-roles.sh");

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> APP_USER);
        registry.add("spring.datasource.password", () -> APP_PASSWORD);
        registry.add("spring.flyway.url", POSTGRES::getJdbcUrl);
        registry.add("spring.flyway.user", () -> MIGRATOR_USER);
        registry.add("spring.flyway.password", () -> MIGRATOR_PASSWORD);
        registry.add("ledger.security.jwt.secret", () -> "test-secret-test-secret-test-secret-32-bytes");
    }

    @Autowired
    MockMvc mockMvc;

    @Test
    void contextStartsFlywayAppliesAndHealthEndpointsAreUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void flywayBaselineAppliedAndRoleSeparationIsEnforced() throws Exception {
        // All application-level assertions use the restricted ledger_app role.
        try (Connection app = DriverManager.getConnection(POSTGRES.getJdbcUrl(), APP_USER, APP_PASSWORD)) {
            assertThat(queryString(app,
                    "select table_schema from information_schema.tables where table_name = 'flyway_schema_history'"))
                    .isEqualTo("ledger");
            assertThat(queryLong(app, "select count(*) from ledger.flyway_schema_history where success = true"))
                    .isGreaterThanOrEqualTo(1);
            assertThat(queryString(app,
                    "select has_schema_privilege('ledger_app', 'ledger', 'USAGE')::text")).isEqualTo("true");
            assertThat(queryString(app,
                    "select has_schema_privilege('ledger_app', 'ledger', 'CREATE')::text")).isEqualTo("false");
        }

        // App user can connect and read, but cannot create schema objects.
        try (Connection app = DriverManager.getConnection(POSTGRES.getJdbcUrl(), APP_USER, APP_PASSWORD);
             Statement stmt = app.createStatement()) {
            try (ResultSet rs = stmt.executeQuery("SELECT 1")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isEqualTo(1);
            }
            Exception denied = null;
            try {
                stmt.execute("CREATE TABLE ledger.phase2_probe(id bigint primary key)");
            } catch (Exception e) {
                denied = e;
            }
            assertThat(denied).as("app user must not have CREATE on ledger schema").isNotNull();
            assertThat(denied.getMessage()).containsIgnoringCase("permission denied");
        }
    }

    @Test
    void unknownRouteReturnsSafeApiErrorWithCorrelationId() throws Exception {
        mockMvc.perform(get("/no-such-route").header(CorrelationIdFilter.HEADER_NAME, "it-corr-1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Resource not found"))
                .andExpect(jsonPath("$.correlationId").value("it-corr-1"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.stackTrace").doesNotExist());
    }

    private static String queryString(Connection connection, String sql) throws Exception {
        try (Statement stmt = connection.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private static long queryLong(Connection connection, String sql) throws Exception {
        try (Statement stmt = connection.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
