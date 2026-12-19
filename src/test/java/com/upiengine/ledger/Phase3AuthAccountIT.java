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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

@AutoConfigureMockMvc
@ActiveProfiles({"test", "dev"})
class Phase3AuthAccountIT extends PostgresIntegrationTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;

    @BeforeEach
    void clean() {
        jdbc.sql("DELETE FROM ledger.outbox_events").update();
        jdbc.sql("DELETE FROM ledger.refunds").update();
        jdbc.sql("DELETE FROM ledger.transaction_status_history").update();
        jdbc.sql("DELETE FROM ledger.payment_requests").update();
        executeAsSuperuser("DELETE FROM ledger.transactions");
        jdbc.sql("DELETE FROM ledger.idempotency_records").update();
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
        jdbc.sql("DELETE FROM ledger.accounts a WHERE NOT EXISTS (SELECT 1 FROM ledger.ledger_accounts la WHERE la.account_id = a.id)").update();
        jdbc.sql("DELETE FROM ledger.refresh_tokens").update();
        jdbc.sql("DELETE FROM ledger.user_roles").update();
        jdbc.sql("DELETE FROM ledger.users u WHERE NOT EXISTS (SELECT 1 FROM ledger.accounts a WHERE a.user_id = u.id)").update();
    }

    @Test
    void registerLoginRefreshLogoutAndMeFlow() throws Exception {
        MvcResult reg = postJson("/api/v1/auth/register", Map.of("email", "Alice@Example.com", "password", "password-123"), null, 201);
        Map body = read(reg);
        assertThat(body.get("accessToken")).asString().isNotBlank();
        assertThat(body.get("refreshToken")).asString().isNotBlank();
        Map user = (Map) body.get("user");
        assertThat(user.get("email")).isEqualTo("alice@example.com");
        assertThat((List<String>) (List<?>) user.get("roles")).containsExactly("ROLE_USER");

        MvcResult login = postJson("/api/v1/auth/login", Map.of("email", "alice@example.com", "password", "password-123"), null, 200);
        String refresh = (String) read(login).get("refreshToken");

        MvcResult refreshed = postJson("/api/v1/auth/refresh", Map.of("refreshToken", refresh), null, 200);
        assertThat(read(refreshed).get("refreshToken")).isNotEqualTo(refresh);

        // old refresh token reuse should revoke family
        MvcResult reuse = postJson("/api/v1/auth/refresh", Map.of("refreshToken", refresh), null, 401);
        assertThat(read(reuse).get("code")).isEqualTo("TOKEN_REUSED");

        String newRefresh = (String) read(refreshed).get("refreshToken");
        postJson("/api/v1/auth/refresh", Map.of("refreshToken", newRefresh), null, 401);

        // login again then logout
        MvcResult login2 = postJson("/api/v1/auth/login", Map.of("email", "alice@example.com", "password", "password-123"), null, 200);
        String refresh2 = (String) read(login2).get("refreshToken");
        postJson("/api/v1/auth/logout", Map.of("refreshToken", refresh2), null, 204);
        postJson("/api/v1/auth/refresh", Map.of("refreshToken", refresh2), null, 401);

        // /users/me
        String access = (String) read(login2).get("accessToken");
        MvcResult me = getJson("/api/v1/users/me", access, 200);
        assertThat(read(me).get("email")).isEqualTo("alice@example.com");
    }

    @Test
    void loginErrorsAreIdenticalForUnknownUserAndWrongPassword() throws Exception {
        postJson("/api/v1/auth/register", Map.of("email", "bob@example.com", "password", "password-123"), null, 201);

        MvcResult wrongPw = postJson("/api/v1/auth/login", Map.of("email", "bob@example.com", "password", "bad-pass-999"), null, 401);
        MvcResult unknown = postJson("/api/v1/auth/login", Map.of("email", "nobody@example.com", "password", "bad-pass-999"), null, 401);

        Map a = read(wrongPw);
        Map b = read(unknown);
        assertThat(a.get("code")).isEqualTo("INVALID_CREDENTIALS");
        assertThat(b.get("code")).isEqualTo("INVALID_CREDENTIALS");
        assertThat(a.get("message")).isEqualTo(b.get("message"));
    }

    @Test
    void lockoutAfterRepeatedFailures() throws Exception {
        postJson("/api/v1/auth/register", Map.of("email", "lock@example.com", "password", "password-123"), null, 201);
        for (int i = 0; i < 4; i++) {
            MvcResult bad = postJson("/api/v1/auth/login", Map.of("email", "lock@example.com", "password", "bad-pass-" + i), null, 401);
            assertThat(read(bad).get("code")).isEqualTo("INVALID_CREDENTIALS");
        }
        MvcResult fifth = postJson("/api/v1/auth/login", Map.of("email", "lock@example.com", "password", "bad-pass-final"), null, 423);
        assertThat(read(fifth).get("code")).isEqualTo("ACCOUNT_LOCKED");

        MvcResult locked = postJson("/api/v1/auth/login", Map.of("email", "lock@example.com", "password", "password-123"), null, 423);
        assertThat(read(locked).get("code")).isEqualTo("ACCOUNT_LOCKED");
    }

    @Test
    void concurrentRefreshAllowsOnlyOneSuccess() throws Exception {
        postJson("/api/v1/auth/register", Map.of("email", "race@example.com", "password", "password-123"), null, 201);
        MvcResult login = postJson("/api/v1/auth/login", Map.of("email", "race@example.com", "password", "password-123"), null, 200);
        String refresh = (String) read(login).get("refreshToken");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> task = () -> {
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            return mockMvc.perform(post("/api/v1/auth/refresh")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("refreshToken", refresh))))
                    .andReturn().getResponse().getStatus();
        };
        Future<Integer> f1 = pool.submit(task);
        Future<Integer> f2 = pool.submit(task);
        ready.await(5, TimeUnit.SECONDS);
        start.countDown();
        int s1 = f1.get(10, TimeUnit.SECONDS);
        int s2 = f2.get(10, TimeUnit.SECONDS);
        pool.shutdownNow();

        List<Integer> statuses = List.of(s1, s2);
        assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == 401).count()).isEqualTo(1);

        // family must be revoked - even a legitimately issued token from winner would be in same family? winner got new token in same family.
        // The losing request detected reuse and revoked the family; so the winner's rotated token is also revoked.
        // We don't know winner token here; verify by logging in again and confirming old family can't be used by trying refresh with original (already done) and by checking DB family revoked.
        Long revokedFamilies = jdbc.sql("SELECT COUNT(*) FROM ledger.refresh_tokens WHERE reuse_detected_at IS NOT NULL").query(Long.class).single();
        assertThat(revokedFamilies).isGreaterThanOrEqualTo(1);
    }

    @Test
    void accountOwnershipAndVpaResolution() throws Exception {
        String tokenA = registerAndLogin("owner@example.com");
        String tokenB = registerAndLogin("other@example.com");

        MvcResult created = postJson("/api/v1/accounts", Map.of("accountType", "CUSTOMER", "currency", "INR"), tokenA, 201);
        Map acc = read(created);
        String accountId = (String) acc.get("id");
        assertThat(acc.get("currency")).isEqualTo("INR");
        assertThat(acc).doesNotContainKey("balance");

        // other user cannot see account
        getJson("/api/v1/accounts/" + accountId, tokenB, 404);

        // create VPA
        MvcResult vpa = postJson("/api/v1/accounts/" + accountId + "/vpas", Map.of("handle", "Alice.Pay@SIM"), tokenA, 201);
        assertThat(read(vpa).get("handle")).isEqualTo("alice.pay@sim");

        // duplicate case-insensitive
        postJson("/api/v1/accounts/" + accountId + "/vpas", Map.of("handle", "ALICE.PAY@sim"), tokenA, 409);

        // other user cannot list VPAs for owner's account
        getJson("/api/v1/accounts/" + accountId + "/vpas", tokenB, 404);

        // resolve returns masked handle and no accountId
        MvcResult resolved = getJson("/api/v1/vpas/alice.pay@sim", tokenB, 200);
        Map r = read(resolved);
        assertThat(r.get("handle")).isEqualTo("al***@sim");
        assertThat(r.get("accountId")).isNull();
    }

    @Test
    void rejectsAdminSelfRegistrationAndBadVpa() throws Exception {
        MvcResult reg = postJson("/api/v1/auth/register",
                Map.of("email", "x@example.com", "password", "password-123", "role", "ADMIN"), null, 201);
        Map user = (Map) read(reg).get("user");
        assertThat((List<String>) (List<?>) user.get("roles")).containsExactly("ROLE_USER");

        String token = (String) read(reg).get("accessToken");
        MvcResult created = postJson("/api/v1/accounts", Map.of("accountType", "CUSTOMER", "currency", "INR"), token, 201);
        String accountId = (String) read(created).get("id");

        postJson("/api/v1/accounts/" + accountId + "/vpas", Map.of("handle", "bad handle"), token, 400);

        // cannot create SYSTEM/ADMIN account types
        MvcResult adminType = mockMvc.perform(post("/api/v1/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer " + token)
                        .content(json.writeValueAsString(Map.of("accountType", "ADMIN", "currency", "INR"))))
                .andReturn();
        assertThat(adminType.getResponse().getStatus()).isBetween(400, 499);
    }

    @Test
    void openApiIsExposed() throws Exception {
        MvcResult res = mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn();
        String body = res.getResponse().getContentAsString();
        assertThat(body).contains("/api/v1/auth/login");
        assertThat(body).contains("bearerAuth");
    }

    @Test
    void noSecretsInErrorResponses() throws Exception {
        postJson("/api/v1/auth/register", Map.of("email", "secret@example.com", "password", "password-123"), null, 201);
        MvcResult badLogin = postJson("/api/v1/auth/login", Map.of("email", "secret@example.com", "password", "wrong-password-999"), null, 401);
        String body = badLogin.getResponse().getContentAsString();
        assertThat(body).doesNotContain("wrong-password-999");
        assertThat(body).doesNotContain("passwordHash");
        assertThat(body).doesNotContain("argon2");
        assertThat(body).doesNotContain("test-secret");
    }

    private String registerAndLogin(String email) throws Exception {
        postJson("/api/v1/auth/register", Map.of("email", email, "password", "password-123"), null, 201);
        MvcResult login = postJson("/api/v1/auth/login", Map.of("email", email, "password", "password-123"), null, 200);
        return (String) read(login).get("accessToken");
    }

    private MvcResult postJson(String path, Map<String, Object> body, String token, int expectedStatus) throws Exception {
        var req = post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        if (token != null) req.header("Authorization", "Bearer " + token);
        return mockMvc.perform(req).andExpect(status().is(expectedStatus)).andReturn();
    }

    private MvcResult getJson(String path, String token, int expectedStatus) throws Exception {
        var req = get(path);
        if (token != null) req.header("Authorization", "Bearer " + token);
        return mockMvc.perform(req).andExpect(status().is(expectedStatus)).andReturn();
    }

    @Test
    void accountsTableHasNoBalanceColumnAndRegistrationCreatesOnlyUserRole() throws Exception {
        Long balanceColumns = jdbc.sql("""
                SELECT COUNT(*) FROM information_schema.columns
                WHERE table_schema='ledger' AND table_name='accounts' AND column_name='balance'
                """).query(Long.class).single();
        assertThat(balanceColumns).isZero();

        postJson("/api/v1/auth/register", Map.of("email", "rolecheck@example.com", "password", "password-123"), null, 201);
        List<String> roles = jdbc.sql("""
                SELECT r.name FROM ledger.roles r
                JOIN ledger.user_roles ur ON ur.role_id=r.id
                JOIN ledger.users u ON u.id=ur.user_id
                WHERE u.email='rolecheck@example.com'
                ORDER BY r.name
                """).query(String.class).list();
        assertThat(roles).containsExactly("ROLE_USER");
    }

    private Map read(MvcResult result) throws Exception {
        String content = result.getResponse().getContentAsString();
        if (content == null || content.isBlank()) return Map.of();
        return json.readValue(content, Map.class);
    }
}
