package com.upiengine.ledger.account.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.upiengine.ledger.account.domain.Account;
import com.upiengine.ledger.account.domain.AccountStatus;
import com.upiengine.ledger.account.domain.AccountType;
import com.upiengine.ledger.account.domain.Vpa;
import com.upiengine.ledger.account.domain.VpaStatus;
import com.upiengine.ledger.account.repo.AccountRepository;
import com.upiengine.ledger.account.repo.VpaRepository;
import com.upiengine.ledger.account.web.AccountDtos.AccountResponse;
import com.upiengine.ledger.account.web.AccountDtos.CreateAccountRequest;
import com.upiengine.ledger.account.web.AccountDtos.CreateVpaRequest;
import com.upiengine.ledger.account.web.AccountDtos.VpaResponse;
import com.upiengine.ledger.common.error.ApiException;
import com.upiengine.ledger.common.error.ErrorCode;
import com.upiengine.ledger.ledger.service.LedgerService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {
    private final AccountRepository accounts;
    private final VpaRepository vpas;
    private final LedgerService ledgerService;
    private final Clock clock;

    public AccountService(AccountRepository accounts, VpaRepository vpas, LedgerService ledgerService, Clock clock) {
        this.accounts = accounts;
        this.vpas = vpas;
        this.ledgerService = ledgerService;
        this.clock = clock;
    }

    @Transactional
    public AccountResponse createAccount(UUID userId, CreateAccountRequest request) {
        Instant now = Instant.now(clock);
        Account account = new Account(UUID.randomUUID(), userId, AccountType.valueOf(request.accountType()),
                AccountStatus.ACTIVE, request.currency(), now, now, 0);
        accounts.insert(account);
        ledgerService.ensureUserWalletLedgerAccount(account.id());
        return toResponse(account);
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> listAccounts(UUID userId) {
        return accounts.findByUserId(userId).stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public AccountResponse getAccount(UUID userId, UUID accountId) {
        Account account = accounts.findByIdAndUserId(accountId, userId)
                .orElseThrow(() -> notFound("Account not found"));
        return toResponse(account);
    }

    @Transactional
    public VpaResponse createVpa(UUID userId, UUID accountId, CreateVpaRequest request) {
        Account account = accounts.findByIdAndUserId(accountId, userId)
                .orElseThrow(() -> notFound("Account not found"));
        if (account.status() != AccountStatus.ACTIVE) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, "Account is not active");
        }
        Instant now = Instant.now(clock);
        String handle = normalizeHandle(request.handle());
        validateHandle(handle);
        Vpa vpa = new Vpa(UUID.randomUUID(), account.id(), handle, VpaStatus.ACTIVE, now, now);
        try {
            vpas.insert(vpa);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, "VPA handle already exists");
        }
        return toResponse(vpa);
    }

    @Transactional(readOnly = true)
    public List<VpaResponse> listVpas(UUID userId, UUID accountId) {
        accounts.findByIdAndUserId(accountId, userId).orElseThrow(() -> notFound("Account not found"));
        return vpas.findByAccountId(accountId).stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public VpaResponse resolveVpa(String handle) {
        Vpa vpa = vpas.findByHandle(normalizeHandle(handle))
                .orElseThrow(() -> notFound("VPA not found"));
        if (vpa.status() != VpaStatus.ACTIVE) {
            throw notFound("VPA not found");
        }
        return new VpaResponse(vpa.id(), null, maskHandle(vpa.handle()), vpa.status().name(), vpa.createdAt());
    }

    private String normalizeHandle(String handle) {
        return handle.trim().toLowerCase(Locale.ROOT);
    }

    private void validateHandle(String handle) {
        // strict: name@bank, lowercase alnum . _ - ; no leading/trailing separator segments.
        if (!handle.matches("^[a-z0-9](?:[a-z0-9._-]{1,62}[a-z0-9])?@[a-z0-9](?:[a-z0-9.-]{0,61}[a-z0-9])?$")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION_FAILED, "Invalid VPA handle");
        }
        if (handle.length() > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION_FAILED, "Invalid VPA handle");
        }
    }

    private String maskHandle(String handle) {
        int at = handle.indexOf('@');
        if (at <= 1) {
            return "***" + handle.substring(Math.max(at, 0));
        }
        String name = handle.substring(0, at);
        String domain = handle.substring(at);
        int visible = Math.min(2, name.length() - 1);
        return name.substring(0, visible) + "***" + domain;
    }

    private ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, message);
    }

    private AccountResponse toResponse(Account account) {
        return new AccountResponse(account.id(), account.userId(), account.accountType().name(), account.status().name(),
                account.currency(), account.createdAt());
    }

    private VpaResponse toResponse(Vpa vpa) {
        return new VpaResponse(vpa.id(), vpa.accountId(), vpa.handle(), vpa.status().name(), vpa.createdAt());
    }
}
