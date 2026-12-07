package com.banking.bankingsystem.config;

import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.enums.AccountStatus;
import com.banking.bankingsystem.enums.AccountType;
import com.banking.bankingsystem.enums.CustomerStatus;
import com.banking.bankingsystem.enums.UserRole;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.repository.CustomerRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class DataInitializer implements ApplicationRunner {

    private final CustomerRepository customerRepository;
    private final AccountRepository accountRepository;
    private final PasswordEncoder passwordEncoder;

    private static final String BROKEN_PLACEHOLDER_HASH = "$2a$10$7EqJtq98hPqEX7fNZaFWoO5f7s9Y1Q8G2x3K4L5M6N7O8P9Q0R1S2";

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        ensureDefaultAdmins();
        normalizeSeededPasswords();
        ensureIsolatedBenchmarkAccounts();
    }

    private void ensureDefaultAdmins() {
        ensureAdminUser("CUST000", "System Admin", "admin@bankingsystem.com", "9000000000", "Admin@123");
        ensureAdminUser("ADMIN001", "System Admin", "admin@banking.com", "9000000001", "admin@123");
    }

    private void ensureAdminUser(String defaultId, String fullName, String email, String defaultPhone, String rawPassword) {
        Customer admin = customerRepository.findByEmailIgnoreCase(email)
                .or(() -> customerRepository.findById(defaultId))
                .orElseGet(() -> {
                    String phone = customerRepository.existsByPhone(defaultPhone)
                            ? "9" + String.format("%09d", Math.abs(email.hashCode()) % 1000000000)
                            : defaultPhone;
                    return Customer.builder()
                            .customerId(defaultId)
                            .fullName(fullName)
                            .email(email)
                            .phone(phone)
                            .role(UserRole.ADMIN)
                            .status(CustomerStatus.ACTIVE)
                            .kycStatus("VERIFIED")
                            .isTest(false)
                            .build();
                });

        String currentHash = admin.getPasswordHash();
        if (currentHash == null || !isBcryptHash(currentHash)
                || BROKEN_PLACEHOLDER_HASH.equals(currentHash)
                || !passwordEncoder.matches(rawPassword, currentHash)) {
            admin.setPasswordHash(passwordEncoder.encode(rawPassword));
        }
        admin.setRole(UserRole.ADMIN);
        admin.setStatus(CustomerStatus.ACTIVE);
        admin.setKycStatus("VERIFIED");
        admin.setTest(false);
        customerRepository.save(admin);
    }

    private boolean isBcryptHash(String hash) {
        return hash != null && (hash.startsWith("$2a$") || hash.startsWith("$2b$") || hash.startsWith("$2y$"));
    }

    private void normalizeSeededPasswords() {
        List<Customer> all = customerRepository.findAll();
        boolean changed = false;
        for (Customer c : all) {
            String hash = c.getPasswordHash();
            if (hash == null || !isBcryptHash(hash) || BROKEN_PLACEHOLDER_HASH.equals(hash)) {
                String raw = (hash != null && !hash.isBlank() && !BROKEN_PLACEHOLDER_HASH.equals(hash))
                        ? hash
                        : (c.getRole() == UserRole.ADMIN ? "Admin@123" : "Pass@123");
                c.setPasswordHash(passwordEncoder.encode(raw));
                changed = true;
            }
        }
        if (changed) {
            customerRepository.saveAll(all);
            log.info("Encoded seeded user passwords with BCrypt");
        }
    }

    private void ensureIsolatedBenchmarkAccounts() {
        String perfCustomerId = "CUST-PERF-TEST";
        Customer perfCustomer = customerRepository.findById(perfCustomerId).orElseGet(() ->
                customerRepository.save(Customer.builder()
                        .customerId(perfCustomerId)
                        .fullName("Benchmark System Pool")
                        .email("perf-pool@internal.local")
                        .phone("9999999999")
                        .passwordHash(passwordEncoder.encode("DisabledPerfAccount!2026"))
                        .role(UserRole.CUSTOMER)
                        .status(CustomerStatus.ACTIVE)
                        .kycStatus("VERIFIED")
                        .isTest(true)
                        .build())
        );

        List<Account> toCreate = new ArrayList<>();
        for (int i = 1; i <= 60; i++) {
            String accId = String.format("PERF-ACC-%03d", i);
            if (!accountRepository.existsById(accId)) {
                toCreate.add(Account.builder()
                        .accountId(accId)
                        .customer(perfCustomer)
                        .accountType(i % 2 == 0 ? AccountType.CURRENT : AccountType.SAVINGS)
                        .balance(new BigDecimal("1000000.0000"))
                        .status(AccountStatus.ACTIVE)
                        .isTest(true)
                        .version(0L)
                        .build());
            }
        }
        for (int i = 1; i <= 2; i++) {
            String frzId = String.format("PERF-FRZ-%03d", i);
            if (!accountRepository.existsById(frzId)) {
                toCreate.add(Account.builder()
                        .accountId(frzId)
                        .customer(perfCustomer)
                        .accountType(AccountType.SAVINGS)
                        .balance(new BigDecimal("5000.0000"))
                        .status(AccountStatus.FROZEN)
                        .isTest(true)
                        .version(0L)
                        .build());
            }
        }
        if (!toCreate.isEmpty()) {
            accountRepository.saveAll(toCreate);
            log.info("Provisioned {} isolated benchmark accounts for 50k performance testing", toCreate.size());
        }
    }
}
