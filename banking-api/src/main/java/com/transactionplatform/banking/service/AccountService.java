package com.transactionplatform.banking.service;

import com.transactionplatform.banking.dto.AccountResponse;
import com.transactionplatform.banking.entity.Account;
import com.transactionplatform.banking.exception.AccountNotFoundException;
import com.transactionplatform.banking.repository.AccountRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class AccountService {

    private final AccountRepository accountRepository;

    public AccountService(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Transactional(readOnly = true)
    public AccountResponse getAccount(
            UUID accountId,
            String authenticatedEmail) {

        Account account = accountRepository
                .findByIdAndOwner_Email(
                        accountId,
                        authenticatedEmail
                )
                .orElseThrow(() ->
                        new AccountNotFoundException(accountId));

        return new AccountResponse(
                account.getId(),
                account.getBalanceCents(),
                account.getCurrency(),
                account.getCreatedAt()
        );
    }
}