package com.transactionplatform.banking.repository;

import com.transactionplatform.banking.entity.BankUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface BankUserRepository
        extends JpaRepository<BankUser, UUID> {

    Optional<BankUser> findByEmail(String email);
}