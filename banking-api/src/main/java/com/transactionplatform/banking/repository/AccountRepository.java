package com.transactionplatform.banking.repository;

import com.transactionplatform.banking.entity.Account;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;
import java.util.Optional;
import jakarta.persistence.LockModeType;

public interface AccountRepository
        extends JpaRepository<Account, UUID> {

    List<Account> findByOwner_Id(UUID ownerId);

    boolean existsByOwner_Id(UUID ownerId);

    Optional<Account> findByIdAndOwner_Email(
        UUID accountId,
        String email
    );

    boolean existsByIdAndOwner_Email(
            UUID accountId,
            String email
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.id = :id")
    Optional<Account> findByIdForUpdate(
            @Param("id") UUID id
    );
}