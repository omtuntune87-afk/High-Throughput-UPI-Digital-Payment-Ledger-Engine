package com.upiengine.ledger.account.web;

import java.util.List;
import java.util.UUID;

import com.upiengine.ledger.account.service.AccountService;
import com.upiengine.ledger.account.web.AccountDtos.AccountResponse;
import com.upiengine.ledger.account.web.AccountDtos.CreateAccountRequest;
import com.upiengine.ledger.account.web.AccountDtos.CreateVpaRequest;
import com.upiengine.ledger.account.web.AccountDtos.VpaResponse;
import com.upiengine.ledger.ledger.service.LedgerService;
import com.upiengine.ledger.security.SecurityUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/accounts")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
public class AccountController {

    private final AccountService accounts;
    private final LedgerService ledger;

    public AccountController(AccountService accounts, LedgerService ledger) {
        this.accounts = accounts;
        this.ledger = ledger;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AccountResponse create(@Valid @RequestBody CreateAccountRequest request, Authentication authentication) {
        return accounts.createAccount(principal(authentication).id(), request);
    }

    @GetMapping
    public List<AccountResponse> list(Authentication authentication) {
        return accounts.listAccounts(principal(authentication).id());
    }

    @GetMapping("/{accountId}")
    public AccountResponse get(@PathVariable UUID accountId, Authentication authentication) {
        return accounts.getAccount(principal(authentication).id(), accountId);
    }

    @PostMapping("/{accountId}/vpas")
    @ResponseStatus(HttpStatus.CREATED)
    public VpaResponse createVpa(@PathVariable UUID accountId, @Valid @RequestBody CreateVpaRequest request,
            Authentication authentication) {
        return accounts.createVpa(principal(authentication).id(), accountId, request);
    }

    @GetMapping("/{accountId}/vpas")
    public List<VpaResponse> listVpas(@PathVariable UUID accountId, Authentication authentication) {
        return accounts.listVpas(principal(authentication).id(), accountId);
    }

    @GetMapping("/{accountId}/balance")
    public java.util.Map<String, Object> balance(@PathVariable UUID accountId, Authentication authentication) {
        // ownership check
        accounts.getAccount(principal(authentication).id(), accountId);
        long balancePaise = ledger.getBalanceForUserAccount(accountId);
        return java.util.Map.of("accountId", accountId, "balancePaise", balancePaise, "currency", "INR");
    }

    private SecurityUser principal(Authentication authentication) {
        return (SecurityUser) authentication.getPrincipal();
    }
}
