package com.upiengine.ledger.account.web;

import java.time.Instant;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AccountDtos {
    private AccountDtos() {}

    public record CreateAccountRequest(
            @NotBlank @Pattern(regexp = "CUSTOMER|MERCHANT", message = "Only CUSTOMER or MERCHANT accounts can be self-created") String accountType,
            @NotBlank @Pattern(regexp = "INR", message = "Only INR is supported") String currency
    ) {}

    public record AccountResponse(UUID id, UUID userId, String accountType, String status, String currency,
            Instant createdAt) {}

    public record CreateVpaRequest(
            @NotBlank
            @Size(min = 3, max = 100)
            @Pattern(regexp = "^[a-zA-Z0-9._-]{2,}@[a-zA-Z0-9.-]{2,}$", message = "VPA must look like name@bank")
            String handle
    ) {}

    public record VpaResponse(UUID id, UUID accountId, String handle, String status, Instant createdAt) {}
}
