package com.transactionplatform.banking.repository;

import com.transactionplatform.banking.entity.LedgerEntry;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface LedgerEntryRepository
        extends JpaRepository<LedgerEntry, UUID> {

    List<LedgerEntry> findByTransfer_Id(UUID transferId);

    List<LedgerEntry> findByAccount_IdOrderByCreatedAtDesc(
            UUID accountId
    );
}