package com.transactionplatform.banking.exception;

public class TransferConflictException extends RuntimeException {

    public TransferConflictException(String message) {
        super(message);
    }
}