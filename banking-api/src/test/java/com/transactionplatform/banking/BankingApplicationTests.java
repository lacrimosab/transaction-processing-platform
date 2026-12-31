package com.transactionplatform.banking;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@ActiveProfiles("test")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
class BankingApplicationTests {

    private static final String BANKING_PASSWORD =
            "banking-integration-test-password";

    @Container
    static PostgreSQLContainer postgres =
            new PostgreSQLContainer("pgvector/pgvector:0.8.2-pg17")
                    .withDatabaseName("transaction_platform")
                    .withUsername("platform_admin")
                    .withPassword("admin-integration-test-password")
                    .withEnv("BANKING_DB_PASSWORD", BANKING_PASSWORD)
                    .withEnv("AI_DB_PASSWORD", "ai-integration-test-password")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath(
                                    "../database/init/01-bootstrap.sh",
                                    0755
                            ),
                            "/docker-entrypoint-initdb.d/01-bootstrap.sh"
                    );

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {

        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "banking_app");
        registry.add("spring.datasource.password", () -> BANKING_PASSWORD);
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void databaseMigrationsAndPermissionsAreCorrect() {

        Long appliedMigrations = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM banking.flyway_schema_history
                WHERE version = '1' AND success
                """,
                Long.class
        );

        assertEquals(1L, appliedMigrations.longValue());

        Boolean aiCanReadAccounts = jdbcTemplate.queryForObject(
                """
                SELECT has_table_privilege(
                    'ai_app', 'banking.accounts', 'SELECT'
                )
                """,
                Boolean.class
        );

        Boolean aiCanUpdateAccounts = jdbcTemplate.queryForObject(
                """
                SELECT has_table_privilege(
                    'ai_app', 'banking.accounts', 'UPDATE'
                )
                """,
                Boolean.class
        );

        assertEquals(Boolean.FALSE, aiCanReadAccounts);
        assertEquals(Boolean.FALSE, aiCanUpdateAccounts);
    }
}