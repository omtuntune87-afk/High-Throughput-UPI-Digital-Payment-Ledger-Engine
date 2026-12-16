package com.upiengine.ledger.account.web;

import com.upiengine.ledger.account.service.AccountService;
import com.upiengine.ledger.account.web.AccountDtos.VpaResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/vpas")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
public class VpaController {

    private final AccountService accounts;

    public VpaController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping("/{handle}")
    public VpaResponse resolve(@PathVariable String handle) {
        return accounts.resolveVpa(handle);
    }
}
