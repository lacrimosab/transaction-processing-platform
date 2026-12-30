package com.transactionplatform.banking.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "accounts", schema = "banking")
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private BankUser owner;

    @Column(name = "opening_balance_cents", nullable = false, updatable = false)
    private long openingBalanceCents;

    @Column(name = "balance_cents", nullable = false)
    private long balanceCents;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Account() {}

    public Account(BankUser owner, long openingBalanceCents) {

        if (openingBalanceCents < 0) {
            throw new IllegalArgumentException(
                    "Opening balance cannot be negative");
        }

        this.owner = Objects.requireNonNull(owner);
        this.openingBalanceCents = openingBalanceCents;
        this.balanceCents = openingBalanceCents;
        this.currency = "EUR";
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public BankUser getOwner() {
        return owner;
    }

    public long getOpeningBalanceCents() {
        return openingBalanceCents;
    }

    public long getBalanceCents() {
        return balanceCents;
    }

    public String getCurrency() {
        return currency;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}