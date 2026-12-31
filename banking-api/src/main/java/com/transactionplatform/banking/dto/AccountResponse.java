package com.transactionplatform.banking.dto;

import java.time.Instant;
import java.util.UUID;

public record AccountResponse(
        UUID id,
        long balanceCents,
        String currency,
        Instant createdAt
) {}

