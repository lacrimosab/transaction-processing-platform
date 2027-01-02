package com.transactionplatform.banking.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "transfers", schema = "banking")
public class Transfer {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "requested_by",
            nullable = false,
            updatable = false
    )
    private BankUser requestedBy;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "source_account_id",
            nullable = false,
            updatable = false
    )
    private Account sourceAccount;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "target_account_id",
            nullable = false,
            updatable = false
    )
    private Account targetAccount;

    @Column(
            name = "amount_cents",
            nullable = false,
            updatable = false
    )
    private long amountCents;

    @Column(
            name = "idempotency_key",
            nullable = false,
            length = 128,
            updatable = false
    )
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TransferStatus status;

    @Column(name = "risk_score", precision = 6, scale = 5)
    private BigDecimal riskScore;

    @Column(name = "decline_reason", columnDefinition = "text")
    private String declineReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Transfer() {}

    public Transfer(
            BankUser requestedBy,
            Account sourceAccount,
            Account targetAccount,
            long amountCents,
            String idempotencyKey) {

        this.requestedBy = Objects.requireNonNull(requestedBy);
        this.sourceAccount = Objects.requireNonNull(sourceAccount);
        this.targetAccount = Objects.requireNonNull(targetAccount);

        if (amountCents <= 0) {
            throw new IllegalArgumentException(
                    "Transfer amount must be positive");
        }

        if (Objects.equals(
                sourceAccount.getId(),
                targetAccount.getId())) {

            throw new IllegalArgumentException(
                    "Source and target accounts must differ");
        }

        if (idempotencyKey == null
                || idempotencyKey.isBlank()
                || idempotencyKey.length() > 128) {

            throw new IllegalArgumentException(
                    "Invalid idempotency key");
        }

        this.amountCents = amountCents;
        this.idempotencyKey = idempotencyKey;
        this.status = TransferStatus.PENDING;
        this.createdAt = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);
    }

    public UUID getId() {
        return id;
    }

    public BankUser getRequestedBy() {
        return requestedBy;
    }

    public Account getSourceAccount() {
        return sourceAccount;
    }

    public Account getTargetAccount() {
        return targetAccount;
    }

    public long getAmountCents() {
        return amountCents;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public TransferStatus getStatus() {
        return status;
    }

    public BigDecimal getRiskScore() {
        return riskScore;
    }

    public String getDeclineReason() {
        return declineReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void markCompleted() {

        if (status != TransferStatus.PENDING) {
            throw new IllegalStateException(
                    "Only pending transfers can be completed");
        }

        status = TransferStatus.COMPLETED;
    }
}