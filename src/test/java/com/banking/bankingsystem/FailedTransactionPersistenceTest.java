package com.banking.bankingsystem;

import com.banking.bankingsystem.dto.request.TransactionRequest;
import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.entity.FailedTransaction;
import com.banking.bankingsystem.entity.Transaction;
import com.banking.bankingsystem.enums.*;
import com.banking.bankingsystem.exception.InsufficientBalanceException;
import com.banking.bankingsystem.exception.InvalidTransactionException;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.repository.CustomerRepository;
import com.banking.bankingsystem.repository.FailedTransactionRepository;
import com.banking.bankingsystem.repository.TransactionRepository;
import com.banking.bankingsystem.service.TransactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class FailedTransactionPersistenceTest {

    @Autowired private TransactionService transactionService;
    @Autowired private AccountRepository accountRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private FailedTransactionRepository failedTransactionRepository;

    private String activeAccountId;
    private String frozenAccountId;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        Customer c = new Customer();
        c.setCustomerId("CUST-FAIL-" + suffix);
        c.setFullName("Failure Audit User");
        c.setEmail("fail_" + suffix.toLowerCase() + "@bank.com");
        c.setPhone("88888" + suffix.substring(0, 5));
        c.setPasswordHash("$2a$10$dummyTestHashValueForJUnit");
        customerRepository.save(c);

        activeAccountId = "ACC-ACT-" + suffix;
        Account active = new Account();
        active.setAccountId(activeAccountId);
        active.setCustomer(c);
        active.setAccountType(AccountType.SAVINGS);
        active.setBalance(new BigDecimal("500.00"));
        active.setStatus(AccountStatus.ACTIVE);
        accountRepository.save(active);

        frozenAccountId = "ACC-FRZ-" + suffix;
        Account frozen = new Account();
        frozen.setAccountId(frozenAccountId);
        frozen.setCustomer(c);
        frozen.setAccountType(AccountType.SAVINGS);
        frozen.setBalance(new BigDecimal("1000.00"));
        frozen.setStatus(AccountStatus.FROZEN);
        accountRepository.save(frozen);
    }

    @Test
    void shouldPersistFailedTransactionInIsolatedTxOnInsufficientBalance() {
        String txId = "TX-FAIL-" + UUID.randomUUID();
        TransactionRequest req = TransactionRequest.builder()
                .transactionId(txId)
                .type(TransactionType.WITHDRAWAL)
                .sourceAccountId(activeAccountId)
                .amount(new BigDecimal("2500.00"))
                .channel(ChannelType.WEB)
                .build();

        assertThrows(InsufficientBalanceException.class, () -> transactionService.processTransaction(req));

        Transaction savedTx = transactionRepository.findByTransactionId(txId).orElseThrow();
        assertEquals(TransactionStatus.FAILED, savedTx.getStatus());

        FailedTransaction failure = failedTransactionRepository.findByTransactionId(txId).orElseThrow();
        assertEquals("INSUFFICIENT_BALANCE", failure.getErrorCategory());
    }

    @Test
    void shouldPersistRejectedTransactionInIsolatedTxOnFrozenAccount() {
        String txId = "TX-REJ-" + UUID.randomUUID();
        TransactionRequest req = TransactionRequest.builder()
                .transactionId(txId)
                .type(TransactionType.DEPOSIT)
                .destinationAccountId(frozenAccountId)
                .amount(new BigDecimal("100.00"))
                .channel(ChannelType.WEB)
                .build();

        assertThrows(InvalidTransactionException.class, () -> transactionService.processTransaction(req));

        Transaction savedTx = transactionRepository.findByTransactionId(txId).orElseThrow();
        assertEquals(TransactionStatus.REJECTED, savedTx.getStatus());

        FailedTransaction failure = failedTransactionRepository.findByTransactionId(txId).orElseThrow();
        assertEquals("VALIDATION_ERROR", failure.getErrorCategory());
    }
}