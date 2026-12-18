package com.upiengine.ledger.admin.web;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.upiengine.ledger.common.error.ApiException;
import com.upiengine.ledger.common.error.ErrorCode;
import com.upiengine.ledger.payment.repo.PaymentRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
public class AdminController {

    private final PaymentRepository payments;
    private final JdbcClient jdbc;

    public AdminController(PaymentRepository payments, JdbcClient jdbc) {
        this.payments = payments;
        this.jdbc = jdbc;
    }

    @GetMapping("/transactions/{id}")
    public Map<String, Object> getTransaction(@PathVariable UUID id) {
        var txn = payments.findTransactionById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Transaction not found"));
        return Map.of(
                "id", txn.id(),
                "type", txn.type().name(),
                "status", txn.status().name(),
                "amountPaise", txn.amountPaise(),
                "refundedAmountPaise", txn.refundedAmountPaise(),
                "referenceId", txn.referenceId() == null ? "" : txn.referenceId()
        );
    }

    @GetMapping("/fraud-alerts")
    public List<Map<String, Object>> fraudAlerts() {
        return jdbc.sql("SELECT id, transaction_id, user_id, score, category, decision, review_status, created_at FROM ledger.fraud_alerts ORDER BY created_at DESC LIMIT 100")
                .query((rs, n) -> Map.<String, Object>of(
                        "id", rs.getObject("id"),
                        "transactionId", rs.getObject("transaction_id"),
                        "userId", rs.getObject("user_id"),
                        "score", rs.getInt("score"),
                        "category", rs.getString("category"),
                        "decision", rs.getString("decision"),
                        "reviewStatus", rs.getString("review_status")
                ))
                .list();
    }
}
