package com.upiengine.ledger.payment.web;

import java.util.UUID;

import com.upiengine.ledger.common.error.ApiException;
import com.upiengine.ledger.common.error.ErrorCode;
import com.upiengine.ledger.payment.repo.PaymentRepository;
import com.upiengine.ledger.payment.service.ExternalPaymentService;
import com.upiengine.ledger.payment.service.PaymentService;
import com.upiengine.ledger.payment.web.PaymentDtos.TransferRequest;
import com.upiengine.ledger.payment.web.PaymentDtos.TransactionResponse;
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
public class ExternalPaymentController {

    private final ExternalPaymentService externalPaymentService;

    public ExternalPaymentController(ExternalPaymentService externalPaymentService) {
        this.externalPaymentService = externalPaymentService;
    }

    @PostMapping("/payments/transfer-external")
    public ResponseEntity<TransactionResponse> transferExternal(@Valid @RequestBody TransferRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey,
            Authentication auth) {
        SecurityUser su = (SecurityUser) auth.getPrincipal();
        String hash = PaymentService.hashRequest("external|" + request.fromAccountId() + "|" + request.toVpa().toLowerCase() + "|" + request.amountPaise());
        PaymentRepository.Txn txn = externalPaymentService.transferExternal(su.id(), request.fromAccountId(), request.toVpa(),
                request.amountPaise(), idemKey, hash);
        return ResponseEntity.status(HttpStatus.CREATED).body(new TransactionResponse(
                txn.id(), txn.type().name(), txn.status().name(), txn.fromLedgerAccount(), txn.toLedgerAccount(),
                txn.amountPaise(), "INR", txn.refundedAmountPaise(), txn.failureCode(), txn.failureReason(), txn.createdAt()));
    }

    @PostMapping("/admin/payments/recover/{txnId}")
    public ResponseEntity<Void> recover(@PathVariable UUID txnId) {
        externalPaymentService.recoverOne(txnId);
        return ResponseEntity.accepted().build();
    }
}
