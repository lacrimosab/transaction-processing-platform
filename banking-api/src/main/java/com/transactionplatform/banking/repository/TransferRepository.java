package com.transactionplatform.banking.repository;

import com.transactionplatform.banking.entity.Transfer;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface TransferRepository
        extends JpaRepository<Transfer, UUID> {

    Optional<Transfer> findByIdAndRequestedBy_Email(
            UUID transferId,
            String email
    );

    Optional<Transfer> findByRequestedBy_IdAndIdempotencyKey(
            UUID userId,
            String idempotencyKey
    );
}