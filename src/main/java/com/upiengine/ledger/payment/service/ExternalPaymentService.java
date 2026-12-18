package com.upiengine.ledger.payment.service;

import java.time.Clock;
import java.time.Instant;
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
import com.upiengine.ledger.outbox.service.OutboxService;
import com.upiengine.ledger.payment.domain.TransactionStatus;
import com.upiengine.ledger.payment.domain.TransactionType;
import com.upiengine.ledger.payment.repo.IdempotencyRepository;
import com.upiengine.ledger.payment.repo.PaymentRepository;
import com.upiengine.ledger.simulation.service.SimulatedNetworkClient;
import com.upiengine.ledger.simulation.service.SimulatedNetworkClient.Outcome;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class ExternalPaymentService {

    private final PaymentRepository payments;
    private final IdempotencyRepository idempotency;
    private final AccountRepository accounts;
    private final VpaRepository vpas;
    private final LedgerService ledger;
    private final SimulatedNetworkClient network;
    private final OutboxService outbox;
    private final Clock clock;
    private final JsonMapper json;

    public ExternalPaymentService(PaymentRepository payments, IdempotencyRepository idempotency,
            AccountRepository accounts, VpaRepository vpas, LedgerService ledger,
            SimulatedNetworkClient network, OutboxService outbox, Clock clock, JsonMapper json) {
        this.payments = payments;
        this.idempotency = idempotency;
        this.accounts = accounts;
        this.vpas = vpas;
        this.ledger = ledger;
        this.network = network;
        this.outbox = outbox;
        this.clock = clock;
        this.json = json;
    }

    /**
     * SIMULATED external transfer. On TIMEOUT the txn is committed as PENDING with funds in SUSPENSE.
     */
    @Transactional(noRollbackFor = com.upiengine.ledger.common.error.InsufficientFundsException.class)
    public PaymentRepository.Txn transferExternal(UUID userId, UUID fromAccountId, String toVpaHandle, long amountPaise,
            String idempotencyKey, String requestHash) {
        if (amountPaise <= 0) throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION_FAILED, "Amount must be positive");
        Account from = accounts.findByIdAndUserId(fromAccountId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Account not found"));
        var toVpa = vpas.findByHandle(toVpaHandle.trim().toLowerCase())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Destination VPA not found"));
        Account to = accounts.findById(toVpa.accountId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Destination account not found"));

        // idempotency
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION_FAILED, "Idempotency-Key header is required");
        }
        Instant now = Instant.now(clock);
        UUID idemId = UUID.randomUUID();
        int inserted = idempotency.insertIfAbsent(idemId, userId, idempotencyKey, requestHash, now);
        if (inserted == 0) {
            var existing = idempotency.findByUserAndKeyForUpdate(userId, idempotencyKey)
                    .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, "Idempotency record missing"));
            if (!existing.requestHash().equals(requestHash)) {
                throw new ApiException(HttpStatus.CONFLICT, ErrorCode.IDEMPOTENCY_CONFLICT, "Idempotency key reused with different request");
            }
            if (existing.completed()) {
                return readTxn(existing.responseBody());
            }
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, "Request with same Idempotency-Key is in progress");
        }
        var idem = idempotency.findByUserAndKeyForUpdate(userId, idempotencyKey).orElseThrow();

        UUID fromLedger = ledger.getLedgerAccountIdForUserAccount(from.id());
        UUID toLedger = ledger.getLedgerAccountIdForUserAccount(to.id());
        UUID suspense = ledger.getSystemAccountId("SUSPENSE");
        UUID txnId = UUID.randomUUID();
        String reference = "NET-" + txnId;

        // Move funds to suspense (debit payer, credit suspense) - atomic.
        PaymentRepository.Txn txn = new PaymentRepository.Txn(txnId, TransactionType.TRANSFER, TransactionStatus.PROCESSING,
                fromLedger, toLedger, amountPaise, reference, idem.id(), 0, null, null, null, now, now);
        payments.insertTransaction(txn);
        payments.insertStatusHistory(UUID.randomUUID(), txnId, null, TransactionStatus.PROCESSING, "external-start", now);

        ledger.postJournal(txnId, "TRANSFER_TO_SUSPENSE", List.of(
                new JournalLineCommand(fromLedger, EntryDirection.DEBIT, amountPaise),
                new JournalLineCommand(suspense, EntryDirection.CREDIT, amountPaise)
        ), null);

        // Simulated network call OUTSIDE tx would be ideal; here we simulate outcome deterministically.
        Outcome outcome = network.send(reference);
        if (outcome == Outcome.SUCCESS) {
            ledger.postJournal(txnId, "TRANSFER_FROM_SUSPENSE", List.of(
                    new JournalLineCommand(suspense, EntryDirection.DEBIT, amountPaise),
                    new JournalLineCommand(toLedger, EntryDirection.CREDIT, amountPaise)
            ), null);
            payments.updateTransactionStatus(txnId, TransactionStatus.SUCCESS, null, null, now);
            payments.insertStatusHistory(UUID.randomUUID(), txnId, TransactionStatus.PROCESSING, TransactionStatus.SUCCESS, "network-success", now);
        } else if (outcome == Outcome.FAILED) {
            // release suspense back to payer
            ledger.postJournal(txnId, "TRANSFER_RELEASE_SUSPENSE", List.of(
                    new JournalLineCommand(suspense, EntryDirection.DEBIT, amountPaise),
                    new JournalLineCommand(fromLedger, EntryDirection.CREDIT, amountPaise)
            ), null);
            payments.updateTransactionStatus(txnId, TransactionStatus.FAILED, "NETWORK_FAILED", "Simulated network failed", now);
            payments.insertStatusHistory(UUID.randomUUID(), txnId, TransactionStatus.PROCESSING, TransactionStatus.FAILED, "network-failed", now);
        } else {
            // TIMEOUT => PENDING (never FAILED)
            payments.updateTransactionStatus(txnId, TransactionStatus.PENDING, null, "Simulated network timeout", now);
            payments.insertStatusHistory(UUID.randomUUID(), txnId, TransactionStatus.PROCESSING, TransactionStatus.PENDING, "network-timeout", now);
            outbox.enqueue("TRANSACTION", txnId, "TRANSACTION_PENDING", "{\"transactionId\":\""+txnId+"\",\"status\":\"PENDING\"}");
        }

        PaymentRepository.Txn result = payments.findTransactionById(txnId).orElseThrow();
        storeIdempotency(idem.id(), result);
        if (outcome != Outcome.TIMEOUT) {
            outbox.enqueue("TRANSACTION", txnId, "TRANSACTION_COMPLETED", "{\"transactionId\":\""+txnId+"\",\"status\":\""+result.status().name()+"\"}");
        }
        return result;
    }

    @Transactional
    public void recoverPendingTransactions() {
        List<UUID> pendingIds = payments.findPendingTransactionIds(50);
        for (UUID txnId : pendingIds) {
            try {
                recoverOne(txnId);
            } catch (Exception e) {
                // best-effort recovery; next run retries
            }
        }
    }

    @Transactional
    public void recoverOne(UUID txnId) {
        PaymentRepository.Txn txn = payments.findTransactionByIdForUpdate(txnId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Transaction not found"));
        if (txn.status() != TransactionStatus.PENDING) return;
        Outcome outcome = network.checkStatus(txn.referenceId());
        Instant now = Instant.now(clock);
        UUID suspense = ledger.getSystemAccountId("SUSPENSE");
        if (outcome == Outcome.SUCCESS) {
            ledger.postJournal(txnId, "TRANSFER_FROM_SUSPENSE", List.of(
                    new JournalLineCommand(suspense, EntryDirection.DEBIT, txn.amountPaise()),
                    new JournalLineCommand(txn.toLedgerAccount(), EntryDirection.CREDIT, txn.amountPaise())
            ), null);
            payments.updateTransactionStatus(txnId, TransactionStatus.SUCCESS, null, null, now);
            payments.insertStatusHistory(UUID.randomUUID(), txnId, TransactionStatus.PENDING, TransactionStatus.SUCCESS, "recovered-success", now);
            outbox.enqueue("TRANSACTION", txnId, "TRANSACTION_RECOVERED", "{\"transactionId\":\""+txnId+"\",\"status\":\"SUCCESS\"}");
        } else if (outcome == Outcome.FAILED) {
            ledger.postJournal(txnId, "TRANSFER_RELEASE_SUSPENSE", List.of(
                    new JournalLineCommand(suspense, EntryDirection.DEBIT, txn.amountPaise()),
                    new JournalLineCommand(txn.fromLedgerAccount(), EntryDirection.CREDIT, txn.amountPaise())
            ), null);
            payments.updateTransactionStatus(txnId, TransactionStatus.FAILED, "NETWORK_FAILED", "Recovered as failed", now);
            payments.insertStatusHistory(UUID.randomUUID(), txnId, TransactionStatus.PENDING, TransactionStatus.FAILED, "recovered-failed", now);
            outbox.enqueue("TRANSACTION", txnId, "TRANSACTION_RECOVERED", "{\"transactionId\":\""+txnId+"\",\"status\":\"FAILED\"}");
        }
        // TIMEOUT => remain PENDING
    }

    private void storeIdempotency(UUID id, PaymentRepository.Txn response) {
        try {
            String body = json.writeValueAsString(response);
            idempotency.storeResponse(id, 200, body, Instant.now(clock));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private PaymentRepository.Txn readTxn(String body) {
        try {
            return json.readValue(body, PaymentRepository.Txn.class);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
