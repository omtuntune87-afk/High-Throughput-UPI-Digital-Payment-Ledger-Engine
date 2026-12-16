package com.upiengine.ledger.payment.web;

import java.util.UUID;

import com.upiengine.ledger.common.error.ApiException;
import com.upiengine.ledger.common.error.ErrorCode;
import com.upiengine.ledger.payment.domain.TransactionType;
import com.upiengine.ledger.payment.repo.PaymentRepository;
import com.upiengine.ledger.payment.service.PaymentService;
import com.upiengine.ledger.payment.web.PaymentDtos.ActOnPaymentRequest;
import com.upiengine.ledger.payment.web.PaymentDtos.CreatePaymentRequest;
import com.upiengine.ledger.payment.web.PaymentDtos.FundRequest;
import com.upiengine.ledger.payment.web.PaymentDtos.PaymentRequestResponse;
import com.upiengine.ledger.payment.web.PaymentDtos.RefundRequest;
import com.upiengine.ledger.payment.web.PaymentDtos.TransactionResponse;
import com.upiengine.ledger.payment.web.PaymentDtos.TransferRequest;
import com.upiengine.ledger.security.SecurityUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
public class PaymentController {

    private final PaymentService payments;

    public PaymentController(PaymentService payments) {
        this.payments = payments;
    }

    @PostMapping("/payments/fund")
    public ResponseEntity<TransactionResponse> fund(@Valid @RequestBody FundRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey,
            Authentication auth) {
        String hash = PaymentService.hashRequest("fund|" + request.accountId() + "|" + request.amountPaise());
        var txn = payments.fund(principal(auth).id(), request.accountId(), request.amountPaise(), idemKey, hash);
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(txn));
    }

    @PostMapping("/payments/transfer")
    public ResponseEntity<TransactionResponse> transfer(@Valid @RequestBody TransferRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey,
            Authentication auth) {
        String hash = PaymentService.hashRequest("transfer|" + request.fromAccountId() + "|" + request.toVpa().toLowerCase() + "|" + request.amountPaise());
        var txn = payments.transfer(principal(auth).id(), request.fromAccountId(), request.toVpa(), request.amountPaise(),
                idemKey, hash, TransactionType.TRANSFER);
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(txn));
    }

    @PostMapping("/payments/merchant")
    public ResponseEntity<TransactionResponse> merchant(@Valid @RequestBody TransferRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey,
            Authentication auth) {
        String hash = PaymentService.hashRequest("merchant|" + request.fromAccountId() + "|" + request.toVpa().toLowerCase() + "|" + request.amountPaise());
        var txn = payments.transfer(principal(auth).id(), request.fromAccountId(), request.toVpa(), request.amountPaise(),
                idemKey, hash, TransactionType.MERCHANT_PAYMENT);
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(txn));
    }

    @PostMapping("/payments/refunds")
    public ResponseEntity<TransactionResponse> refund(@Valid @RequestBody RefundRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey,
            Authentication auth) {
        String hash = PaymentService.hashRequest("refund|" + request.originalTransactionId() + "|" + request.amountPaise());
        var txn = payments.refund(principal(auth).id(), request.originalTransactionId(), request.amountPaise(), idemKey, hash);
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(txn));
    }

    @PostMapping("/payment-requests")
    public ResponseEntity<PaymentRequestResponse> createPaymentRequest(@Valid @RequestBody CreatePaymentRequest request,
            Authentication auth) {
        var pr = payments.createPaymentRequest(principal(auth).id(), request.requesterAccountId(), request.payerVpa(),
                request.amountPaise(), request.note());
        return ResponseEntity.status(HttpStatus.CREATED).body(toPrResponse(pr));
    }

    @PostMapping("/payment-requests/{id}/action")
    public ResponseEntity<PaymentRequestResponse> actOnPaymentRequest(@PathVariable UUID id,
            @Valid @RequestBody ActOnPaymentRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey,
            Authentication auth) {
        String hash = PaymentService.hashRequest("pr-action|" + id + "|" + request.accept());
        var pr = payments.actOnPaymentRequest(principal(auth).id(), id, Boolean.TRUE.equals(request.accept()), idemKey, hash);
        return ResponseEntity.ok(toPrResponse(pr));
    }

    private TransactionResponse toResponse(PaymentRepository.Txn txn) {
        return new TransactionResponse(txn.id(), txn.type().name(), txn.status().name(), txn.fromLedgerAccount(),
                txn.toLedgerAccount(), txn.amountPaise(), "INR", txn.refundedAmountPaise(),
                txn.failureCode(), txn.failureReason(), txn.createdAt());
    }

    private PaymentRequestResponse toPrResponse(PaymentRepository.PaymentRequest pr) {
        return new PaymentRequestResponse(pr.id(), pr.requesterAccountId(), pr.payerAccountId(), pr.amountPaise(),
                pr.status().name(), pr.note(), pr.paidTransactionId(), pr.createdAt());
    }

    private SecurityUser principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof SecurityUser su)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.AUTHENTICATION_REQUIRED, "Authentication required");
        }
        return su;
    }
}
