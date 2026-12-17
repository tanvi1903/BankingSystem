package com.banking.bankingsystem.unit;

import com.banking.bankingsystem.dto.request.TransactionRequest;
import com.banking.bankingsystem.dto.response.TransactionResponse;
import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.entity.Transaction;
import com.banking.bankingsystem.enums.*;
import com.banking.bankingsystem.exception.AccountNotFoundException;
import com.banking.bankingsystem.exception.DuplicateTransactionException;
import com.banking.bankingsystem.exception.InsufficientBalanceException;
import com.banking.bankingsystem.exception.InvalidTransactionException;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.repository.TransactionRepository;
import com.banking.bankingsystem.service.AuditService;
import com.banking.bankingsystem.service.TransactionServiceImpl;
import com.banking.bankingsystem.service.TransactionalLedgerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TransactionServiceImplUnitTest {

    @Mock private AccountRepository accountRepository;
    @Mock private TransactionRepository transactionRepository;
    @Mock private AuditService auditService;
    @Mock private PlatformTransactionManager transactionManager;

    private TransactionServiceImpl transactionService;
    private Customer activeCustomer;
    private Account accA;
    private Account accB;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        lenient().when(transactionRepository.saveAndFlush(any(Transaction.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        lenient().when(accountRepository.save(any(Account.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        transactionService = new TransactionServiceImpl(
                accountRepository, transactionRepository, auditService, transactionManager);

        activeCustomer = Customer.builder()
                .customerId("CUST001")
                .fullName("Tanvi Juneja")
                .email("tanvi@bankingsystem.com")
                .phone("9876543210")
                .role(UserRole.CUSTOMER)
                .status(CustomerStatus.ACTIVE)
                .build();

        accA = Account.builder()
                .accountId("ACC1001")
                .customer(activeCustomer)
                .accountType(AccountType.SAVINGS)
                .balance(new BigDecimal("1000.00"))
                .status(AccountStatus.ACTIVE)
                .isTest(false)
                .build();

        accB = Account.builder()
                .accountId("ACC1002")
                .customer(activeCustomer)
                .accountType(AccountType.CURRENT)
                .balance(new BigDecimal("500.00"))
                .status(AccountStatus.ACTIVE)
                .isTest(false)
                .build();
    }

    @Test
    void depositUpdatesBalanceAndRecordsSuccessAudit() {
        when(transactionRepository.existsByTransactionId("TX-DEP-1")).thenReturn(false);
        when(accountRepository.findByIdForUpdate("ACC1001")).thenReturn(Optional.of(accA));

        TransactionRequest req = TransactionRequest.builder()
                .transactionId("TX-DEP-1")
                .type(TransactionType.DEPOSIT)
                .destinationAccountId("ACC1001")
                .amount(new BigDecimal("250.00"))
                .channel(ChannelType.WEB)
                .build();

        TransactionResponse res = transactionService.processTransaction(req);

        assertEquals(TransactionStatus.SUCCESS, res.getStatus());
        assertEquals(0, new BigDecimal("1250.00").compareTo(accA.getBalance()));
        verify(auditService).recordSuccessAudit(eq("TX-DEP-1"), eq(new BigDecimal("1000.00")), eq(new BigDecimal("1250.00")), anyLong());
    }

    @Test
    void withdrawalFailsWhenInsufficientBalanceAndAuditsFailure() {
        when(transactionRepository.existsByTransactionId("TX-WDR-FAIL")).thenReturn(false);
        when(accountRepository.findByIdForUpdate("ACC1001")).thenReturn(Optional.of(accA));

        TransactionRequest req = TransactionRequest.builder()
                .transactionId("TX-WDR-FAIL")
                .type(TransactionType.WITHDRAWAL)
                .sourceAccountId("ACC1001")
                .amount(new BigDecimal("5000.00"))
                .channel(ChannelType.ATM)
                .build();

        assertThrows(InsufficientBalanceException.class, () -> transactionService.processTransaction(req));
        assertEquals(0, new BigDecimal("1000.00").compareTo(accA.getBalance()));
        verify(auditService).recordFailureInNewTx(eq(req), eq(TransactionStatus.FAILED), eq("INSUFFICIENT_BALANCE"), anyString(), anyLong());
    }

    @Test
    void frozenAccountBlocksDepositWithdrawalAndTransfer() {
        accA.setStatus(AccountStatus.FROZEN);
        when(transactionRepository.existsByTransactionId(anyString())).thenReturn(false);
        when(accountRepository.findByIdForUpdate("ACC1001")).thenReturn(Optional.of(accA));
        when(accountRepository.findByIdForUpdate("ACC1002")).thenReturn(Optional.of(accB));

        TransactionRequest depReq = TransactionRequest.builder()
                .transactionId("TX-FRZ-1").type(TransactionType.DEPOSIT)
                .destinationAccountId("ACC1001").amount(new BigDecimal("100.00")).build();
        assertThrows(InvalidTransactionException.class, () -> transactionService.processTransaction(depReq));

        TransactionRequest wdrReq = TransactionRequest.builder()
                .transactionId("TX-FRZ-2").type(TransactionType.WITHDRAWAL)
                .sourceAccountId("ACC1001").amount(new BigDecimal("100.00")).build();
        assertThrows(InvalidTransactionException.class, () -> transactionService.processTransaction(wdrReq));

        TransactionRequest trfReq = TransactionRequest.builder()
                .transactionId("TX-FRZ-3").type(TransactionType.TRANSFER)
                .sourceAccountId("ACC1002").destinationAccountId("ACC1001").amount(new BigDecimal("100.00")).build();
        assertThrows(InvalidTransactionException.class, () -> transactionService.processTransaction(trfReq));

        assertEquals(0, new BigDecimal("1000.00").compareTo(accA.getBalance()));
        assertEquals(0, new BigDecimal("500.00").compareTo(accB.getBalance()));
        verify(auditService, times(3)).recordFailureInNewTx(any(), eq(TransactionStatus.REJECTED), eq("VALIDATION_ERROR"), anyString(), anyLong());
    }

    @Test
    void suspendedCustomerBlocksTransactions() {
        activeCustomer.setStatus(CustomerStatus.SUSPENDED);
        when(transactionRepository.existsByTransactionId("TX-SUSP-1")).thenReturn(false);
        when(accountRepository.findByIdForUpdate("ACC1001")).thenReturn(Optional.of(accA));

        TransactionRequest req = TransactionRequest.builder()
                .transactionId("TX-SUSP-1")
                .type(TransactionType.WITHDRAWAL)
                .sourceAccountId("ACC1001")
                .amount(new BigDecimal("50.00"))
                .build();

        InvalidTransactionException ex = assertThrows(InvalidTransactionException.class,
                () -> transactionService.processTransaction(req));
        assertTrue(ex.getMessage().contains("SUSPENDED"));
    }

    @Test
    void transferLocksAccountsInDeterministicLexicographicalOrder() {
        when(transactionRepository.existsByTransactionId("TX-TRF-1")).thenReturn(false);
        when(accountRepository.findByIdForUpdate("ACC1001")).thenReturn(Optional.of(accA));
        when(accountRepository.findByIdForUpdate("ACC1002")).thenReturn(Optional.of(accB));

        // Transfer from higher ID (ACC1002) to lower ID (ACC1001) must still lock ACC1001 first
        TransactionRequest req = TransactionRequest.builder()
                .transactionId("TX-TRF-1")
                .type(TransactionType.TRANSFER)
                .sourceAccountId("ACC1002")
                .destinationAccountId("ACC1001")
                .amount(new BigDecimal("200.00"))
                .build();

        TransactionResponse res = transactionService.processTransaction(req);

        assertEquals(TransactionStatus.SUCCESS, res.getStatus());
        assertEquals(0, new BigDecimal("300.00").compareTo(accB.getBalance()));
        assertEquals(0, new BigDecimal("1200.00").compareTo(accA.getBalance()));

        InOrder inOrder = inOrder(accountRepository);
        inOrder.verify(accountRepository).findByIdForUpdate("ACC1001");
        inOrder.verify(accountRepository).findByIdForUpdate("ACC1002");
    }

    @Test
    void duplicateTransactionIdIsRejected() {
        when(transactionRepository.existsByTransactionId("TX-DUP-1")).thenReturn(true);

        TransactionRequest req = TransactionRequest.builder()
                .transactionId("TX-DUP-1")
                .type(TransactionType.DEPOSIT)
                .destinationAccountId("ACC1001")
                .amount(new BigDecimal("100.00"))
                .build();

        assertThrows(DuplicateTransactionException.class, () -> transactionService.processTransaction(req));
        verify(auditService).recordFailureInNewTx(eq(req), eq(TransactionStatus.REJECTED), eq("DUPLICATE_TRANSACTION"), anyString(), anyLong());
    }

    @Test
    void invalidInputsAndMissingAccountAreRejected() {
        when(transactionRepository.existsByTransactionId(anyString())).thenReturn(false);

        TransactionRequest sameAcc = TransactionRequest.builder()
                .transactionId("TX-SAME")
                .type(TransactionType.TRANSFER)
                .sourceAccountId("acc1001")
                .destinationAccountId("ACC1001")
                .amount(new BigDecimal("10.00"))
                .build();
        assertThrows(InvalidTransactionException.class, () -> transactionService.processTransaction(sameAcc));

        when(accountRepository.findByIdForUpdate("ACC9999")).thenReturn(Optional.empty());
        TransactionRequest missingAcc = TransactionRequest.builder()
                .transactionId("TX-MISS")
                .type(TransactionType.DEPOSIT)
                .destinationAccountId("ACC9999")
                .amount(new BigDecimal("10.00"))
                .build();
        assertThrows(AccountNotFoundException.class, () -> transactionService.processTransaction(missingAcc));
    }

    @Test
    void explicitDepositWithdrawAndTransferMethodsUpdateBalances() {
        when(transactionRepository.existsByTransactionId(anyString())).thenReturn(false);
        when(accountRepository.findByIdForUpdate("ACC1001")).thenReturn(Optional.of(accA));
        when(accountRepository.findByIdForUpdate("ACC1002")).thenReturn(Optional.of(accB));

        TransactionResponse dep = transactionService.deposit(TransactionRequest.builder()
                .transactionId("TX-EXP-DEP").destinationAccountId("ACC1001")
                .amount(new BigDecimal("200.00")).build());
        assertEquals(TransactionStatus.SUCCESS, dep.getStatus());
        assertEquals(0, new BigDecimal("1200.00").compareTo(accA.getBalance()));

        TransactionResponse wdr = transactionService.withdraw(TransactionRequest.builder()
                .transactionId("TX-EXP-WDR").sourceAccountId("ACC1001")
                .amount(new BigDecimal("150.00")).build());
        assertEquals(TransactionStatus.SUCCESS, wdr.getStatus());
        assertEquals(0, new BigDecimal("1050.00").compareTo(accA.getBalance()));

        TransactionResponse trf = transactionService.transfer(TransactionRequest.builder()
                .transactionId("TX-EXP-TRF").sourceAccountId("ACC1001").destinationAccountId("ACC1002")
                .amount(new BigDecimal("50.00")).build());
        assertEquals(TransactionStatus.SUCCESS, trf.getStatus());
        assertEquals(0, new BigDecimal("1000.00").compareTo(accA.getBalance()));
        assertEquals(0, new BigDecimal("550.00").compareTo(accB.getBalance()));
    }

    @Test
    void transactionalAnnotationIsPresentOnDepositWithdrawAndTransfer() throws NoSuchMethodException {
        for (String methodName : new String[]{"deposit", "withdraw", "transfer"}) {
            Method method = TransactionalLedgerService.class.getMethod(
                    methodName, TransactionRequest.class, long.class, String.class);
            Transactional tx = method.getAnnotation(Transactional.class);
            assertNotNull(tx, methodName + " must declare @Transactional");
            assertTrue(tx.rollbackFor().length > 0 && tx.rollbackFor()[0].equals(Exception.class),
                    methodName + " must configure rollbackFor = Exception.class");
        }
    }

    @Test
    void concurrentWithdrawalsInvokePessimisticLockAndPreventOverdraft() throws Exception {
        accA.setBalance(new BigDecimal("10000.00"));
        ReentrantLock simulatedRowLock = new ReentrantLock();

        when(transactionRepository.existsByTransactionId(anyString())).thenReturn(false);
        when(accountRepository.findByIdForUpdate("ACC1001")).thenAnswer(inv -> {
            simulatedRowLock.lock();
            return Optional.of(accA);
        });
        lenient().when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        lenient().doAnswer(inv -> {
            if (simulatedRowLock.isHeldByCurrentThread()) simulatedRowLock.unlock();
            return null;
        }).when(transactionManager).commit(any());
        lenient().doAnswer(inv -> {
            if (simulatedRowLock.isHeldByCurrentThread()) simulatedRowLock.unlock();
            return null;
        }).when(transactionManager).rollback(any());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failedCount = new AtomicInteger(0);

        Future<?> f1 = pool.submit(() -> {
            ready.countDown();
            start.await();
            try {
                transactionService.withdraw(TransactionRequest.builder()
                        .transactionId("TX-UNIT-CONC-1").sourceAccountId("ACC1001")
                        .amount(new BigDecimal("7000.00")).build());
                successCount.incrementAndGet();
            } catch (InsufficientBalanceException ex) {
                failedCount.incrementAndGet();
            }
            return null;
        });

        Future<?> f2 = pool.submit(() -> {
            ready.countDown();
            start.await();
            try {
                transactionService.withdraw(TransactionRequest.builder()
                        .transactionId("TX-UNIT-CONC-2").sourceAccountId("ACC1001")
                        .amount(new BigDecimal("5000.00")).build());
                successCount.incrementAndGet();
            } catch (InsufficientBalanceException ex) {
                failedCount.incrementAndGet();
            }
            return null;
        });

        ready.await();
        start.countDown();
        f1.get(5, TimeUnit.SECONDS);
        f2.get(5, TimeUnit.SECONDS);
        pool.shutdown();

        assertEquals(1, successCount.get());
        assertEquals(1, failedCount.get());
        assertTrue(accA.getBalance().compareTo(BigDecimal.ZERO) >= 0);
        verify(accountRepository, times(2)).findByIdForUpdate("ACC1001");
        verify(auditService, times(1)).recordFailureInNewTx(any(), eq(TransactionStatus.FAILED),
                eq("INSUFFICIENT_BALANCE"), anyString(), anyLong());
    }
}
