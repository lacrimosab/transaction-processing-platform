package com.transactionplatform.banking.dto;

import java.time.Instant;
import java.util.UUID;

public record LedgerEntryResponse(
        UUID id,
        UUID transferId,
        long amountCents,
        Instant createdAt
) {}

