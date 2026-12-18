package com.upiengine.ledger.payment.repo;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.upiengine.ledger.payment.domain.PaymentRequestStatus;
import com.upiengine.ledger.payment.domain.TransactionStatus;
import com.upiengine.ledger.payment.domain.TransactionType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentRepository {
    private final JdbcClient jdbc;

    public PaymentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insertTransaction(Txn txn) {
        jdbc.sql("""
                INSERT INTO ledger.transactions
                (id,type,status,from_ledger_account,to_ledger_account,amount_paise,currency,reference_id,
                 idempotency_id,refunded_amount_paise,failure_code,failure_reason,metadata,created_at,updated_at)
                VALUES (:id,:type,:status,:from,:to,:amount,'INR',:ref,:idem,:refunded,:failureCode,:failureReason,CAST(:metadata AS jsonb),:createdAt,:updatedAt)
                """)
                .param("id", txn.id())
                .param("type", txn.type().name())
                .param("status", txn.status().name())
                .param("from", txn.fromLedgerAccount())
                .param("to", txn.toLedgerAccount())
                .param("amount", txn.amountPaise())
                .param("ref", txn.referenceId())
                .param("idem", txn.idempotencyId())
                .param("refunded", txn.refundedAmountPaise())
                .param("failureCode", txn.failureCode())
                .param("failureReason", txn.failureReason())
                .param("metadata", txn.metadataJson())
                .param("createdAt", Timestamp.from(txn.createdAt()))
                .param("updatedAt", Timestamp.from(txn.updatedAt()))
                .update();
    }

    public Optional<Txn> findTransactionById(UUID id) {
        return jdbc.sql("SELECT * FROM ledger.transactions WHERE id=:id")
                .param("id", id)
                .query((rs, n) -> mapTxn(rs))
                .optional();
    }

    public Optional<Txn> findTransactionByIdForUpdate(UUID id) {
        return jdbc.sql("SELECT * FROM ledger.transactions WHERE id=:id FOR UPDATE")
                .param("id", id)
                .query((rs, n) -> mapTxn(rs))
                .optional();
    }

    public void updateTransactionStatus(UUID id, TransactionStatus status, String failureCode, String failureReason, Instant now) {
        jdbc.sql("""
                UPDATE ledger.transactions SET status=:status, failure_code=:code, failure_reason=:reason, updated_at=:now
                WHERE id=:id
                """)
                .param("status", status.name())
                .param("code", failureCode)
                .param("reason", failureReason)
                .param("now", Timestamp.from(now))
                .param("id", id)
                .update();
    }

    /**
     * Atomically increments refunded amount only when it stays within original amount.
     * Returns 1 if reserved, 0 if it would exceed cap.
     */
    public int incrementRefundedAmount(UUID id, long deltaPaise, long originalAmountPaise, Instant now) {
        return jdbc.sql("""
                UPDATE ledger.transactions
                SET refunded_amount_paise = refunded_amount_paise + :delta, updated_at=:now
                WHERE id=:id AND refunded_amount_paise + :delta <= :original
                """)
                .param("delta", deltaPaise)
                .param("original", originalAmountPaise)
                .param("now", Timestamp.from(now))
                .param("id", id)
                .update();
    }

    public void insertStatusHistory(UUID id, UUID txnId, TransactionStatus from, TransactionStatus to, String reason, Instant now) {
        jdbc.sql("""
                INSERT INTO ledger.transaction_status_history (id, transaction_id, from_status, to_status, reason, created_at)
                VALUES (:id,:txnId,:from,:to,:reason,:now)
                """)
                .param("id", id)
                .param("txnId", txnId)
                .param("from", from == null ? null : from.name())
                .param("to", to.name())
                .param("reason", reason)
                .param("now", Timestamp.from(now))
                .update();
    }

    public void insertRefund(UUID id, UUID originalTxnId, UUID refundTxnId, long amountPaise, Instant now) {
        jdbc.sql("""
                INSERT INTO ledger.refunds (id, original_txn_id, refund_txn_id, amount_paise, created_at)
                VALUES (:id,:orig,:refund,:amount,:now)
                """)
                .param("id", id)
                .param("orig", originalTxnId)
                .param("refund", refundTxnId)
                .param("amount", amountPaise)
                .param("now", Timestamp.from(now))
                .update();
    }

    public List<Txn> findTransactionsForLedgerAccount(UUID ledgerAccountId) {
        return jdbc.sql("""
                SELECT * FROM ledger.transactions
                WHERE from_ledger_account=:id OR to_ledger_account=:id
                ORDER BY created_at DESC
                """)
                .param("id", ledgerAccountId)
                .query((rs, n) -> mapTxn(rs))
                .list();
    }

    public List<UUID> findPendingTransactionIds(int limit) {
        return jdbc.sql("SELECT id FROM ledger.transactions WHERE status='PENDING' ORDER BY created_at LIMIT :limit")
                .param("limit", limit)
                .query(UUID.class)
                .list();
    }

    public void insertPaymentRequest(PaymentRequest pr) {
        jdbc.sql("""
                INSERT INTO ledger.payment_requests
                (id, requester_account_id, payer_account_id, amount_paise, currency, status, note, expires_at, created_at, updated_at, paid_transaction_id)
                VALUES (:id,:requester,:payer,:amount,'INR',:status,:note,:expiresAt,:createdAt,:updatedAt,:paidTxn)
                """)
                .param("id", pr.id())
                .param("requester", pr.requesterAccountId())
                .param("payer", pr.payerAccountId())
                .param("amount", pr.amountPaise())
                .param("status", pr.status().name())
                .param("note", pr.note())
                .param("expiresAt", pr.expiresAt() == null ? null : Timestamp.from(pr.expiresAt()))
                .param("createdAt", Timestamp.from(pr.createdAt()))
                .param("updatedAt", Timestamp.from(pr.updatedAt()))
                .param("paidTxn", pr.paidTransactionId())
                .update();
    }

    public Optional<PaymentRequest> findPaymentRequestById(UUID id) {
        return jdbc.sql("SELECT * FROM ledger.payment_requests WHERE id=:id")
                .param("id", id)
                .query((rs, n) -> mapPr(rs))
                .optional();
    }

    public Optional<PaymentRequest> findPaymentRequestByIdForUpdate(UUID id) {
        return jdbc.sql("SELECT * FROM ledger.payment_requests WHERE id=:id FOR UPDATE")
                .param("id", id)
                .query((rs, n) -> mapPr(rs))
                .optional();
    }

    public void updatePaymentRequest(PaymentRequestStatus status, UUID paidTxnId, Instant now, UUID id) {
        jdbc.sql("""
                UPDATE ledger.payment_requests SET status=:status, paid_transaction_id=:paidTxn, updated_at=:now WHERE id=:id
                """)
                .param("status", status.name())
                .param("paidTxn", paidTxnId)
                .param("now", Timestamp.from(now))
                .param("id", id)
                .update();
    }

    private Txn mapTxn(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Txn(
                rs.getObject("id", UUID.class),
                TransactionType.valueOf(rs.getString("type")),
                TransactionStatus.valueOf(rs.getString("status")),
                rs.getObject("from_ledger_account", UUID.class),
                rs.getObject("to_ledger_account", UUID.class),
                rs.getLong("amount_paise"),
                rs.getString("reference_id"),
                rs.getObject("idempotency_id", UUID.class),
                rs.getLong("refunded_amount_paise"),
                rs.getString("failure_code"),
                rs.getString("failure_reason"),
                rs.getString("metadata"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }

    private PaymentRequest mapPr(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new PaymentRequest(
                rs.getObject("id", UUID.class),
                rs.getObject("requester_account_id", UUID.class),
                rs.getObject("payer_account_id", UUID.class),
                rs.getLong("amount_paise"),
                PaymentRequestStatus.valueOf(rs.getString("status")),
                rs.getString("note"),
                rs.getTimestamp("expires_at") == null ? null : rs.getTimestamp("expires_at").toInstant(),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant(),
                rs.getObject("paid_transaction_id", UUID.class));
    }

    public record Txn(UUID id, TransactionType type, TransactionStatus status, UUID fromLedgerAccount, UUID toLedgerAccount,
                      long amountPaise, String referenceId, UUID idempotencyId, long refundedAmountPaise,
                      String failureCode, String failureReason, String metadataJson, Instant createdAt, Instant updatedAt) {}

    public record PaymentRequest(UUID id, UUID requesterAccountId, UUID payerAccountId, long amountPaise,
                                 PaymentRequestStatus status, String note, Instant expiresAt,
                                 Instant createdAt, Instant updatedAt, UUID paidTransactionId) {}
}
