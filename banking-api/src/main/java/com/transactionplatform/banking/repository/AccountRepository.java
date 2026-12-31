package com.transactionplatform.banking.repository;

import com.transactionplatform.banking.entity.Account;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;
import java.util.Optional;

public interface AccountRepository
        extends JpaRepository<Account, UUID> {

    List<Account> findByOwner_Id(UUID ownerId);

    boolean existsByOwner_Id(UUID ownerId);

    Optional<Account> findByIdAndOwner_Email(
        UUID accountId,
        String email
    );
}