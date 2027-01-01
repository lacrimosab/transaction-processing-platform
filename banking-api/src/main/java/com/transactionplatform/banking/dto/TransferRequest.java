package com.transactionplatform.banking.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

public record TransferRequest(

        @NotNull(message = "Source account ID is required")
        UUID sourceAccountId,

        @NotNull(message = "Target account ID is required")
        UUID targetAccountId,

        @NotNull(message = "Transfer amount is required")
        @Positive(message = "Transfer amount must be positive")
        Long amountCents

) {

    @AssertTrue(message = "Source and target accounts must differ")
    @JsonIgnore
    public boolean isBetweenDifferentAccounts() {

        if (sourceAccountId == null || targetAccountId == null) {
            return true;
        }

        return !sourceAccountId.equals(targetAccountId);
    }
}