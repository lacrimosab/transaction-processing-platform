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

import com.transactionplatform.banking.entity.Account;
import com.transactionplatform.banking.entity.BankUser;
import com.transactionplatform.banking.repository.AccountRepository;
import com.transactionplatform.banking.repository.BankUserRepository;
import com.jayway.jsonpath.JsonPath;
import com.transactionplatform.banking.entity.Transfer;
import com.transactionplatform.banking.entity.TransferStatus;
import com.transactionplatform.banking.entity.LedgerEntry;
import com.transactionplatform.banking.repository.TransferRepository;
import com.transactionplatform.banking.repository.LedgerEntryRepository;
import com.transactionplatform.banking.dto.TransferRequest;

import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import jakarta.validation.Validator;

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

    @Autowired
    private PasswordEncoder passwordEncoder;

    private static final String TEST_USER_PASSWORD =
        "integration-test-user-password";

    @Autowired
    private BankUserRepository userRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private TransferRepository transferRepository;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private Validator validator;

    @LocalServerPort
    private int port;

    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build();

    private HttpResponse<String> get(String path)
                throws Exception {

        return get(path, null, null);
        }

        private HttpResponse<String> get(
                String path,
                String email,
                String password) throws Exception {

        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(
                        "http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));

        if (email != null && password != null) {

                String credentials = email + ":" + password;

                String encodedCredentials = Base64
                        .getEncoder()
                        .encodeToString(
                                credentials.getBytes(StandardCharsets.UTF_8)
                        );

                builder.header(
                        "Authorization",
                        "Basic " + encodedCredentials
                );
        }

        return httpClient.send(
                builder.GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private BankUser createTestUser() {

        String email =
                "test-" + UUID.randomUUID() + "@example.test";

        String passwordHash =
                passwordEncoder.encode(TEST_USER_PASSWORD);

        return userRepository.save(
                new BankUser(email, passwordHash)
        );
    }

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
    @Test
        void existingAccountReturns200() throws Exception {

        BankUser user = createTestUser();

        Account account = accountRepository.save(
                new Account(user, 50_000)
        );

        HttpResponse<String> response = get(
                "/accounts/" + account.getId(),
                user.getEmail(),
                TEST_USER_PASSWORD
        );

        assertEquals(200, response.statusCode());

        Map<String, Object> body =
                JsonPath.parse(response.body()).read("$");

        assertEquals(account.getId().toString(), body.get("id"));

        assertEquals(
                50_000L,
                ((Number) body.get("balanceCents")).longValue()
        );

        assertEquals("EUR", body.get("currency"));

        assertNotNull(body.get("createdAt"));

        assertEquals(
                Set.of("id", "balanceCents", "currency", "createdAt"),
                body.keySet()
        );
    }

    @Test
        void nonexistentAccountReturns404() throws Exception {

        BankUser user = createTestUser();

        UUID unknownId = UUID.randomUUID();

        HttpResponse<String> response = get(
                "/accounts/" + unknownId,
                user.getEmail(),
                TEST_USER_PASSWORD
        );

        assertEquals(404, response.statusCode());

        String title = JsonPath.read(response.body(), "$.title");

        assertEquals("Account not found", title);
    }

    @Test
        void malformedAccountIdReturns400() throws Exception {

        BankUser user = createTestUser();

        HttpResponse<String> response = get(
                "/accounts/invalid-id",
                user.getEmail(),
                TEST_USER_PASSWORD
        );

        assertEquals(400, response.statusCode());
    }

    @Test
        void healthEndpointReturnsUp() throws Exception {

        HttpResponse<String> response =
                get("/actuator/health");

        assertEquals(200, response.statusCode());

        String status = JsonPath.read(response.body(), "$.status");

        assertEquals("UP", status);
    }

    @Test
        void openApiContainsAccountEndpoint() throws Exception {

        HttpResponse<String> response =
                get("/v3/api-docs");

        assertEquals(200, response.statusCode());

        Map<String, Object> paths =
                JsonPath.parse(response.body()).read("$.paths");

        assertTrue(paths.containsKey("/accounts/{id}"));
    }

    @Test
        void requestWithoutCredentialsReturns401() throws Exception {

        BankUser owner = createTestUser();

        Account account = accountRepository.save(
                new Account(owner, 50_000)
        );

        HttpResponse<String> response =
                get("/accounts/" + account.getId());

        assertEquals(401, response.statusCode());
    }

    @Test
        void incorrectPasswordReturns401() throws Exception {

        BankUser owner = createTestUser();

        Account account = accountRepository.save(
                new Account(owner, 50_000)
        );

        HttpResponse<String> response = get(
                "/accounts/" + account.getId(),
                owner.getEmail(),
                "incorrect-password"
        );

        assertEquals(401, response.statusCode());
    }

    @Test
        void unknownUserReturns401() throws Exception {

        HttpResponse<String> response = get(
                "/accounts/" + UUID.randomUUID(),
                "unknown@example.test",
                TEST_USER_PASSWORD
        );

        assertEquals(401, response.statusCode());
    }

    @Test
        void userCannotAccessAnotherUsersAccount() throws Exception {

        BankUser owner = createTestUser();

        BankUser anotherUser = createTestUser();

        Account account = accountRepository.save(
                new Account(owner, 50_000)
        );

        HttpResponse<String> response = get(
                "/accounts/" + account.getId(),
                anotherUser.getEmail(),
                TEST_USER_PASSWORD
        );

        assertEquals(404, response.statusCode());
    }

    @Test
        void pendingTransferPersistsAndLedgerEntriesBalance() {

        BankUser sender = createTestUser();
        BankUser recipient = createTestUser();

        Account source = accountRepository.save(
                new Account(sender, 50_000)
        );

        Account target = accountRepository.save(
                new Account(recipient, 30_000)
        );

        String key = UUID.randomUUID().toString();

        Transfer transfer = transferRepository.saveAndFlush(
                new Transfer(
                        sender,
                        source,
                        target,
                        10_000,
                        key
                )
        );

        Transfer storedTransfer = transferRepository
                .findByRequestedBy_IdAndIdempotencyKey(
                        sender.getId(),
                        key
                )
                .orElseThrow();

        assertEquals(transfer.getId(), storedTransfer.getId());
        assertEquals(10_000L, storedTransfer.getAmountCents());
        assertEquals(
                TransferStatus.PENDING,
                storedTransfer.getStatus()
        );

        LedgerEntry debit = LedgerEntry.debit(transfer);
        LedgerEntry credit = LedgerEntry.credit(transfer);

        assertEquals(source.getId(), debit.getAccount().getId());
        assertEquals(target.getId(), credit.getAccount().getId());

        assertEquals(-10_000L, debit.getAmountCents());
        assertEquals(10_000L, credit.getAmountCents());

        assertEquals(
                0L,
                debit.getAmountCents() + credit.getAmountCents()
        );

        assertTrue(
                ledgerEntryRepository
                        .findByTransfer_Id(transfer.getId())
                        .isEmpty()
        );
    }

    @Test
        void validTransferRequestPassesValidation() {

        TransferRequest request = new TransferRequest(
                UUID.randomUUID(),
                UUID.randomUUID(),
                10_000L
        );

        assertTrue(validator.validate(request).isEmpty());
    }

    @Test
        void nonPositiveTransferAmountsAreRejected() {

        UUID source = UUID.randomUUID();
        UUID target = UUID.randomUUID();

        TransferRequest zeroAmount =
                new TransferRequest(source, target, 0L);

        TransferRequest negativeAmount =
                new TransferRequest(source, target, -100L);

        assertFalse(
                validator.validate(zeroAmount).isEmpty()
        );

        assertFalse(
                validator.validate(negativeAmount).isEmpty()
        );
    }

    @Test
        void missingTransferFieldsAreRejected() {

        TransferRequest request = new TransferRequest(
                null,
                null,
                null
        );

        assertEquals(
                3,
                validator.validate(request).size()
        );
    }

    @Test
        void sameSourceAndTargetAreRejected() {

        UUID accountId = UUID.randomUUID();

        TransferRequest request = new TransferRequest(
                accountId,
                accountId,
                1_000L
        );

        assertFalse(validator.validate(request).isEmpty());
    }
}