package com.transactionplatform.banking.service;

import com.transactionplatform.banking.dto.AccountResponse;
import com.transactionplatform.banking.entity.Account;
import com.transactionplatform.banking.exception.AccountNotFoundException;
import com.transactionplatform.banking.repository.AccountRepository;
import com.transactionplatform.banking.dto.LedgerEntryResponse;
import com.transactionplatform.banking.repository.LedgerEntryRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.util.List;

@Service
public class AccountService {

    private final AccountRepository accountRepository;

    private final LedgerEntryRepository ledgerEntryRepository;

    public AccountService(
            AccountRepository accountRepository,
            LedgerEntryRepository ledgerEntryRepository) {

        this.accountRepository = accountRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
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

    @Transactional(readOnly = true)
    public List<LedgerEntryResponse> getTransactionHistory(
            UUID accountId,
            String authenticatedEmail) {

        if (!accountRepository.existsByIdAndOwner_Email(
                accountId, authenticatedEmail)) {

            throw new AccountNotFoundException(accountId);
        }

        return ledgerEntryRepository
                .findByAccount_IdOrderByCreatedAtDesc(accountId)
                .stream()
                .map(entry -> new LedgerEntryResponse(
                        entry.getId(),
                        entry.getTransfer().getId(),
                        entry.getAmountCents(),
                        entry.getCreatedAt()
                ))
                .toList();
    }
}