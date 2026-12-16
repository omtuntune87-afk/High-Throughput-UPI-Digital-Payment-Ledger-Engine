package com.upiengine.ledger.payment.web;

import java.time.Instant;
import java.util.UUID;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class PaymentDtos {
    private PaymentDtos() {}

    public record FundRequest(@NotNull UUID accountId, @Min(1) long amountPaise) {}
    public record TransferRequest(@NotNull UUID fromAccountId, @NotBlank @Size(max = 100) String toVpa, @Min(1) long amountPaise) {}
    public record RefundRequest(@NotNull UUID originalTransactionId, @Min(1) long amountPaise) {}
    public record CreatePaymentRequest(@NotNull UUID requesterAccountId, @NotBlank @Size(max = 100) String payerVpa,
                                       @Min(1) long amountPaise, @Size(max = 255) String note) {}
    public record ActOnPaymentRequest(@NotNull Boolean accept) {}

    public record TransactionResponse(UUID id, String type, String status, UUID fromLedgerAccount, UUID toLedgerAccount,
                                      long amountPaise, String currency, long refundedAmountPaise,
                                      String failureCode, String failureReason, Instant createdAt) {}

    public record PaymentRequestResponse(UUID id, UUID requesterAccountId, UUID payerAccountId, long amountPaise,
                                         String status, String note, UUID paidTransactionId, Instant createdAt) {}
}
