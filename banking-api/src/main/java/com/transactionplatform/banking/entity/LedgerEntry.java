package com.transactionplatform.banking.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "ledger_entries", schema = "banking")
public class LedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "transfer_id",
            nullable = false,
            updatable = false
    )
    private Transfer transfer;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "account_id",
            nullable = false,
            updatable = false
    )
    private Account account;

    @Column(
            name = "amount_cents",
            nullable = false,
            updatable = false
    )
    private long amountCents;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LedgerEntry() {}

    private LedgerEntry(
            Transfer transfer,
            Account account,
            long amountCents) {

        if (amountCents == 0) {
            throw new IllegalArgumentException(
                    "Ledger entry amount cannot be zero");
        }

        this.transfer = Objects.requireNonNull(transfer);
        this.account = Objects.requireNonNull(account);
        this.amountCents = amountCents;
        this.createdAt = Instant.now();
    }

    public static LedgerEntry debit(Transfer transfer) {

        return new LedgerEntry(
                transfer,
                transfer.getSourceAccount(),
                -transfer.getAmountCents()
        );
    }

    public static LedgerEntry credit(Transfer transfer) {

        return new LedgerEntry(
                transfer,
                transfer.getTargetAccount(),
                transfer.getAmountCents()
        );
    }

    public UUID getId() {
        return id;
    }

    public Transfer getTransfer() {
        return transfer;
    }

    public Account getAccount() {
        return account;
    }

    public long getAmountCents() {
        return amountCents;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}