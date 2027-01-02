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
import java.util.List;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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

    private record TransferFixture(
                BankUser sender,
                BankUser recipient,
                Account source,
                Account target
    ) {}

    private TransferFixture createTransferFixture(
                long sourceBalance,
                long targetBalance) {

        BankUser sender = createTestUser();
        BankUser recipient = createTestUser();

        Account source = accountRepository.save(
                new Account(sender, sourceBalance)
        );

        Account target = accountRepository.save(
                new Account(recipient, targetBalance)
        );

        return new TransferFixture(
                sender,
                recipient,
                source,
                target
        );
    }

    private long balance(UUID accountId) {

        return accountRepository.findById(accountId)
                .orElseThrow()
                .getBalanceCents();
    }

    private HttpResponse<String> postTransfer(
                UUID sourceId,
                UUID targetId,
                long amountCents,
                String idempotencyKey,
                String email) throws Exception {

        String body = """
                {
                        "sourceAccountId": "%s",
                        "targetAccountId": "%s",
                        "amountCents": %d
                }
                """.formatted(sourceId, targetId, amountCents);

        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(
                        "http://127.0.0.1:" + port + "/transfers"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json");

        if (idempotencyKey != null) {
                builder.header("Idempotency-Key", idempotencyKey);
        }

        if (email != null) {

                String credentials = email + ":" + TEST_USER_PASSWORD;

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
                builder.POST(
                        HttpRequest.BodyPublishers.ofString(body)
                ).build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private void assertNoTransferEffects(
                TransferFixture fixture,
                String key,
                long expectedSourceBalance,
                long expectedTargetBalance) {

        assertEquals(
                expectedSourceBalance,
                balance(fixture.source().getId())
        );

        assertEquals(
                expectedTargetBalance,
                balance(fixture.target().getId())
        );

        assertTrue(transferRepository
                .findByRequestedBy_IdAndIdempotencyKey(
                        fixture.sender().getId(), key)
                .isEmpty());

        assertTrue(transferRepository
                .findByRequestedBy_IdAndIdempotencyKey(
                        fixture.recipient().getId(), key)
                .isEmpty());

        assertTrue(ledgerEntryRepository
                .findByAccount_IdOrderByCreatedAtDesc(
                        fixture.source().getId())
                .isEmpty());

        assertTrue(ledgerEntryRepository
                .findByAccount_IdOrderByCreatedAtDesc(
                        fixture.target().getId())
                .isEmpty());
    }

    private record BatchResult(
                List<HttpResponse<String>> responses,
                int workers,
                long elapsedNanos
    ) {}

    private BatchResult runConcurrently(
                List<Callable<HttpResponse<String>>> requests,
                int maxWorkers) throws Exception {

        int workers = Math.min(requests.size(), maxWorkers);

        ExecutorService executor =
                Executors.newFixedThreadPool(workers);

        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);

        List<Future<HttpResponse<String>>> futures =
                new ArrayList<>();

        try {
                for (Callable<HttpResponse<String>> request : requests) {

                futures.add(executor.submit(() -> {

                        ready.countDown();

                        if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException(
                                "Timed out waiting for start signal");
                        }

                        return request.call();
                }));
                }

                assertTrue(
                        ready.await(10, TimeUnit.SECONDS),
                        "Workers did not become ready in time"
                );

                long startTime = System.nanoTime();

                start.countDown();

                List<HttpResponse<String>> responses =
                        new ArrayList<>();

                for (Future<HttpResponse<String>> future : futures) {

                responses.add(
                        future.get(30, TimeUnit.SECONDS)
                );
                }

                long elapsed = System.nanoTime() - startTime;

                return new BatchResult(
                        responses,
                        workers,
                        elapsed
                );

        } finally {
                start.countDown();
                executor.shutdownNow();
        }
    }

    private long countStatus(BatchResult batch, int statusCode) {

        return batch.responses().stream()
                .filter(response ->
                        response.statusCode() == statusCode)
                .count();
    }

    private void reportBatch(String name, BatchResult batch) {

        long completed = countStatus(batch, 201);
        long replayed = countStatus(batch, 200);
        long rejected = countStatus(batch, 409);

        long unexpected = batch.responses().size()
                - completed
                - replayed
                - rejected;

        double seconds = batch.elapsedNanos()
                / 1_000_000_000.0;

        double throughput = batch.responses().size() / seconds;

        System.out.printf(
                Locale.ROOT,
                """
                %n[%s]
                Requests: %d
                Workers: %d
                Completed: %d
                Replayed: %d
                Rejected: %d
                Unexpected responses: %d
                Elapsed: %.3f seconds
                Throughput: %.2f requests/second%n
                """,
                name,
                batch.responses().size(),
                batch.workers(),
                completed,
                replayed,
                rejected,
                unexpected,
                seconds,
                throughput
        );
    }

    private void assertAccountReconciled(UUID accountId) {

        Account account = accountRepository
                .findById(accountId)
                .orElseThrow();

        List<LedgerEntry> entries = ledgerEntryRepository
                .findByAccount_IdOrderByCreatedAtDesc(accountId);

        long ledgerMovement = entries.stream()
                .mapToLong(LedgerEntry::getAmountCents)
                .sum();

        long expectedBalance =
                account.getOpeningBalanceCents()
                + ledgerMovement;

        assertEquals(
                expectedBalance,
                account.getBalanceCents()
        );

        assertTrue(account.getBalanceCents() >= 0);
    }

    private void assertBalancedCompletedTransfers(
                BatchResult batch,
                long amountCents) {

        Set<UUID> transferIds = new HashSet<>();

        for (HttpResponse<String> response : batch.responses()) {

                if (response.statusCode() != 201) {
                continue;
                }

                String id = JsonPath.read(response.body(), "$.id");

                UUID transferId = UUID.fromString(id);

                assertTrue(
                        transferIds.add(transferId),
                        "Unexpected duplicate transfer ID"
                );

                Transfer transfer = transferRepository
                        .findById(transferId)
                        .orElseThrow();

                assertEquals(
                        TransferStatus.COMPLETED,
                        transfer.getStatus()
                );

                List<LedgerEntry> entries =
                        ledgerEntryRepository.findByTransfer_Id(
                                transferId);

                assertEquals(2, entries.size());

                List<Long> amounts = entries.stream()
                        .map(LedgerEntry::getAmountCents)
                        .sorted()
                        .toList();

                assertEquals(
                        List.of(-amountCents, amountCents),
                        amounts
                );
        }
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

    @Test
        void successfulTransferPreservesMoneyAndBalancesLedger()
                throws Exception {

        TransferFixture fixture = createTransferFixture(
                50_000, 30_000);

        String key = UUID.randomUUID().toString();

        HttpResponse<String> response = postTransfer(
                fixture.source().getId(),
                fixture.target().getId(),
                10_000,
                key,
                fixture.sender().getEmail()
        );

        assertEquals(201, response.statusCode());

        String status = JsonPath.read(response.body(), "$.status");
        String id = JsonPath.read(response.body(), "$.id");

        assertEquals("COMPLETED", status);

        UUID transferId = UUID.fromString(id);

        long sourceBalance = balance(fixture.source().getId());
        long targetBalance = balance(fixture.target().getId());

        assertEquals(40_000L, sourceBalance);
        assertEquals(40_000L, targetBalance);

        // Total money must be conserved.
        assertEquals(80_000L, sourceBalance + targetBalance);

        List<LedgerEntry> entries =
                ledgerEntryRepository.findByTransfer_Id(transferId);

        assertEquals(2, entries.size());

        long netMovement = entries.stream()
                .mapToLong(LedgerEntry::getAmountCents)
                .sum();

        assertEquals(0L, netMovement);

        assertEquals(
                -10_000L,
                ledgerEntryRepository
                        .findByAccount_IdOrderByCreatedAtDesc(
                                fixture.source().getId())
                        .getFirst()
                        .getAmountCents()
        );

        assertEquals(
                10_000L,
                ledgerEntryRepository
                        .findByAccount_IdOrderByCreatedAtDesc(
                                fixture.target().getId())
                        .getFirst()
                        .getAmountCents()
        );

        assertEquals(200, get(
                "/transfers/" + transferId,
                fixture.sender().getEmail(),
                TEST_USER_PASSWORD
        ).statusCode());

        assertEquals(404, get(
                "/transfers/" + transferId,
                fixture.recipient().getEmail(),
                TEST_USER_PASSWORD
        ).statusCode());
    }

    @Test
    void insufficientFundsRollsBackTransfer() throws Exception {

        TransferFixture fixture = createTransferFixture(
                50_000, 30_000);

        String key = UUID.randomUUID().toString();

        HttpResponse<String> response = postTransfer(
                fixture.source().getId(),
                fixture.target().getId(),
                60_000,
                key,
                fixture.sender().getEmail()
        );

        assertEquals(409, response.statusCode());

        assertNoTransferEffects(
                fixture, key, 50_000, 30_000);
    }

    @Test
    void destinationOverflowRollsBackDebitAndTransfer()
                throws Exception {

        TransferFixture fixture = createTransferFixture(
                50_000, Long.MAX_VALUE);

        String key = UUID.randomUUID().toString();

        HttpResponse<String> response = postTransfer(
                fixture.source().getId(),
                fixture.target().getId(),
                1,
                key,
                fixture.sender().getEmail()
        );

        assertEquals(409, response.statusCode());

        assertNoTransferEffects(
                fixture, key, 50_000, Long.MAX_VALUE);
    }

    @Test
    void userCannotTransferFromAnotherUsersAccount()
                throws Exception {

        TransferFixture fixture = createTransferFixture(
                50_000, 30_000);

        String key = UUID.randomUUID().toString();

        HttpResponse<String> response = postTransfer(
                fixture.source().getId(),
                fixture.target().getId(),
                10_000,
                key,
                fixture.recipient().getEmail()
        );

        assertEquals(404, response.statusCode());

        assertNoTransferEffects(
                fixture, key, 50_000, 30_000);
    }

    @Test
    void negativeTransferAmountReturns400() throws Exception {

        TransferFixture fixture = createTransferFixture(
                50_000, 30_000);

        String key = UUID.randomUUID().toString();

        HttpResponse<String> response = postTransfer(
                fixture.source().getId(),
                fixture.target().getId(),
                -100,
                key,
                fixture.sender().getEmail()
        );

        assertEquals(400, response.statusCode());

        assertNoTransferEffects(
                fixture, key, 50_000, 30_000);
    }

    @Test
    void missingIdempotencyKeyReturns400() throws Exception {

        TransferFixture fixture = createTransferFixture(
                50_000, 30_000);

        HttpResponse<String> response = postTransfer(
                fixture.source().getId(),
                fixture.target().getId(),
                10_000,
                null,
                fixture.sender().getEmail()
        );

        assertEquals(400, response.statusCode());

        assertEquals(50_000L, balance(fixture.source().getId()));
        assertEquals(30_000L, balance(fixture.target().getId()));
    }

    @Test
    void unauthenticatedTransferReturns401() throws Exception {

        TransferFixture fixture = createTransferFixture(
                50_000, 30_000);

        String key = UUID.randomUUID().toString();

        HttpResponse<String> response = postTransfer(
                fixture.source().getId(),
                fixture.target().getId(),
                10_000,
                key,
                null
        );

        assertEquals(401, response.statusCode());

        assertNoTransferEffects(
                fixture, key, 50_000, 30_000);
    }

    @Test
    void duplicateKeyDoesNotExecuteSecondTransfer()
                throws Exception {

        TransferFixture fixture = createTransferFixture(
                50_000, 30_000);

        String key = UUID.randomUUID().toString();

        HttpResponse<String> first = postTransfer(
                fixture.source().getId(),
                fixture.target().getId(),
                10_000,
                key,
                fixture.sender().getEmail()
        );

        HttpResponse<String> second = postTransfer(
                fixture.source().getId(),
                fixture.target().getId(),
                10_000,
                key,
                fixture.sender().getEmail()
        );

        assertEquals(201, first.statusCode());
        assertEquals(200, second.statusCode());

        assertEquals(40_000L, balance(fixture.source().getId()));
        assertEquals(40_000L, balance(fixture.target().getId()));

        String id = JsonPath.read(first.body(), "$.id");

        assertEquals(
                2,
                ledgerEntryRepository
                        .findByTransfer_Id(UUID.fromString(id))
                        .size()
        );

        Map<String, Object> firstBody =
                JsonPath.parse(first.body()).read("$");

        Map<String, Object> secondBody =
                JsonPath.parse(second.body()).read("$");

        assertEquals(firstBody, secondBody);
    }

    @Test
        void concurrentWithdrawalsCannotOverspend()
                throws Exception {

        TransferFixture fixture = createTransferFixture(
                10_000, 0
        );

        int requestCount = 20;
        long amountCents = 1_000;

        List<Callable<HttpResponse<String>>> requests =
                new ArrayList<>();

        for (int i = 0; i < requestCount; i++) {

                String key = UUID.randomUUID().toString();

                requests.add(() -> postTransfer(
                        fixture.source().getId(),
                        fixture.target().getId(),
                        amountCents,
                        key,
                        fixture.sender().getEmail()
                ));
        }

        BatchResult batch = runConcurrently(requests, 10);

        reportBatch("Concurrent withdrawals", batch);

        assertEquals(10L, countStatus(batch, 201));
        assertEquals(10L, countStatus(batch, 409));

        assertEquals(
                0L,
                balance(fixture.source().getId())
        );

        assertEquals(
                10_000L,
                balance(fixture.target().getId())
        );

        Long storedTransfers = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM banking.transfers
                WHERE source_account_id = ?
                """,
                Long.class,
                fixture.source().getId()
        );

        assertEquals(10L, storedTransfers.longValue());

        assertBalancedCompletedTransfers(batch, amountCents);

        assertAccountReconciled(fixture.source().getId());
        assertAccountReconciled(fixture.target().getId());
    }

    @Test
        void concurrentTransfersToDifferentRecipients()
                throws Exception {

        TransferFixture fixture = createTransferFixture(
                10_000, 0
        );

        BankUser thirdUser = createTestUser();

        Account secondTarget = accountRepository.save(
                new Account(thirdUser, 0)
        );

        long amountCents = 1_000;

        List<Callable<HttpResponse<String>>> requests =
                new ArrayList<>();

        for (int i = 0; i < 20; i++) {

                UUID targetId = i % 2 == 0
                        ? fixture.target().getId()
                        : secondTarget.getId();

                String key = UUID.randomUUID().toString();

                requests.add(() -> postTransfer(
                        fixture.source().getId(),
                        targetId,
                        amountCents,
                        key,
                        fixture.sender().getEmail()
                ));
        }

        BatchResult batch = runConcurrently(requests, 10);

        reportBatch("Multiple recipients", batch);

        assertEquals(10L, countStatus(batch, 201));
        assertEquals(10L, countStatus(batch, 409));

        long sourceBalance =
                balance(fixture.source().getId());

        long firstTargetBalance =
                balance(fixture.target().getId());

        long secondTargetBalance =
                balance(secondTarget.getId());

        assertEquals(0L, sourceBalance);

        assertEquals(
                10_000L,
                sourceBalance
                        + firstTargetBalance
                        + secondTargetBalance
        );

        assertBalancedCompletedTransfers(batch, amountCents);

        assertAccountReconciled(fixture.source().getId());
        assertAccountReconciled(fixture.target().getId());
        assertAccountReconciled(secondTarget.getId());
    }

    @Test
        void oppositeDirectionTransfersCompleteWithoutDeadlock()
                throws Exception {

        TransferFixture fixture = createTransferFixture(
                10_000, 10_000
        );

        long amountCents = 100;

        List<Callable<HttpResponse<String>>> requests =
                new ArrayList<>();

        for (int i = 0; i < 20; i++) {

                String forwardKey = UUID.randomUUID().toString();
                String reverseKey = UUID.randomUUID().toString();

                requests.add(() -> postTransfer(
                        fixture.source().getId(),
                        fixture.target().getId(),
                        amountCents,
                        forwardKey,
                        fixture.sender().getEmail()
                ));

                requests.add(() -> postTransfer(
                        fixture.target().getId(),
                        fixture.source().getId(),
                        amountCents,
                        reverseKey,
                        fixture.recipient().getEmail()
                ));
        }

        BatchResult batch = runConcurrently(requests, 10);

        reportBatch("Opposite-direction transfers", batch);

        assertEquals(40L, countStatus(batch, 201));
        assertEquals(0L, countStatus(batch, 409));

        assertEquals(
                10_000L,
                balance(fixture.source().getId())
        );

        assertEquals(
                10_000L,
                balance(fixture.target().getId())
        );

        assertEquals(
                40,
                ledgerEntryRepository
                        .findByAccount_IdOrderByCreatedAtDesc(
                                fixture.source().getId())
                        .size()
        );

        assertEquals(
                40,
                ledgerEntryRepository
                        .findByAccount_IdOrderByCreatedAtDesc(
                                fixture.target().getId())
                        .size()
        );

        assertBalancedCompletedTransfers(batch, amountCents);

        assertAccountReconciled(fixture.source().getId());
        assertAccountReconciled(fixture.target().getId());
    }

    @Test
        void sameKeyWithDifferentAmountReturns409()
                throws Exception {

        TransferFixture fixture = createTransferFixture(
                50_000, 30_000);

        String key = UUID.randomUUID().toString();

        HttpResponse<String> first = postTransfer(
                fixture.source().getId(),
                fixture.target().getId(),
                10_000,
                key,
                fixture.sender().getEmail()
        );

        HttpResponse<String> second = postTransfer(
                fixture.source().getId(),
                fixture.target().getId(),
                20_000,
                key,
                fixture.sender().getEmail()
        );

        assertEquals(201, first.statusCode());
        assertEquals(409, second.statusCode());

        assertEquals(40_000L, balance(fixture.source().getId()));
        assertEquals(40_000L, balance(fixture.target().getId()));

        String id = JsonPath.read(first.body(), "$.id");

        assertEquals(
                2,
                ledgerEntryRepository
                        .findByTransfer_Id(UUID.fromString(id))
                        .size()
        );
    }

    @Test
        void concurrentIdenticalRequestsCommitOnlyOneTransfer()
                throws Exception {

        TransferFixture fixture = createTransferFixture(
                50_000, 30_000);

        String key = UUID.randomUUID().toString();

        List<Callable<HttpResponse<String>>> requests =
                new ArrayList<>();

        for (int i = 0; i < 20; i++) {

                requests.add(() -> postTransfer(
                        fixture.source().getId(),
                        fixture.target().getId(),
                        10_000,
                        key,
                        fixture.sender().getEmail()
                ));
        }

        BatchResult batch = runConcurrently(requests, 10);

        reportBatch("Concurrent idempotent requests", batch);

        assertEquals(1L, countStatus(batch, 201));
        assertEquals(19L, countStatus(batch, 200));

        String originalId = JsonPath.read(
                batch.responses().getFirst().body(),
                "$.id"
        );

        for (HttpResponse<String> response : batch.responses()) {

                String returnedId = JsonPath.read(
                        response.body(),
                        "$.id"
                );

                assertEquals(originalId, returnedId);
        }

        assertEquals(40_000L, balance(fixture.source().getId()));
        assertEquals(40_000L, balance(fixture.target().getId()));

        assertEquals(
                2,
                ledgerEntryRepository
                        .findByTransfer_Id(UUID.fromString(originalId))
                        .size()
        );

        Long storedTransfers = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM banking.transfers
                WHERE requested_by = ?
                AND idempotency_key = ?
                """,
                Long.class,
                fixture.sender().getId(),
                key
        );

        assertEquals(1L, storedTransfers.longValue());

        assertAccountReconciled(fixture.source().getId());
        assertAccountReconciled(fixture.target().getId());
    }

    @Test
        void concurrentConflictingRequestsWithSameKey()
                throws Exception {

        BankUser sender = createTestUser();
        BankUser recipient = createTestUser();

        Account sourceA = accountRepository.save(
                new Account(sender, 10_000)
        );

        Account sourceB = accountRepository.save(
                new Account(sender, 10_000)
        );

        Account targetA = accountRepository.save(
                new Account(recipient, 0)
        );

        Account targetB = accountRepository.save(
                new Account(recipient, 0)
        );

        String key = UUID.randomUUID().toString();

        List<Callable<HttpResponse<String>>> requests =
                List.of(

                        () -> postTransfer(
                                sourceA.getId(),
                                targetA.getId(),
                                1_000,
                                key,
                                sender.getEmail()
                        ),

                        () -> postTransfer(
                                sourceB.getId(),
                                targetB.getId(),
                                1_000,
                                key,
                                sender.getEmail()
                        )
                );

        BatchResult batch = runConcurrently(requests, 2);

        reportBatch("Conflicting idempotency keys", batch);

        assertEquals(1L, countStatus(batch, 201));
        assertEquals(1L, countStatus(batch, 409));

        assertEquals(
                19_000L,
                balance(sourceA.getId())
                        + balance(sourceB.getId())
        );

        assertEquals(
                1_000L,
                balance(targetA.getId())
                        + balance(targetB.getId())
        );

        assertBalancedCompletedTransfers(batch, 1_000);

        assertAccountReconciled(sourceA.getId());
        assertAccountReconciled(sourceB.getId());
        assertAccountReconciled(targetA.getId());
        assertAccountReconciled(targetB.getId());
    }

    @Test
        void idempotencyKeysAreScopedToUsers()
                throws Exception {

        TransferFixture fixture = createTransferFixture(
                50_000, 30_000);

        String key = UUID.randomUUID().toString();

        HttpResponse<String> first = postTransfer(
                fixture.source().getId(),
                fixture.target().getId(),
                10_000,
                key,
                fixture.sender().getEmail()
        );

        HttpResponse<String> second = postTransfer(
                fixture.target().getId(),
                fixture.source().getId(),
                10_000,
                key,
                fixture.recipient().getEmail()
        );

        assertEquals(201, first.statusCode());
        assertEquals(201, second.statusCode());

        String firstId = JsonPath.read(first.body(), "$.id");
        String secondId = JsonPath.read(second.body(), "$.id");

        assertNotEquals(firstId, secondId);

        assertEquals(50_000L, balance(fixture.source().getId()));
        assertEquals(30_000L, balance(fixture.target().getId()));

        assertAccountReconciled(fixture.source().getId());
        assertAccountReconciled(fixture.target().getId());
    }

    @Test
        void accountHistoryReturnsDebitAndCreditEntries()
                throws Exception {

        TransferFixture fixture = createTransferFixture(
                50_000, 30_000);

        HttpResponse<String> transfer = postTransfer(
                fixture.source().getId(),
                fixture.target().getId(),
                10_000,
                UUID.randomUUID().toString(),
                fixture.sender().getEmail()
        );

        assertEquals(201, transfer.statusCode());

        String transferId = JsonPath.read(
                transfer.body(), "$.id");

        HttpResponse<String> senderHistory = get(
                "/accounts/" + fixture.source().getId()
                        + "/transactions",
                fixture.sender().getEmail(),
                TEST_USER_PASSWORD
        );

        HttpResponse<String> recipientHistory = get(
                "/accounts/" + fixture.target().getId()
                        + "/transactions",
                fixture.recipient().getEmail(),
                TEST_USER_PASSWORD
        );

        assertEquals(200, senderHistory.statusCode());
        assertEquals(200, recipientHistory.statusCode());

        List<Map<String, Object>> senderEntries =
                JsonPath.parse(senderHistory.body()).read("$");

        List<Map<String, Object>> recipientEntries =
                JsonPath.parse(recipientHistory.body()).read("$");

        assertEquals(1, senderEntries.size());
        assertEquals(1, recipientEntries.size());

        assertEquals(
                transferId,
                senderEntries.getFirst().get("transferId")
        );

        assertEquals(
                transferId,
                recipientEntries.getFirst().get("transferId")
        );

        assertEquals(
                -10_000L,
                ((Number) senderEntries.getFirst()
                        .get("amountCents")).longValue()
        );

        assertEquals(
                10_000L,
                ((Number) recipientEntries.getFirst()
                        .get("amountCents")).longValue()
        );
    }

    @Test
        void userCannotReadAnotherUsersTransactionHistory()
                throws Exception {

        TransferFixture fixture = createTransferFixture(
                50_000, 30_000);

        HttpResponse<String> response = get(
                "/accounts/" + fixture.source().getId()
                        + "/transactions",
                fixture.recipient().getEmail(),
                TEST_USER_PASSWORD
        );

        assertEquals(404, response.statusCode());
    }

    @Test
        void accountWithoutTransfersReturnsEmptyHistory()
                throws Exception {

        TransferFixture fixture = createTransferFixture(
                50_000, 30_000);

        HttpResponse<String> response = get(
                "/accounts/" + fixture.source().getId()
                        + "/transactions",
                fixture.sender().getEmail(),
                TEST_USER_PASSWORD
        );

        assertEquals(200, response.statusCode());

        List<?> entries =
                JsonPath.parse(response.body()).read("$");

        assertTrue(entries.isEmpty());
    }
}