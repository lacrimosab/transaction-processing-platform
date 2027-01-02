package com.transactionplatform.banking.service;

import com.transactionplatform.banking.dto.TransferRequest;
import com.transactionplatform.banking.dto.TransferResponse;

import com.transactionplatform.banking.entity.Account;
import com.transactionplatform.banking.entity.BankUser;
import com.transactionplatform.banking.entity.LedgerEntry;
import com.transactionplatform.banking.entity.Transfer;

import com.transactionplatform.banking.exception.AccountNotFoundException;
import com.transactionplatform.banking.exception.TransferConflictException;
import com.transactionplatform.banking.exception.TransferNotFoundException;

import com.transactionplatform.banking.repository.AccountRepository;
import com.transactionplatform.banking.repository.BankUserRepository;
import com.transactionplatform.banking.repository.LedgerEntryRepository;
import com.transactionplatform.banking.repository.TransferRepository;

import org.hibernate.exception.ConstraintViolationException;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.util.List;
import java.util.UUID;
import java.util.Optional;

@Service
public class TransferService {

    private final AccountRepository accountRepository;
    private final BankUserRepository userRepository;
    private final TransferRepository transferRepository;
    private final LedgerEntryRepository ledgerEntryRepository;

    public TransferService(
            AccountRepository accountRepository,
            BankUserRepository userRepository,
            TransferRepository transferRepository,
            LedgerEntryRepository ledgerEntryRepository) {

        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.transferRepository = transferRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransferExecutionResult executeTransfer(
            TransferRequest request,
            String idempotencyKey,
            String authenticatedEmail) {

        BankUser requester = userRepository
                .findByEmail(authenticatedEmail)
                .orElseThrow(() ->
                        new UsernameNotFoundException(
                                "Authenticated user not found"));

        Optional<Transfer> existing = transferRepository
                .findByRequestedBy_IdAndIdempotencyKey(
                        requester.getId(),
                        idempotencyKey
                );

        if (existing.isPresent()) {
            return replayOrReject(existing.get(), request);
        }

        UUID sourceId = request.sourceAccountId();
        UUID targetId = request.targetAccountId();

        if (!accountRepository.existsByIdAndOwner_Email(
                sourceId, authenticatedEmail)) {

            throw new AccountNotFoundException(sourceId);
    }

        // Acquire account locks in deterministic UUID order.
        boolean sourceFirst = sourceId.compareTo(targetId) < 0;

        UUID firstId = sourceFirst ? sourceId : targetId;
        UUID secondId = sourceFirst ? targetId : sourceId;

        Account firstAccount = lockAccount(firstId);
        Account secondAccount = lockAccount(secondId);

        Account source = sourceFirst
                ? firstAccount : secondAccount;

        Account target = sourceFirst
                ? secondAccount : firstAccount;

        if (!source.getOwner().getId().equals(requester.getId())) {
            throw new AccountNotFoundException(sourceId);
        }

        // Check again after acquiring the locks.
        existing = transferRepository
                .findByRequestedBy_IdAndIdempotencyKey(
                        requester.getId(),
                        idempotencyKey
                );

        if (existing.isPresent()) {
            return replayOrReject(existing.get(), request);
        }

        Transfer transfer = createPendingTransfer(
                requester,
                source,
                target,
                request.amountCents(),
                idempotencyKey
        );

        source.debit(transfer.getAmountCents());
        target.credit(transfer.getAmountCents());

        ledgerEntryRepository.saveAll(List.of(
                LedgerEntry.debit(transfer),
                LedgerEntry.credit(transfer)
        ));

        transfer.markCompleted();

        return new TransferExecutionResult(
                toResponse(transfer),
                false
        );
    }

    @Transactional(readOnly = true)
    public TransferResponse getTransfer(
            UUID transferId,
            String authenticatedEmail) {

        Transfer transfer = transferRepository
                .findByIdAndRequestedBy_Email(
                        transferId,
                        authenticatedEmail
                )
                .orElseThrow(() ->
                        new TransferNotFoundException(transferId));

        return toResponse(transfer);
    }

    private Account lockAccount(UUID accountId) {

        return accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() ->
                        new AccountNotFoundException(accountId));
    }

    private Transfer createPendingTransfer(
            BankUser requester,
            Account source,
            Account target,
            long amountCents,
            String idempotencyKey) {

        try {
            return transferRepository.saveAndFlush(
                    new Transfer(
                            requester,
                            source,
                            target,
                            amountCents,
                            idempotencyKey
                    )
            );
        } catch (DataIntegrityViolationException exception) {

            Throwable cause = exception;

            while (cause != null) {

                if (cause instanceof ConstraintViolationException violation
                        && "unique_idempotency_key".equals(
                                violation.getConstraintName())) {

                    throw new TransferConflictException(
                            "Idempotency key already used");
                }

                cause = cause.getCause();
            }

            throw exception;
        }
    }

    private TransferResponse toResponse(Transfer transfer) {

        return new TransferResponse(
                transfer.getId(),
                transfer.getSourceAccount().getId(),
                transfer.getTargetAccount().getId(),
                transfer.getAmountCents(),
                transfer.getStatus(),
                transfer.getCreatedAt()
        );
    }

    private TransferExecutionResult replayOrReject(
            Transfer existing,
            TransferRequest request) {

        boolean sameSource = existing.getSourceAccount()
                .getId()
                .equals(request.sourceAccountId());

        boolean sameTarget = existing.getTargetAccount()
                .getId()
                .equals(request.targetAccountId());

        boolean sameAmount = existing.getAmountCents()
                == request.amountCents();

        if (!sameSource || !sameTarget || !sameAmount) {

            throw new TransferConflictException(
                    "Idempotency key already used with "
                    + "different transfer details"
            );
        }

        return new TransferExecutionResult(
                toResponse(existing),
                true
        );
    }
}