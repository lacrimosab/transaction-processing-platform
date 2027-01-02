package com.transactionplatform.banking.service;

import com.transactionplatform.banking.dto.TransferResponse;

public record TransferExecutionResult(
        TransferResponse response,
        boolean replayed
) {}