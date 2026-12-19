package com.upiengine.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.upiengine.ledger.support.PostgresIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

@AutoConfigureMockMvc
class Phase45LedgerPaymentIT extends PostgresIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;

    @BeforeEach
    void clean() {
        // journal_lines/journal_entries are immutable by DB trigger (ledger guarantee).
        jdbc.sql("DELETE FROM ledger.outbox_events").update();
        jdbc.sql("DELETE FROM ledger.refunds").update();
        jdbc.sql("DELETE FROM ledger.transaction_status_history").update();
        jdbc.sql("DELETE FROM ledger.payment_requests").update();
        executeAsSuperuser("DELETE FROM ledger.transactions");
        jdbc.sql("DELETE FROM ledger.idempotency_records").update();
        // balances/ledger_accounts may be referenced by immutable journal lines; delete only unreferenced.
        jdbc.sql("""
                DELETE FROM ledger.account_balances
                WHERE ledger_account_id IN (
                    SELECT la.id FROM ledger.ledger_accounts la
                    WHERE la.code NOT IN ('SYSTEM_CASH','SUSPENSE','MERCHANT_CLEARING')
                      AND NOT EXISTS (SELECT 1 FROM ledger.journal_lines jl WHERE jl.ledger_account_id = la.id)
                )
                """).update();
        jdbc.sql("""
                DELETE FROM ledger.ledger_accounts
                WHERE code NOT IN ('SYSTEM_CASH','SUSPENSE','MERCHANT_CLEARING')
                  AND NOT EXISTS (SELECT 1 FROM ledger.journal_lines jl WHERE jl.ledger_account_id = ledger.ledger_accounts.id)
                """).update();
        jdbc.sql("DELETE FROM ledger.vpas").update();
        jdbc.sql("""
                DELETE FROM ledger.accounts a
                WHERE NOT EXISTS (SELECT 1 FROM ledger.ledger_accounts la WHERE la.account_id = a.id)
                """).update();
        jdbc.sql("DELETE FROM ledger.refresh_tokens").update();
        jdbc.sql("DELETE FROM ledger.user_roles").update();
        jdbc.sql("""
                DELETE FROM ledger.users u
                WHERE NOT EXISTS (SELECT 1 FROM ledger.accounts a WHERE a.user_id = u.id)
                """).update();
    }

    @Test
    void transferHappyPathAndBalanceProjection() throws Exception {
        UserCtx rahul = register("rahul@example.com");
        UserCtx priya = register("priya@example.com");
        String rahulAccount = createAccount(rahul, "CUSTOMER");
        String priyaAccount = createAccount(priya, "CUSTOMER");
        createVpa(rahul, rahulAccount, "rahul@sim");
        createVpa(priya, priyaAccount, "priya@sim");

        fund(rahul, rahulAccount, 100000, "fund-1"); // ₹1000.00
        assertBalance(rahul, rahulAccount, 100000);

        MvcResult tx = postJson("/api/v1/payments/transfer",
                Map.of("fromAccountId", rahulAccount, "toVpa", "priya@sim", "amountPaise", 25000),
                rahul.access, "idem-transfer-1", 201);
        Map body = read(tx);
        assertThat(body.get("status")).isEqualTo("SUCCESS");
        assertThat(((Number) body.get("amountPaise")).longValue()).isEqualTo(25000L);

        assertBalance(rahul, rahulAccount, 75000);
        assertBalance(priya, priyaAccount, 25000);

        // ledger invariant: every journal balanced
        List<Map<String, Object>> unbalanced = jdbc.sql("""
                SELECT j.id FROM ledger.journal_entries j
                JOIN ledger.journal_lines l ON l.journal_entry_id=j.id
                GROUP BY j.id
                HAVING SUM(CASE WHEN l.direction='DEBIT' THEN l.amount_paise ELSE -l.amount_paise END) <> 0
                """).query((rs, n) -> Map.<String,Object>of("id", rs.getObject("id"))).list();
        assertThat(unbalanced).isEmpty();
    }

    @Test
    void concurrentOverspendAllowsOnlyOneSuccess() throws Exception {
        UserCtx payer = register("payer@example.com");
        UserCtx a = register("a@example.com");
        UserCtx b = register("b@example.com");
        String payerAcc = createAccount(payer, "CUSTOMER");
        String aAcc = createAccount(a, "CUSTOMER");
        String bAcc = createAccount(b, "CUSTOMER");
        createVpa(payer, payerAcc, "payer@sim");
        createVpa(a, aAcc, "alice@sim");
        createVpa(b, bAcc, "bob@sim");
        fund(payer, payerAcc, 100000, "fund-overspend");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<MvcResult> t800 = () -> {
            ready.countDown(); start.await(5, TimeUnit.SECONDS);
            return postJsonNoAssert("/api/v1/payments/transfer",
                    Map.of("fromAccountId", payerAcc, "toVpa", "alice@sim", "amountPaise", 80000),
                    payer.access, "idem-800");
        };
        Callable<MvcResult> t700 = () -> {
            ready.countDown(); start.await(5, TimeUnit.SECONDS);
            return postJsonNoAssert("/api/v1/payments/transfer",
                    Map.of("fromAccountId", payerAcc, "toVpa", "bob@sim", "amountPaise", 70000),
                    payer.access, "idem-700");
        };
        Future<MvcResult> f1 = pool.submit(t800);
        Future<MvcResult> f2 = pool.submit(t700);
        ready.await(5, TimeUnit.SECONDS);
        start.countDown();
        MvcResult r1 = f1.get(20, TimeUnit.SECONDS);
        MvcResult r2 = f2.get(20, TimeUnit.SECONDS);
        pool.shutdownNow();

        List<MvcResult> results = List.of(r1, r2);
        long success = results.stream().filter(r -> r.getResponse().getStatus() == 201)
                .filter(r -> readQuiet(r).get("status").equals("SUCCESS")).count();
        long failed = results.stream().filter(r -> r.getResponse().getStatus() == 201)
                .filter(r -> readQuiet(r).get("status").equals("FAILED")).count();

        assertThat(success).isEqualTo(1);
        assertThat(failed).isEqualTo(1);

        // final balance must be 20000 or 30000
        long finalBalance = getBalance(payer, payerAcc);
        assertThat(finalBalance).isIn(20000L, 30000L);

        // reconciliation must have no mismatches
        assertNoReconciliationMismatches();
    }

    @Test
    void duplicateIdempotencyKeyReturnsSameResponse() throws Exception {
        UserCtx payer = register("dup@example.com");
        UserCtx payee = register("duppayee@example.com");
        String payerAcc = createAccount(payer, "CUSTOMER");
        String payeeAcc = createAccount(payee, "CUSTOMER");
        createVpa(payer, payerAcc, "dup@sim");
        createVpa(payee, payeeAcc, "duppayee@sim");
        fund(payer, payerAcc, 50000, "fund-dup");

        MvcResult r1 = postJson("/api/v1/payments/transfer",
                Map.of("fromAccountId", payerAcc, "toVpa", "duppayee@sim", "amountPaise", 10000),
                payer.access, "same-key", 201);
        MvcResult r2 = postJson("/api/v1/payments/transfer",
                Map.of("fromAccountId", payerAcc, "toVpa", "duppayee@sim", "amountPaise", 10000),
                payer.access, "same-key", 201);

        Map b1 = read(r1);
        Map b2 = read(r2);
        assertThat(b2.get("id")).isEqualTo(b1.get("id"));
        assertBalance(payer, payerAcc, 40000);
        assertBalance(payee, payeeAcc, 10000);
    }

    @Test
    void concurrentDuplicateRequestsDoNotDoubleSpend() throws Exception {
        UserCtx payer = register("cdup@example.com");
        UserCtx payee = register("cduppayee@example.com");
        String payerAcc = createAccount(payer, "CUSTOMER");
        String payeeAcc = createAccount(payee, "CUSTOMER");
        createVpa(payer, payerAcc, "cdup@sim");
        createVpa(payee, payeeAcc, "cduppayee@sim");
        fund(payer, payerAcc, 50000, "fund-cdup");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<MvcResult> call = () -> {
            ready.countDown(); start.await(5, TimeUnit.SECONDS);
            return postJsonNoAssert("/api/v1/payments/transfer",
                    Map.of("fromAccountId", payerAcc, "toVpa", "cduppayee@sim", "amountPaise", 10000),
                    payer.access, "concurrent-same-key");
        };
        Future<MvcResult> f1 = pool.submit(call);
        Future<MvcResult> f2 = pool.submit(call);
        ready.await(5, TimeUnit.SECONDS);
        start.countDown();
        MvcResult r1 = f1.get(20, TimeUnit.SECONDS);
        MvcResult r2 = f2.get(20, TimeUnit.SECONDS);
        pool.shutdownNow();

        // At least one should be the successful response; the other may be same response or conflict "in progress".
        List<Integer> statuses = List.of(r1.getResponse().getStatus(), r2.getResponse().getStatus());
        assertThat(statuses).allMatch(s -> s == 201 || s == 409);
        assertThat(statuses).contains(201);

        assertBalance(payer, payerAcc, 40000);
        assertBalance(payee, payeeAcc, 10000);
        assertNoReconciliationMismatches();
    }

    @Test
    void concurrentRefundsCannotExceedOriginalAmount() throws Exception {
        UserCtx payer = register("rpayer@example.com");
        UserCtx merchant = register("merchant@example.com");
        String payerAcc = createAccount(payer, "CUSTOMER");
        String merchAcc = createAccount(merchant, "MERCHANT");
        createVpa(payer, payerAcc, "rpayer@sim");
        createVpa(merchant, merchAcc, "shop@sim");
        fund(payer, payerAcc, 100000, "fund-refund");
        // Extra merchant funds ensure balance alone does not block over-refund; cap must.
        fund(merchant, merchAcc, 50000, "fund-merchant-extra");

        MvcResult pay = postJson("/api/v1/payments/merchant",
                Map.of("fromAccountId", payerAcc, "toVpa", "shop@sim", "amountPaise", 100000),
                payer.access, "pay-1", 201);
        String originalTxnId = (String) read(pay).get("id");
        assertThat(read(pay).get("status")).isEqualTo("SUCCESS");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<MvcResult> r800 = () -> {
            ready.countDown(); start.await(5, TimeUnit.SECONDS);
            return postJsonNoAssert("/api/v1/payments/refunds",
                    Map.of("originalTransactionId", originalTxnId, "amountPaise", 80000),
                    merchant.access, "refund-800");
        };
        Callable<MvcResult> r700 = () -> {
            ready.countDown(); start.await(5, TimeUnit.SECONDS);
            return postJsonNoAssert("/api/v1/payments/refunds",
                    Map.of("originalTransactionId", originalTxnId, "amountPaise", 70000),
                    merchant.access, "refund-700");
        };
        Future<MvcResult> f1 = pool.submit(r800);
        Future<MvcResult> f2 = pool.submit(r700);
        ready.await(5, TimeUnit.SECONDS);
        start.countDown();
        MvcResult rr1 = f1.get(20, TimeUnit.SECONDS);
        MvcResult rr2 = f2.get(20, TimeUnit.SECONDS);
        pool.shutdownNow();

        List<MvcResult> results = List.of(rr1, rr2);
        long success = results.stream().filter(r -> r.getResponse().getStatus() == 201)
                .filter(r -> "SUCCESS".equals(readQuiet(r).get("status"))).count();
        long failed = results.stream().filter(r -> r.getResponse().getStatus() == 201)
                .filter(r -> "FAILED".equals(readQuiet(r).get("status"))).count();

        assertThat(success).isEqualTo(1);
        // the other may be FAILED business response (201 with FAILED status) or 409 depending on timing
        long total = success + failed + results.stream().filter(r -> r.getResponse().getStatus() == 409).count();
        assertThat(total).isEqualTo(2);

        // payer should have received only one refund
        long payerBalance = getBalance(payer, payerAcc);
        assertThat(payerBalance).isIn(70000L, 80000L);
        // merchant started with 150000 after funding+payment and refunded only one amount
        long merchBalance = getBalance(merchant, merchAcc);
        assertThat(merchBalance).isIn(70000L, 80000L);
        assertNoReconciliationMismatches();
    }

    @Test
    void reconciliationDetectsManualCorruption() throws Exception {
        UserCtx user = register("corrupt@example.com");
        String acc = createAccount(user, "CUSTOMER");
        createVpa(user, acc, "corrupt@sim");
        fund(user, acc, 10000, "fund-corrupt");

        // Corrupt projection directly (admin-like DB tamper simulation)
        jdbc.sql("""
                UPDATE ledger.account_balances SET balance = balance + 999
                WHERE ledger_account_id = (SELECT id FROM ledger.ledger_accounts WHERE account_id = :acc)
                """).param("acc", UUID.fromString(acc)).update();

        List<Map<String, Object>> mismatches = jdbc.sql("""
                SELECT b.ledger_account_id, b.balance AS projected_balance,
                       COALESCE(SUM(CASE
                           WHEN a.normal_side = 'CREDIT' AND jl.direction = 'CREDIT' THEN jl.amount_paise
                           WHEN a.normal_side = 'CREDIT' AND jl.direction = 'DEBIT' THEN -jl.amount_paise
                           WHEN a.normal_side = 'DEBIT' AND jl.direction = 'DEBIT' THEN jl.amount_paise
                           WHEN a.normal_side = 'DEBIT' AND jl.direction = 'CREDIT' THEN -jl.amount_paise
                           ELSE 0 END), 0) AS computed_balance
                FROM ledger.account_balances b
                JOIN ledger.ledger_accounts a ON a.id = b.ledger_account_id
                LEFT JOIN ledger.journal_lines jl ON jl.ledger_account_id = b.ledger_account_id
                GROUP BY b.ledger_account_id, b.balance
                HAVING b.balance <> COALESCE(SUM(CASE
                           WHEN a.normal_side = 'CREDIT' AND jl.direction = 'CREDIT' THEN jl.amount_paise
                           WHEN a.normal_side = 'CREDIT' AND jl.direction = 'DEBIT' THEN -jl.amount_paise
                           WHEN a.normal_side = 'DEBIT' AND jl.direction = 'DEBIT' THEN jl.amount_paise
                           WHEN a.normal_side = 'DEBIT' AND jl.direction = 'CREDIT' THEN -jl.amount_paise
                           ELSE 0 END), 0)
                """).query((rs, n) -> Map.<String, Object>of(
                        "ledgerAccountId", rs.getObject("ledger_account_id"),
                        "projected", rs.getLong("projected_balance"),
                        "computed", rs.getLong("computed_balance"))).list();
        assertThat(mismatches).isNotEmpty();
        assertThat(mismatches.get(0).get("projected")).isNotEqualTo(mismatches.get(0).get("computed"));

        // Repair the simulated tamper so immutable-ledger test isolation is preserved.
        jdbc.sql("""
                UPDATE ledger.account_balances SET balance = balance - 999
                WHERE ledger_account_id = (SELECT id FROM ledger.ledger_accounts WHERE account_id = :acc)
                """).param("acc", UUID.fromString(acc)).update();
        assertNoReconciliationMismatches();
    }

    @Test
    void paymentRequestAcceptFlow() throws Exception {
        UserCtx requester = register("req@example.com");
        UserCtx payer = register("payerpr@example.com");
        String reqAcc = createAccount(requester, "CUSTOMER");
        String payerAcc = createAccount(payer, "CUSTOMER");
        createVpa(requester, reqAcc, "req@sim");
        createVpa(payer, payerAcc, "payerpr@sim");
        fund(payer, payerAcc, 50000, "fund-pr");

        MvcResult pr = postJson("/api/v1/payment-requests",
                Map.of("requesterAccountId", reqAcc, "payerVpa", "payerpr@sim", "amountPaise", 15000, "note", "lunch"),
                requester.access, null, 201);
        String prId = (String) read(pr).get("id");

        MvcResult acted = postJson("/api/v1/payment-requests/" + prId + "/action",
                Map.of("accept", true), payer.access, "pr-accept-1", 200);
        assertThat(read(acted).get("status")).isEqualTo("PAID");
        assertBalance(payer, payerAcc, 35000);
        assertBalance(requester, reqAcc, 15000);
    }

    // --- helpers ---

    record UserCtx(String email, String access, UUID userId) {}

    private UserCtx register(String email) throws Exception {
        MvcResult reg = postJson("/api/v1/auth/register", Map.of("email", email, "password", "password-123"), null, null, 201);
        Map body = read(reg);
        Map user = (Map) body.get("user");
        return new UserCtx(email, (String) body.get("accessToken"), UUID.fromString((String) user.get("id")));
    }

    private String createAccount(UserCtx user, String type) throws Exception {
        MvcResult res = postJson("/api/v1/accounts", Map.of("accountType", type, "currency", "INR"), user.access, null, 201);
        return (String) read(res).get("id");
    }

    private void createVpa(UserCtx user, String accountId, String handle) throws Exception {
        postJson("/api/v1/accounts/" + accountId + "/vpas", Map.of("handle", handle), user.access, null, 201);
    }

    private void fund(UserCtx user, String accountId, long amountPaise, String idemKey) throws Exception {
        postJson("/api/v1/payments/fund", Map.of("accountId", accountId, "amountPaise", amountPaise), user.access, idemKey, 201);
    }

    private void assertBalance(UserCtx user, String accountId, long expectedPaise) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/accounts/" + accountId + "/balance")
                .header("Authorization", "Bearer " + user.access))
                .andExpect(status().isOk()).andReturn();
        Map body = read(res);
        assertThat(((Number) body.get("balancePaise")).longValue()).isEqualTo(expectedPaise);
    }

    private long getBalance(UserCtx user, String accountId) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/accounts/" + accountId + "/balance")
                .header("Authorization", "Bearer " + user.access))
                .andExpect(status().isOk()).andReturn();
        return ((Number) read(res).get("balancePaise")).longValue();
    }

    private void assertNoReconciliationMismatches() {
        Long mismatches = jdbc.sql("""
                SELECT COUNT(*) FROM (
                    SELECT b.ledger_account_id
                    FROM ledger.account_balances b
                    JOIN ledger.ledger_accounts a ON a.id = b.ledger_account_id
                    LEFT JOIN ledger.journal_lines jl ON jl.ledger_account_id = b.ledger_account_id
                    GROUP BY b.ledger_account_id, b.balance, a.normal_side
                    HAVING b.balance <> COALESCE(SUM(CASE
                               WHEN a.normal_side = 'CREDIT' AND jl.direction = 'CREDIT' THEN jl.amount_paise
                               WHEN a.normal_side = 'CREDIT' AND jl.direction = 'DEBIT' THEN -jl.amount_paise
                               WHEN a.normal_side = 'DEBIT' AND jl.direction = 'DEBIT' THEN jl.amount_paise
                               WHEN a.normal_side = 'DEBIT' AND jl.direction = 'CREDIT' THEN -jl.amount_paise
                               ELSE 0 END), 0)
                ) t
                """).query(Long.class).single();
        assertThat(mismatches).isZero();
    }

    private MvcResult postJson(String path, Map<String, Object> body, String token, String idemKey, int expectedStatus) throws Exception {
        var req = post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (idemKey != null) req.header("Idempotency-Key", idemKey);
        return mockMvc.perform(req).andExpect(status().is(expectedStatus)).andReturn();
    }

    private MvcResult postJsonNoAssert(String path, Map<String, Object> body, String token, String idemKey) throws Exception {
        var req = post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (idemKey != null) req.header("Idempotency-Key", idemKey);
        return mockMvc.perform(req).andReturn();
    }

    private Map read(MvcResult result) throws Exception {
        String content = result.getResponse().getContentAsString();
        if (content == null || content.isBlank()) return Map.of();
        return json.readValue(content, Map.class);
    }

    private Map readQuiet(MvcResult result) {
        try { return read(result); } catch (Exception e) { return Map.of("_status", result.getResponse().getStatus()); }
    }
}
