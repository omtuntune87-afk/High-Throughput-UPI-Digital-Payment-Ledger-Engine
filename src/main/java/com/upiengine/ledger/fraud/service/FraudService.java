package com.upiengine.ledger.fraud.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.upiengine.ledger.common.error.ApiException;
import com.upiengine.ledger.common.error.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class FraudService {

    public enum Decision { ALLOW, REVIEW, BLOCK }

    public record FraudResult(Decision decision, int score, String category, List<String> reasons) {}

    private final JdbcClient jdbc;
    private final Clock clock;
    private final long maxAmountPaise;
    private final int velocityMaxPerMinute;

    public FraudService(JdbcClient jdbc, Clock clock,
            @Value("${ledger.fraud.max-amount-paise:5000000}") long maxAmountPaise,
            @Value("${ledger.fraud.velocity-max-per-minute:5}") int velocityMaxPerMinute) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.maxAmountPaise = maxAmountPaise;
        this.velocityMaxPerMinute = velocityMaxPerMinute;
    }

    public FraudResult evaluate(UUID userId, long amountPaise) {
        int score = 0;
        List<String> reasons = new ArrayList<>();
        Decision decision = Decision.ALLOW;
        String category = "NONE";

        if (amountPaise > maxAmountPaise) {
            score += 100;
            reasons.add("AMOUNT_EXCEEDS_HARD_LIMIT");
            decision = Decision.BLOCK;
            category = "HARD_LIMIT";
        }

        int recent = countRecentTransactions(userId);
        if (recent >= velocityMaxPerMinute) {
            score += 50;
            reasons.add("VELOCITY_EXCEEDED");
            if (decision != Decision.BLOCK) {
                decision = Decision.REVIEW;
                category = "VELOCITY";
            }
        }

        if (amountPaise > maxAmountPaise / 2 && decision == Decision.ALLOW) {
            score += 20;
            reasons.add("HIGH_AMOUNT");
            decision = Decision.REVIEW;
            category = "AMOUNT";
        }

        if (reasons.isEmpty()) {
            reasons.add("CLEAN");
        }
        return new FraudResult(decision, score, category, reasons);
    }

    public void recordAlert(UUID transactionId, UUID userId, FraudResult result) {
        String reasonsJson = toJsonArray(result.reasons());
        jdbc.sql("""
                INSERT INTO ledger.fraud_alerts (id,transaction_id,user_id,score,category,decision,reasons,review_status,created_at)
                VALUES (:id,:tx,:user,:score,:category,:decision,CAST(:reasons AS jsonb),'OPEN',:now)
                """)
                .param("id", UUID.randomUUID())
                .param("tx", transactionId)
                .param("user", userId)
                .param("score", result.score())
                .param("category", result.category())
                .param("decision", result.decision().name())
                .param("reasons", reasonsJson)
                .param("now", java.sql.Timestamp.from(Instant.now(clock)))
                .update();
    }

    public void assertAllowed(FraudResult result) {
        if (result.decision() == Decision.BLOCK) {
            throw new ApiException(org.springframework.http.HttpStatus.FORBIDDEN, ErrorCode.ACCESS_DENIED,
                    "Transaction blocked by fraud rules: " + String.join(",", result.reasons()));
        }
        // REVIEW is flagged but allowed in this simulated conservative default.
    }

    private int countRecentTransactions(UUID userId) {
        Integer count = jdbc.sql("""
                SELECT COUNT(*) FROM ledger.transactions t
                JOIN ledger.ledger_accounts la ON la.id = t.from_ledger_account
                JOIN ledger.accounts a ON a.id = la.account_id
                WHERE a.user_id = :userId AND t.created_at > :since
                """)
                .param("userId", userId)
                .param("since", java.sql.Timestamp.from(Instant.now(clock).minusSeconds(60)))
                .query(Integer.class)
                .single();
        return count == null ? 0 : count;
    }

    private String toJsonArray(List<String> reasons) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < reasons.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append('"').append(reasons.get(i).replace("\"", "")).append('"');
        }
        sb.append(']');
        return sb.toString();
    }
}
