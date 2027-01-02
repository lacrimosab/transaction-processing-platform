package com.transactionplatform.banking.controller;

import com.transactionplatform.banking.dto.AccountResponse;
import com.transactionplatform.banking.service.AccountService;
import com.transactionplatform.banking.dto.LedgerEntryResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;

import org.springframework.web.bind.annotation.*;

import java.util.UUID;
import java.util.List;
import java.security.Principal;

@RestController
@RequestMapping("/accounts")
@SecurityRequirement(name = "basicAuth")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @GetMapping("/{id}")
    public AccountResponse getAccount(
            @PathVariable("id") UUID id,
            Principal principal) {

        return accountService.getAccount(
                id,
                principal.getName()
        );
    }

    @GetMapping("/{id}/transactions")
    public List<LedgerEntryResponse> getTransactionHistory(
            @PathVariable("id") UUID id,
            Principal principal) {

        return accountService.getTransactionHistory(
                id,
                principal.getName()
        );
    }
}
