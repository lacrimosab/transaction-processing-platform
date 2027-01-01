package com.transactionplatform.banking.dto;

import com.transactionplatform.banking.entity.TransferStatus;

import java.time.Instant;
import java.util.UUID;

public record TransferResponse(
        UUID id,
        UUID sourceAccountId,
        UUID targetAccountId,
        long amountCents,
        TransferStatus status,
        Instant createdAt
) {}