package com.banking.bankingsystem;

import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.enums.AccountStatus;
import com.banking.bankingsystem.enums.AccountType;
import com.banking.bankingsystem.enums.UserRole;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.repository.CustomerRepository;
import com.banking.bankingsystem.service.ConcurrencySimulationService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
public class LargeVolumeTransactionBenchmarkTest {

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private ConcurrencySimulationService simulationService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Test
    public void runFiftyThousandPlusMultiThreadBenchmark() throws Exception {
        Customer cust = customerRepository.findById("CUST-BM-01").orElse(null);
        if (cust == null) {
            cust = customerRepository.save(Customer.builder()
                    .customerId("CUST-BM-01")
                    .fullName("Benchmark Customer")
                    .email("benchmark@newgenbank.in")
                    .phone("9000090001")
                    .passwordHash("bcryptDummyHashValueForBenchmark")
                    .role(UserRole.CUSTOMER)
                    .kycStatus("VERIFIED")
                    .build());
        }

        for (String accId : new String[]{"ACC1001", "ACC1002", "ACC2004", "ACC3001"}) {
            Account acc = accountRepository.findById(accId).orElse(null);
            if (acc == null) {
                acc = Account.builder()
                        .accountId(accId)
                        .customer(cust)
                        .accountType(AccountType.SAVINGS)
                        .status(AccountStatus.ACTIVE)
                        .version(0L)
                        .build();
            }
            acc.setBalance(new BigDecimal("500000.0000"));
            acc.setStatus(AccountStatus.ACTIVE);
            accountRepository.save(acc);
        }

        Account frozen = accountRepository.findById("ACC4001").orElse(null);
        if (frozen == null) {
            frozen = Account.builder()
                    .accountId("ACC4001")
                    .customer(cust)
                    .accountType(AccountType.CURRENT)
                    .status(AccountStatus.FROZEN)
                    .version(0L)
                    .build();
        }
        frozen.setBalance(new BigDecimal("5000.0000"));
        frozen.setStatus(AccountStatus.FROZEN);
        accountRepository.save(frozen);

        int[] threadCounts = {1, 5, 10, 20};
        int txPerPool = 50000;
        int grandTotal = 0;

        System.out.println("\n================ 50,000+ MULTI-THREAD BENCHMARK (1, 5, 10, 20 THREADS) ================");
        System.out.printf("%-10s | %-12s | %-12s | %-10s | %-10s | %-12s | %-10s%n",
                "Threads", "Total Tx", "Total Time", "Success", "Failed", "TPS", "Balanced");
        System.out.println("---------------------------------------------------------------------------------------");

        for (int threads : threadCounts) {
            Map<String, Object> result = simulationService.simulateMixed50kBenchmark(threads, txPerPool);
            @SuppressWarnings("unchecked")
            Map<String, Object> breakdown = (Map<String, Object>) result.get("successfulBreakdown");

            int totalTx = (int) result.get("totalTransactions");
            long timeMs = (long) result.get("totalTimeMs");
            int success = (int) breakdown.get("totalSuccess");
            int failed = (int) result.get("failedAndRolledBackTotal");
            double tps = (double) result.get("throughputTPS");
            boolean balanced = (boolean) result.get("ledgerZeroCorruptionVerified");

            grandTotal += totalTx;
            assertTrue(balanced, "Zero ledger corruption must hold for " + threads + " threads");

            System.out.printf("%-10d | %-12d | %-10d ms | %-10d | %-10d | %-12.2f | %-10s%n",
                    threads, totalTx, timeMs, success, failed, tps, balanced);
        }

        long startQuery = System.currentTimeMillis();
        Long dbRowCount = entityManager.createQuery("SELECT COUNT(t) FROM Transaction t", Long.class).getSingleResult();
        long queryMs = System.currentTimeMillis() - startQuery;

        System.out.println("=======================================================================================");
        System.out.println("GRAND TOTAL BENCHMARK TRANSACTIONS: " + grandTotal + " | DB LEDGER ROWS: " + dbRowCount + " | COUNT QUERY: " + queryMs + " ms\n");
        assertTrue(grandTotal >= 50000);
    }
}
