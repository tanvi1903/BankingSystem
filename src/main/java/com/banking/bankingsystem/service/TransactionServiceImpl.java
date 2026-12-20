package com.banking.bankingsystem.service;

import com.banking.bankingsystem.dto.request.TransactionRequest;
import com.banking.bankingsystem.dto.response.TransactionResponse;
import com.banking.bankingsystem.entity.Transaction;
import com.banking.bankingsystem.enums.TransactionStatus;
import com.banking.bankingsystem.enums.TransactionType;
import com.banking.bankingsystem.exception.AccountNotFoundException;
import com.banking.bankingsystem.exception.DuplicateTransactionException;
import com.banking.bankingsystem.exception.InsufficientBalanceException;
import com.banking.bankingsystem.exception.InvalidTransactionException;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Coordinates banking transaction workflows ({@code deposit}, {@code withdraw}, {@code transfer})
 * around Spring's {@link TransactionalLedgerService} ACID boundary so that failed or rejected
 * attempts release all pessimistic DB locks before writing isolated {@code REQUIRES_NEW} audit logs.
 */
@Service
public class TransactionServiceImpl implements TransactionService {

    private static final Logger log = LoggerFactory.getLogger(TransactionServiceImpl.class);

    private final TransactionRepository transactionRepository;
    private final AuditService auditService;
    private final TransactionalLedgerService transactionalLedgerService;
    private final TransactionTemplate transactionTemplate;

    /**
     * Primary Spring-managed constructor. Delegates directly to {@link TransactionalLedgerService}
     * so each {@code deposit}, {@code withdraw}, and {@code transfer} executes via its Spring
     * {@code @Transactional(rollbackFor = Exception.class)} proxy.
     */
    @Autowired
    public TransactionServiceImpl(TransactionRepository transactionRepository,
                                  AuditService auditService,
                                  TransactionalLedgerService transactionalLedgerService) {
        this.transactionRepository = transactionRepository;
        this.auditService = auditService;
        this.transactionalLedgerService = transactionalLedgerService;
        this.transactionTemplate = null;
    }

    /**
     * Standalone constructor used by pure Mockito unit tests where no Spring AOP proxy exists;
     * wraps {@link TransactionalLedgerService} calls with {@link TransactionTemplate}.
     */
    public TransactionServiceImpl(AccountRepository accountRepository,
                                  TransactionRepository transactionRepository,
                                  AuditService auditService,
                                  PlatformTransactionManager transactionManager) {
        this.transactionRepository = transactionRepository;
        this.auditService = auditService;
        this.transactionalLedgerService = new TransactionalLedgerService(accountRepository, transactionRepository, auditService);
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public TransactionResponse deposit(TransactionRequest request) {
        request.setType(TransactionType.DEPOSIT);
        return processTransaction(request);
    }

    @Override
    public TransactionResponse withdraw(TransactionRequest request) {
        request.setType(TransactionType.WITHDRAWAL);
        return processTransaction(request);
    }

    @Override
    public TransactionResponse transfer(TransactionRequest request) {
        request.setType(TransactionType.TRANSFER);
        return processTransaction(request);
    }

    /**
     * Executes the requested transaction inside its dedicated {@code @Transactional} boundary
     * and, upon rollback, records structured failure metadata outside the rolled-back transaction.
     */
    @Override
    public TransactionResponse processTransaction(TransactionRequest req) {
        long startTime = System.currentTimeMillis();
        String threadName = Thread.currentThread().getName();

        String accountRef = formatAccountRef(req);
        try {
            log.debug("TX_DISPATCH | txId={} | account={} | thread={} | operation={}",
                    req.getTransactionId(), accountRef, threadName, req.getType());
            // Invoke @Transactional ledger operations; any exception rolls back balances and releases row locks first
            if (transactionTemplate != null) {
                return transactionTemplate.execute(status -> executeByType(req, startTime, threadName));
            }
            return executeByType(req, startTime, threadName);
        } catch (DataIntegrityViolationException ex) {
            // Concurrent threads can pass existsByTransactionId simultaneously and collide on the UNIQUE constraint
            DuplicateTransactionException dupEx = new DuplicateTransactionException(
                    "Duplicate transaction detected (DB constraint): " + req.getTransactionId());
            long duration = System.currentTimeMillis() - startTime;
            auditService.recordFailureInNewTx(req, TransactionStatus.REJECTED, "DUPLICATE_TRANSACTION", dupEx.getMessage(), duration);
            log.warn("TX_REJECTED | txId={} | account={} | thread={} | operation={} | result=REJECTED | durationMs={} | errorCategory=DUPLICATE_TRANSACTION | reason={}",
                    req.getTransactionId(), accountRef, threadName, req.getType(), duration, dupEx.getMessage());
            throw dupEx;
        } catch (DuplicateTransactionException ex) {
            long duration = System.currentTimeMillis() - startTime;
            auditService.recordFailureInNewTx(req, TransactionStatus.REJECTED, "DUPLICATE_TRANSACTION", ex.getMessage(), duration);
            log.warn("TX_REJECTED | txId={} | account={} | thread={} | operation={} | result=REJECTED | durationMs={} | errorCategory=DUPLICATE_TRANSACTION | reason={}",
                    req.getTransactionId(), accountRef, threadName, req.getType(), duration, ex.getMessage());
            throw ex;
        } catch (InsufficientBalanceException ex) {
            long duration = System.currentTimeMillis() - startTime;
            auditService.recordFailureInNewTx(req, TransactionStatus.FAILED, "INSUFFICIENT_BALANCE", ex.getMessage(), duration);
            log.warn("TX_FAILED | txId={} | account={} | thread={} | operation={} | result=FAILED | durationMs={} | errorCategory=INSUFFICIENT_BALANCE | reason={}",
                    req.getTransactionId(), accountRef, threadName, req.getType(), duration, ex.getMessage());
            throw ex;
        } catch (AccountNotFoundException | InvalidTransactionException ex) {
            long duration = System.currentTimeMillis() - startTime;
            auditService.recordFailureInNewTx(req, TransactionStatus.REJECTED, "VALIDATION_ERROR", ex.getMessage(), duration);
            log.warn("TX_REJECTED | txId={} | account={} | thread={} | operation={} | result=REJECTED | durationMs={} | errorCategory=VALIDATION_ERROR | reason={}",
                    req.getTransactionId(), accountRef, threadName, req.getType(), duration, ex.getMessage());
            throw ex;
        } catch (RuntimeException ex) {
            long duration = System.currentTimeMillis() - startTime;
            log.error("TX_ERROR | txId={} | account={} | thread={} | operation={} | result=ERROR | durationMs={} | errorCategory=SYSTEM_ERROR | reason={}",
                    req.getTransactionId(), accountRef, threadName, req.getType(), duration, ex.getMessage(), ex);
            throw ex;
        }
    }

    private String formatAccountRef(TransactionRequest req) {
        if (req == null) return "N/A";
        String src = req.getSourceAccountId();
        String dest = req.getDestinationAccountId();
        if (src != null && dest != null) return src + "->" + dest;
        return src != null ? src : (dest != null ? dest : "N/A");
    }

    private TransactionResponse executeByType(TransactionRequest req, long startTime, String threadName) {
        if (req.getType() == null) {
            throw new InvalidTransactionException("Transaction type is required");
        }
        return switch (req.getType()) {
            case DEPOSIT -> transactionalLedgerService.deposit(req, startTime, threadName);
            case WITHDRAWAL -> transactionalLedgerService.withdraw(req, startTime, threadName);
            case TRANSFER -> transactionalLedgerService.transfer(req, startTime, threadName);
        };
    }

    @Override
    @Transactional(readOnly = true)
    public List<Transaction> getAccountHistory(String accountId) {
        return transactionRepository.findBySourceAccountIdOrDestinationAccountIdOrderByCreatedAtDesc(accountId, accountId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Transaction> getAllTransactions() {
        return transactionRepository.findAll();
    }
}
