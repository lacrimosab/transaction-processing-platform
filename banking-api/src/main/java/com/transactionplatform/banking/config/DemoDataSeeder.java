package com.transactionplatform.banking.config;

import com.transactionplatform.banking.entity.Account;
import com.transactionplatform.banking.entity.BankUser;
import com.transactionplatform.banking.repository.AccountRepository;
import com.transactionplatform.banking.repository.BankUserRepository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("dev")
public class DemoDataSeeder implements ApplicationRunner {

    private final BankUserRepository userRepository;
    private final AccountRepository accountRepository;
    private final String demoPassword;

    private final BCryptPasswordEncoder passwordEncoder =
            new BCryptPasswordEncoder();

    public DemoDataSeeder(
            BankUserRepository userRepository,
            AccountRepository accountRepository,
            @Value("${DEMO_USER_PASSWORD}") String demoPassword) {

        this.userRepository = userRepository;
        this.accountRepository = accountRepository;
        this.demoPassword = demoPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {

        seedUser("aidana@example.test", 50_000);
        seedUser("arsen@example.test", 30_000);
        seedUser("aldiyar@example.test", 20_000);
    }

    private void seedUser(String email, long openingBalanceCents) {

        BankUser user = userRepository.findByEmail(email)
                .orElseGet(() -> userRepository.save(
                        new BankUser(
                                email,
                                passwordEncoder.encode(demoPassword)
                        )
                ));

        if (!accountRepository.existsByOwner_Id(user.getId())) {
            accountRepository.save(
                    new Account(user, openingBalanceCents)
            );
        }
    }
}

