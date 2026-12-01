package com.banking.bankingsystem;

import com.banking.bankingsystem.dto.request.TransactionRequest;
import com.banking.bankingsystem.dto.response.TransactionResponse;
import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.enums.AccountStatus;
import com.banking.bankingsystem.enums.AccountType;
import com.banking.bankingsystem.enums.ChannelType;
import com.banking.bankingsystem.enums.TransactionType;
import com.banking.bankingsystem.exception.DuplicateTransactionException;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.repository.CustomerRepository;
import com.banking.bankingsystem.service.TransactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class DuplicateTransactionIdempotencyTest {

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CustomerRepository customerRepository;

    private String testAccountId;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        String custId = "CUST-IDEMP-" + suffix;
        testAccountId = "ACC-IDEMP-" + suffix;

        Customer c = new Customer();
        c.setCustomerId(custId);
        c.setFullName("Idempotency Test User");
        c.setEmail("idemp_" + suffix.toLowerCase() + "@bank.com");
        c.setPhone("99999" + suffix.substring(0, 5)); c.setPasswordHash("$2a$10$dummyTestHashValueForJUnit");
        customerRepository.save(c);

        Account acc = new Account();
        acc.setAccountId(testAccountId);
        acc.setCustomer(c);
        acc.setAccountType(AccountType.SAVINGS);
        acc.setBalance(new BigDecimal("1000.00"));
        acc.setStatus(AccountStatus.ACTIVE);
        accountRepository.save(acc);
    }

    @Test
    void shouldRejectSequentialDuplicateTransactionIdAndPreserveBalance() {
        String txId = "TX-IDEMP-SEQ-" + UUID.randomUUID();
        TransactionRequest req = TransactionRequest.builder()
                .transactionId(txId)
                .type(TransactionType.DEPOSIT)
                .destinationAccountId(testAccountId)
                .amount(new BigDecimal("500.00"))
                .channel(ChannelType.WEB)
                .build();

        TransactionResponse first = transactionService.processTransaction(req);
        assertEquals(0, new BigDecimal("1500.00").compareTo(first.getUpdatedDestinationBalance()));

        assertThrows(DuplicateTransactionException.class, () -> transactionService.processTransaction(req));

        Account finalAcc = accountRepository.findById(testAccountId).orElseThrow();
        assertEquals(0, new BigDecimal("1500.00").compareTo(finalAcc.getBalance()),
                "Balance must only be credited once for duplicate transactionId");
    }

    @Test
    void shouldAllowOnlyOneExecutionUnderConcurrentDuplicateSubmissions() throws InterruptedException {
        String txId = "TX-IDEMP-CONC-" + UUID.randomUUID();
        int threads = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch doneGate = new CountDownLatch(threads);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger duplicateCount = new AtomicInteger(0);

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    startGate.await();
                    TransactionRequest req = TransactionRequest.builder()
                            .transactionId(txId)
                            .type(TransactionType.WITHDRAWAL)
                            .sourceAccountId(testAccountId)
                            .amount(new BigDecimal("200.00"))
                            .channel(ChannelType.WEB)
                            .build();
                    transactionService.processTransaction(req);
                    successCount.incrementAndGet();
                } catch (DuplicateTransactionException e) {
                    duplicateCount.incrementAndGet();
                } catch (Exception ignored) {
                } finally {
                    doneGate.countDown();
                }
            });
        }

        startGate.countDown();
        doneGate.await();
        pool.shutdown();

        assertEquals(1, successCount.get(), "Exactly one concurrent request with same transactionId must succeed");
        assertEquals(threads - 1, duplicateCount.get(), "All other duplicate concurrent requests must fail");

        Account finalAcc = accountRepository.findById(testAccountId).orElseThrow();
        assertEquals(0, new BigDecimal("800.00").compareTo(finalAcc.getBalance()),
                "Balance must be debited only once");
    }
}
