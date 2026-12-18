package com.upiengine.ledger.payment.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import com.upiengine.ledger.account.domain.Account;
import com.upiengine.ledger.account.repo.AccountRepository;
import com.upiengine.ledger.account.repo.VpaRepository;
import com.upiengine.ledger.common.error.ApiException;
import com.upiengine.ledger.common.error.ErrorCode;
import com.upiengine.ledger.ledger.domain.EntryDirection;
import com.upiengine.ledger.ledger.domain.JournalLineCommand;
import com.upiengine.ledger.ledger.service.LedgerService;
import com.upiengine.ledger.payment.domain.PaymentRequestStatus;
import com.upiengine.ledger.payment.domain.TransactionStatus;
import com.upiengine.ledger.payment.domain.TransactionType;
import com.upiengine.ledger.payment.repo.IdempotencyRepository;
import com.upiengine.ledger.payment.repo.PaymentRepository;
import com.upiengine.ledger.fraud.service.FraudService;
import com.upiengine.ledger.outbox.service.OutboxService;
import com.upiengine.ledger.audit.service.AuditService;
import com.upiengine.ledger.notification.service.NotificationService;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class PaymentService {

    private final PaymentRepository payments;
    private final IdempotencyRepository idempotency;
    private final AccountRepository accounts;
    private final VpaRepository vpas;
    private final LedgerService ledger;
    private final JsonMapper json;
    private final Clock clock;
    private final FraudService fraud;
    private final OutboxService outbox;
    private final AuditService audit;
    private final NotificationService notifications;

    public PaymentService(PaymentRepository payments, IdempotencyRepository idempotency, AccountRepository accounts,
            VpaRepository vpas, LedgerService ledger, JsonMapper json, Clock clock, FraudService fraud,
            OutboxService outbox, AuditService audit, NotificationService notifications) {
        this.payments = payments;
        this.idempotency = idempotency;
        this.accounts = accounts;
        this.vpas = vpas;
        this.ledger = ledger;
        this.json = json;
        this.clock = clock;
        this.fraud = fraud;
        this.outbox = outbox;
        this.audit = audit;
        this.notifications = notifications;
    }

    @Transactional
    public PaymentRepository.Txn fund(UUID userId, UUID accountId, long amountPaise, String idempotencyKey, String requestHash) {
        requirePositive(amountPaise);
        Account account = requireOwnedAccount(userId, accountId);
        IdempotencyRepository.Record idem = beginIdempotency(userId, idempotencyKey, requestHash);
        if (idem.completed()) return json.readValue(idem.responseBody(), PaymentRepository.Txn.class);

        UUID toLedger = ledger.getLedgerAccountIdForUserAccount(account.id());
        UUID systemCash = ledger.getSystemAccountId("SYSTEM_CASH");
        Instant now = Instant.now(clock);
        UUID txnId = UUID.randomUUID();

        PaymentRepository.Txn txn = new PaymentRepository.Txn(txnId, TransactionType.FUNDING, TransactionStatus.PROCESSING,
                systemCash, toLedger, amountPaise, "FUND-" + txnId, idem.id(), 0, null, null, null, now, now);
        payments.insertTransaction(txn);
        payments.insertStatusHistory(UUID.randomUUID(), txnId, null, TransactionStatus.PROCESSING, "funding", now);

        ledger.postJournal(txnId, "FUNDING", List.of(
                new JournalLineCommand(systemCash, EntryDirection.DEBIT, amountPaise),
                new JournalLineCommand(toLedger, EntryDirection.CREDIT, amountPaise)
        ), null);

        payments.updateTransactionStatus(txnId, TransactionStatus.SUCCESS, null, null, now);
        payments.insertStatusHistory(UUID.randomUUID(), txnId, TransactionStatus.PROCESSING, TransactionStatus.SUCCESS, "posted", now);
        PaymentRepository.Txn result = payments.findTransactionById(txnId).orElseThrow();
        outbox.enqueue("TRANSACTION", txnId, "TRANSACTION_FUNDED", "{\"transactionId\":\"" + txnId + "\",\"status\":\""+result.status().name()+"\"}");
        audit.record(userId, "FUND", "TRANSACTION", txnId, MDC.get("correlation_id"), "{\"amountPaise\":"+amountPaise+"}");
        notifications.enqueue(userId, txnId, "IN_APP", "Funding successful: " + amountPaise + " paise");
        storeIdempotency(idem.id(), 200, result);
        return result;
    }

    @Transactional(noRollbackFor = com.upiengine.ledger.common.error.InsufficientFundsException.class)
    public PaymentRepository.Txn transfer(UUID userId, UUID fromAccountId, String toVpaHandle, long amountPaise,
            String idempotencyKey, String requestHash, TransactionType type) {
        requirePositive(amountPaise);
        FraudService.FraudResult fraudResult = fraud.evaluate(userId, amountPaise);
        fraud.assertAllowed(fraudResult);
        Account from = requireOwnedAccount(userId, fromAccountId);
        var toVpa = vpas.findByHandle(normalizeHandle(toVpaHandle))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Destination VPA not found"));
        if (!"ACTIVE".equals(toVpa.status().name())) {
            throw new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Destination VPA not found");
        }
        Account to = accounts.findById(toVpa.accountId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Destination account not found"));
        if (to.id().equals(from.id())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION_FAILED, "Cannot transfer to same account");
        }
        if (!"ACTIVE".equals(to.status().name()) || !"ACTIVE".equals(from.status().name())) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, "Account is not active");
        }

        IdempotencyRepository.Record idem = beginIdempotency(userId, idempotencyKey, requestHash);
        if (idem.completed()) return json.readValue(idem.responseBody(), PaymentRepository.Txn.class);

        UUID fromLedger = ledger.getLedgerAccountIdForUserAccount(from.id());
        UUID toLedger = ledger.getLedgerAccountIdForUserAccount(to.id());
        Instant now = Instant.now(clock);
        UUID txnId = UUID.randomUUID();

        PaymentRepository.Txn txn = new PaymentRepository.Txn(txnId, type, TransactionStatus.PROCESSING,
                fromLedger, toLedger, amountPaise, "TXN-" + txnId, idem.id(), 0, null, null, null, now, now);
        payments.insertTransaction(txn);
        payments.insertStatusHistory(UUID.randomUUID(), txnId, null, TransactionStatus.PROCESSING, "transfer", now);
        if (fraudResult.decision() != FraudService.Decision.ALLOW) {
            fraud.recordAlert(txnId, userId, fraudResult);
        }

        try {
            ledger.postJournal(txnId, type.name(), List.of(
                    new JournalLineCommand(fromLedger, EntryDirection.DEBIT, amountPaise),
                    new JournalLineCommand(toLedger, EntryDirection.CREDIT, amountPaise)
            ), null);
            payments.updateTransactionStatus(txnId, TransactionStatus.SUCCESS, null, null, now);
            payments.insertStatusHistory(UUID.randomUUID(), txnId, TransactionStatus.PROCESSING, TransactionStatus.SUCCESS, "posted", now);
        } catch (ApiException e) {
            // Business failure: commit FAILED txn + idempotency response.
            payments.updateTransactionStatus(txnId, TransactionStatus.FAILED, e.code().name(), e.getMessage(), now);
            payments.insertStatusHistory(UUID.randomUUID(), txnId, TransactionStatus.PROCESSING, TransactionStatus.FAILED, e.code().name(), now);
            PaymentRepository.Txn failed = payments.findTransactionById(txnId).orElseThrow();
            outbox.enqueue("TRANSACTION", txnId, "TRANSACTION_FAILED", "{\"transactionId\":\"" + txnId + "\",\"status\":\"FAILED\"}");
            audit.record(userId, "TRANSFER_FAILED", "TRANSACTION", txnId, MDC.get("correlation_id"), "{\"reason\":\""+e.code().name()+"\"}");
            notifications.enqueue(userId, txnId, "IN_APP", "Transfer failed: " + e.code().name());
            storeIdempotency(idem.id(), 200, failed);
            return failed;
        }

        PaymentRepository.Txn result = payments.findTransactionById(txnId).orElseThrow();
        outbox.enqueue("TRANSACTION", txnId, "TRANSACTION_COMPLETED", "{\"transactionId\":\"" + txnId + "\",\"status\":\""+result.status().name()+"\"}");
        audit.record(userId, "TRANSFER_SUCCESS", "TRANSACTION", txnId, MDC.get("correlation_id"), "{\"amountPaise\":"+amountPaise+"}");
        notifications.enqueue(userId, txnId, "IN_APP", "Transfer successful: " + amountPaise + " paise");
        storeIdempotency(idem.id(), 200, result);
        return result;
    }

    @Transactional(noRollbackFor = com.upiengine.ledger.common.error.InsufficientFundsException.class)
    public PaymentRepository.Txn refund(UUID userId, UUID originalTxnId, long amountPaise, String idempotencyKey, String requestHash) {
        requirePositive(amountPaise);
        IdempotencyRepository.Record idem = beginIdempotency(userId, idempotencyKey, requestHash);
        if (idem.completed()) return json.readValue(idem.responseBody(), PaymentRepository.Txn.class);

        PaymentRepository.Txn original = payments.findTransactionByIdForUpdate(originalTxnId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Transaction not found"));
        if (original.status() != TransactionStatus.SUCCESS) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, "Only successful transactions can be refunded");
        }
        // Only receiver/merchant side owner can refund (simple model): user must own the to-side account.
        UUID toUser = findUserIdForLedgerAccount(original.toLedgerAccount());
        if (!userId.equals(toUser)) {
            throw new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Transaction not found");
        }
        if (original.refundedAmountPaise() + amountPaise > original.amountPaise()) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, "Refund exceeds original amount");
        }

        Instant now = Instant.now(clock);
        UUID txnId = UUID.randomUUID();
        // refund reverses direction: from original receiver to original sender
        PaymentRepository.Txn txn = new PaymentRepository.Txn(txnId, TransactionType.REFUND, TransactionStatus.PROCESSING,
                original.toLedgerAccount(), original.fromLedgerAccount(), amountPaise, "REF-" + txnId, idem.id(), 0, null, null, null, now, now);
        payments.insertTransaction(txn);
        payments.insertStatusHistory(UUID.randomUUID(), txnId, null, TransactionStatus.PROCESSING, "refund", now);

        // Atomic reserve (no constraint throw): prevents concurrent over-refund race.
        int reserved = payments.incrementRefundedAmount(originalTxnId, amountPaise, original.amountPaise(), now);
        if (reserved == 0) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, "Refund exceeds original amount");
        }

        try {
            ledger.postJournal(txnId, "REFUND", List.of(
                    new JournalLineCommand(original.toLedgerAccount(), EntryDirection.DEBIT, amountPaise),
                    new JournalLineCommand(original.fromLedgerAccount(), EntryDirection.CREDIT, amountPaise)
            ), null);
            payments.updateTransactionStatus(txnId, TransactionStatus.SUCCESS, null, null, now);
            payments.insertStatusHistory(UUID.randomUUID(), txnId, TransactionStatus.PROCESSING, TransactionStatus.SUCCESS, "posted", now);
            payments.insertRefund(UUID.randomUUID(), originalTxnId, txnId, amountPaise, now);
            // mark original as REFUNDED if fully refunded
            PaymentRepository.Txn refreshed = payments.findTransactionById(originalTxnId).orElseThrow();
            if (refreshed.refundedAmountPaise() >= refreshed.amountPaise()) {
                payments.updateTransactionStatus(originalTxnId, TransactionStatus.REFUNDED, null, null, now);
                payments.insertStatusHistory(UUID.randomUUID(), originalTxnId, original.status(), TransactionStatus.REFUNDED, "fully refunded", now);
            }
        } catch (ApiException e) {
            // Compensate reserved amount; safe because original row is locked in this tx.
            payments.incrementRefundedAmount(originalTxnId, -amountPaise, original.amountPaise(), now);
            payments.updateTransactionStatus(txnId, TransactionStatus.FAILED, e.code().name(), e.getMessage(), now);
            payments.insertStatusHistory(UUID.randomUUID(), txnId, TransactionStatus.PROCESSING, TransactionStatus.FAILED, e.code().name(), now);
            PaymentRepository.Txn failed = payments.findTransactionById(txnId).orElseThrow();
            storeIdempotency(idem.id(), 200, failed);
            return failed;
        }

        PaymentRepository.Txn result = payments.findTransactionById(txnId).orElseThrow();
        outbox.enqueue("TRANSACTION", txnId, "REFUND_COMPLETED", "{\"transactionId\":\"" + txnId + "\",\"status\":\"" + result.status().name() + "\"}");
        audit.record(userId, "REFUND_SUCCESS", "TRANSACTION", txnId, MDC.get("correlation_id"), "{\"amountPaise\":"+amountPaise+"}");
        notifications.enqueue(userId, txnId, "IN_APP", "Refund successful: " + amountPaise + " paise");
        storeIdempotency(idem.id(), 200, result);
        return result;
    }

    @Transactional
    public PaymentRepository.PaymentRequest createPaymentRequest(UUID userId, UUID requesterAccountId, String payerVpa, long amountPaise, String note) {
        requirePositive(amountPaise);
        Account requester = requireOwnedAccount(userId, requesterAccountId);
        var payerVpaRow = vpas.findByHandle(normalizeHandle(payerVpa))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Payer VPA not found"));
        if (!"ACTIVE".equals(payerVpaRow.status().name())) {
            throw new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Payer VPA not found");
        }
        Instant now = Instant.now(clock);
        PaymentRepository.PaymentRequest pr = new PaymentRepository.PaymentRequest(UUID.randomUUID(), requester.id(), payerVpaRow.accountId(),
                amountPaise, PaymentRequestStatus.PENDING, note, null, now, now, null);
        payments.insertPaymentRequest(pr);
        return pr;
    }

    @Transactional(noRollbackFor = com.upiengine.ledger.common.error.InsufficientFundsException.class)
    public PaymentRepository.PaymentRequest actOnPaymentRequest(UUID userId, UUID requestId, boolean accept, String idempotencyKey, String requestHash) {
        PaymentRepository.PaymentRequest pr = payments.findPaymentRequestByIdForUpdate(requestId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Payment request not found"));
        Account payer = accounts.findById(pr.payerAccountId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Payment request not found"));
        if (!payer.userId().equals(userId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Payment request not found");
        }
        if (pr.status() != PaymentRequestStatus.PENDING) {
            return pr; // idempotent
        }
        Instant now = Instant.now(clock);
        if (!accept) {
            payments.updatePaymentRequest(PaymentRequestStatus.DECLINED, null, now, pr.id());
            return payments.findPaymentRequestById(pr.id()).orElseThrow();
        }
        // Accept: transfer from payer account to requester account.
        Account requester = accounts.findById(pr.requesterAccountId()).orElseThrow();
        // need requester's VPA? no, we know account ids; transfer by ledger accounts directly.
        IdempotencyRepository.Record idem = beginIdempotency(userId, idempotencyKey, requestHash);
        if (idem.completed()) {
            PaymentRepository.Txn txn = json.readValue(idem.responseBody(), PaymentRepository.Txn.class);
            payments.updatePaymentRequest(PaymentRequestStatus.PAID, txn.id(), now, pr.id());
            return payments.findPaymentRequestById(pr.id()).orElseThrow();
        }
        UUID fromLedger = ledger.getLedgerAccountIdForUserAccount(payer.id());
        UUID toLedger = ledger.getLedgerAccountIdForUserAccount(requester.id());
        UUID txnId = UUID.randomUUID();
        PaymentRepository.Txn txn = new PaymentRepository.Txn(txnId, TransactionType.TRANSFER, TransactionStatus.PROCESSING,
                fromLedger, toLedger, pr.amountPaise(), "PR-" + pr.id(), idem.id(), 0, null, null, null, now, now);
        payments.insertTransaction(txn);
        payments.insertStatusHistory(UUID.randomUUID(), txnId, null, TransactionStatus.PROCESSING, "payment-request", now);
        try {
            ledger.postJournal(txnId, "TRANSFER", List.of(
                    new JournalLineCommand(fromLedger, EntryDirection.DEBIT, pr.amountPaise()),
                    new JournalLineCommand(toLedger, EntryDirection.CREDIT, pr.amountPaise())
            ), null);
            payments.updateTransactionStatus(txnId, TransactionStatus.SUCCESS, null, null, now);
            payments.insertStatusHistory(UUID.randomUUID(), txnId, TransactionStatus.PROCESSING, TransactionStatus.SUCCESS, "posted", now);
            PaymentRepository.Txn result = payments.findTransactionById(txnId).orElseThrow();
            storeIdempotency(idem.id(), 200, result);
            payments.updatePaymentRequest(PaymentRequestStatus.PAID, txnId, now, pr.id());
            return payments.findPaymentRequestById(pr.id()).orElseThrow();
        } catch (ApiException e) {
            payments.updateTransactionStatus(txnId, TransactionStatus.FAILED, e.code().name(), e.getMessage(), now);
            payments.insertStatusHistory(UUID.randomUUID(), txnId, TransactionStatus.PROCESSING, TransactionStatus.FAILED, e.code().name(), now);
            PaymentRepository.Txn failed = payments.findTransactionById(txnId).orElseThrow();
            storeIdempotency(idem.id(), 200, failed);
            throw e;
        }
    }

    private IdempotencyRepository.Record beginIdempotency(UUID userId, String key, String requestHash) {
        if (key == null || key.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION_FAILED, "Idempotency-Key header is required");
        }
        if (key.length() > 128) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION_FAILED, "Idempotency-Key too long");
        }
        Instant now = Instant.now(clock);
        UUID id = UUID.randomUUID();
        int inserted = idempotency.insertIfAbsent(id, userId, key, requestHash, now);
        if (inserted == 1) {
            return idempotency.findByUserAndKeyForUpdate(userId, key).orElseThrow();
        }
        // Concurrent duplicate: lock existing row.
        IdempotencyRepository.Record existing = idempotency.findByUserAndKeyForUpdate(userId, key)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, "Idempotency record missing"));
        if (!existing.requestHash().equals(requestHash)) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.IDEMPOTENCY_CONFLICT, "Idempotency key reused with different request");
        }
        if (!existing.completed()) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, "Request with same Idempotency-Key is in progress");
        }
        return existing;
    }

    private void storeIdempotency(UUID id, int status, Object response) {
        try {
            String body = json.writeValueAsString(response);
            idempotency.storeResponse(id, status, body, Instant.now(clock));
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize idempotent response", e);
        }
    }

    private Account requireOwnedAccount(UUID userId, UUID accountId) {
        return accounts.findByIdAndUserId(accountId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Account not found"));
    }

    private UUID findUserIdForLedgerAccount(UUID ledgerAccountId) {
        // ledger_accounts.account_id -> accounts.user_id
        // simple lookup via accounts repo by joining in sql would be better; do two-step.
        var la = ledgerFindAccount(ledgerAccountId);
        if (la == null || la.accountId() == null) return null;
        return accounts.findById(la.accountId()).map(Account::userId).orElse(null);
    }

    private com.upiengine.ledger.ledger.domain.LedgerAccount ledgerFindAccount(UUID ledgerAccountId) {
        return ledger.findLedgerAccountById(ledgerAccountId).orElse(null);
    }

    private void requirePositive(long amountPaise) {
        if (amountPaise <= 0) throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION_FAILED, "Amount must be positive");
    }

    private String normalizeHandle(String handle) {
        return handle.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public static String hashRequest(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
