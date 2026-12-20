package com.banking.bankingsystem.service;

import com.banking.bankingsystem.dto.request.TransactionRequest;
import com.banking.bankingsystem.dto.response.TransactionResponse;
import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.Transaction;
import com.banking.bankingsystem.enums.AccountStatus;
import com.banking.bankingsystem.enums.ChannelType;
import com.banking.bankingsystem.enums.CustomerStatus;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Executes atomic database ledger mutations inside dedicated Spring {@link Transactional} boundaries.
 *
 * <p>Why this class is separated from {@link TransactionServiceImpl}:
 * When an operation fails (e.g., insufficient balance or frozen account), Spring rolls back this
 * proxy invocation and releases all pessimistic {@code FOR UPDATE} row locks <em>before</em>
 * {@link TransactionServiceImpl} invokes {@code AuditService.recordFailureInNewTx(...)}.
 * Holding row locks while a {@code REQUIRES_NEW} audit transaction inserts a foreign-keyed row
 * into {@code transactions} would otherwise risk InnoDB lock-wait contention.
 */
@Service
public class TransactionalLedgerService {

    private static final Logger log = LoggerFactory.getLogger(TransactionalLedgerService.class);

    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final AuditService auditService;

    public TransactionalLedgerService(AccountRepository accountRepository,
                                      TransactionRepository transactionRepository,
                                      AuditService auditService) {
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
        this.auditService = auditService;
    }

    /**
     * Atomically credits an active destination account, persists the immutable ledger row,
     * and logs balance snapshots inside a single ACID transaction.
     */
    @Transactional(rollbackFor = Exception.class)
    public TransactionResponse deposit(TransactionRequest req, long startTime, String threadName) {
        prepareAndCheckIdempotency(req, TransactionType.DEPOSIT);

        // Lock target account row before reading/mutating balance to serialize concurrent deposits
        Account dest = accountRepository.findByIdForUpdate(req.getDestinationAccountId())
                .orElseThrow(() -> new AccountNotFoundException("Destination account not found: " + req.getDestinationAccountId()));

        ensureActive(dest);

        BigDecimal beforeBalance = dest.getBalance();
        dest.setBalance(beforeBalance.add(req.getAmount()));
        BigDecimal afterBalance = dest.getBalance();
        accountRepository.save(dest);

        TransactionResponse res = new TransactionResponse();
        res.setTransactionId(req.getTransactionId());
        res.setType(TransactionType.DEPOSIT);
        res.setStatus(TransactionStatus.SUCCESS);
        res.setDestinationAccountId(dest.getAccountId());
        res.setAmount(req.getAmount());
        res.setUpdatedDestinationBalance(afterBalance);
        res.setMessage("Deposit completed successfully");

        return finalizeLedgerAndAudit(req, res, beforeBalance, afterBalance, dest.isTest(), startTime, threadName);
    }

    /**
     * Atomically locks the source account row, verifies active status and available funds,
     * debits the balance, and records the transaction + audit trail.
     */
    @Transactional(rollbackFor = Exception.class)
    public TransactionResponse withdraw(TransactionRequest req, long startTime, String threadName) {
        prepareAndCheckIdempotency(req, TransactionType.WITHDRAWAL);

        // Pessimistic write lock serializes concurrent withdrawals on the same account (prevents double-spend)
        Account source = accountRepository.findByIdForUpdate(req.getSourceAccountId())
                .orElseThrow(() -> new AccountNotFoundException("Source account not found: " + req.getSourceAccountId()));

        ensureActive(source);

        // Reject negative-balance attempts while holding the exclusive row lock
        if (source.getBalance().compareTo(req.getAmount()) < 0) {
            throw new InsufficientBalanceException("Insufficient funds in account " + source.getAccountId()
                    + ". Available: " + source.getBalance() + ", Requested: " + req.getAmount());
        }

        BigDecimal beforeBalance = source.getBalance();
        source.setBalance(beforeBalance.subtract(req.getAmount()));
        BigDecimal afterBalance = source.getBalance();
        accountRepository.save(source);

        TransactionResponse res = new TransactionResponse();
        res.setTransactionId(req.getTransactionId());
        res.setType(TransactionType.WITHDRAWAL);
        res.setStatus(TransactionStatus.SUCCESS);
        res.setSourceAccountId(source.getAccountId());
        res.setAmount(req.getAmount());
        res.setUpdatedSourceBalance(afterBalance);
        res.setMessage("Withdrawal completed successfully");

        return finalizeLedgerAndAudit(req, res, beforeBalance, afterBalance, source.isTest(), startTime, threadName);
    }

    /**
     * Atomically transfers funds between two active accounts inside a single ACID transaction.
     * Both account rows are locked in deterministic ascending order to eliminate AB/BA deadlocks.
     */
    @Transactional(rollbackFor = Exception.class)
    public TransactionResponse transfer(TransactionRequest req, long startTime, String threadName) {
        prepareAndCheckIdempotency(req, TransactionType.TRANSFER);

        String srcId = req.getSourceAccountId();
        String destId = req.getDestinationAccountId();

        // Deterministic lexicographical lock order prevents circular wait across bidirectional transfers (A<->B)
        int cmp = srcId.compareToIgnoreCase(destId);
        if (cmp == 0) {
            cmp = srcId.compareTo(destId);
        }
        String firstId = cmp < 0 ? srcId : destId;
        String secondId = cmp < 0 ? destId : srcId;

        Account firstLocked = accountRepository.findByIdForUpdate(firstId)
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + firstId));
        Account secondLocked = accountRepository.findByIdForUpdate(secondId)
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + secondId));

        Account source = srcId.equalsIgnoreCase(firstId) ? firstLocked : secondLocked;
        Account dest = destId.equalsIgnoreCase(firstId) ? firstLocked : secondLocked;

        // Validate both participants are ACTIVE (blocks transfers involving any FROZEN/INACTIVE account or SUSPENDED owner)
        ensureActive(source);
        ensureActive(dest);

        if (source.getBalance().compareTo(req.getAmount()) < 0) {
            throw new InsufficientBalanceException("Insufficient funds in source account " + srcId
                    + ". Available: " + source.getBalance() + ", Requested: " + req.getAmount());
        }

        BigDecimal beforeBalance = source.getBalance();
        source.setBalance(beforeBalance.subtract(req.getAmount()));
        BigDecimal afterBalance = source.getBalance();
        dest.setBalance(dest.getBalance().add(req.getAmount()));

        accountRepository.save(source);
        accountRepository.save(dest);

        TransactionResponse res = new TransactionResponse();
        res.setTransactionId(req.getTransactionId());
        res.setType(TransactionType.TRANSFER);
        res.setStatus(TransactionStatus.SUCCESS);
        res.setSourceAccountId(srcId);
        res.setDestinationAccountId(destId);
        res.setAmount(req.getAmount());
        res.setUpdatedSourceBalance(afterBalance);
        res.setUpdatedDestinationBalance(dest.getBalance());
        res.setMessage("Transfer completed successfully");

        boolean isTest = source.isTest() || dest.isTest();
        return finalizeLedgerAndAudit(req, res, beforeBalance, afterBalance, isTest, startTime, threadName);
    }

    private void prepareAndCheckIdempotency(TransactionRequest req, TransactionType expectedType) {
        if (req.getType() == null) {
            req.setType(expectedType);
        }

        // Application-level idempotency check (complemented by DB UNIQUE constraint on transactions.transaction_id)
        if (req.getTransactionId() == null || req.getTransactionId().isBlank()) {
            throw new InvalidTransactionException("Transaction ID cannot be empty");
        }
        if (transactionRepository.existsByTransactionId(req.getTransactionId())) {
            throw new DuplicateTransactionException("Duplicate transaction detected: " + req.getTransactionId());
        }

        // Normalize whitespace on incoming account identifiers before lock acquisition and validation
        if (req.getSourceAccountId() != null) {
            req.setSourceAccountId(req.getSourceAccountId().trim());
        }
        if (req.getDestinationAccountId() != null) {
            req.setDestinationAccountId(req.getDestinationAccountId().trim());
        }

        validateRequest(req);
    }

    private void validateRequest(TransactionRequest req) {
        if (req.getType() == null) {
            throw new InvalidTransactionException("Transaction type is required");
        }
        if (req.getAmount() == null || req.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidTransactionException("Transaction amount must be greater than zero");
        }
        if (req.getType() == TransactionType.DEPOSIT
                && (req.getDestinationAccountId() == null || req.getDestinationAccountId().isBlank())) {
            throw new InvalidTransactionException("Destination account ID is required for DEPOSIT");
        }
        if (req.getType() == TransactionType.WITHDRAWAL
                && (req.getSourceAccountId() == null || req.getSourceAccountId().isBlank())) {
            throw new InvalidTransactionException("Source account ID is required for WITHDRAWAL");
        }
        if (req.getType() == TransactionType.TRANSFER) {
            if (req.getSourceAccountId() == null || req.getSourceAccountId().isBlank()
                    || req.getDestinationAccountId() == null || req.getDestinationAccountId().isBlank()) {
                throw new InvalidTransactionException("Both source and destination account IDs are required for TRANSFER");
            }
            if (req.getSourceAccountId().equalsIgnoreCase(req.getDestinationAccountId())) {
                throw new InvalidTransactionException("Source and destination accounts cannot be the same");
            }
        }
    }

    private TransactionResponse finalizeLedgerAndAudit(TransactionRequest req, TransactionResponse response,
                                                       BigDecimal beforeBalance, BigDecimal afterBalance,
                                                       boolean isTestAccount, long startTime, String threadName) {
        // Persist master ledger record and flush immediately so DB unique constraints trigger inside this TX
        Transaction tx = new Transaction();
        tx.setTransactionId(req.getTransactionId());
        tx.setType(req.getType());
        tx.setSourceAccountId(req.getSourceAccountId());
        tx.setDestinationAccountId(req.getDestinationAccountId());
        tx.setAmount(req.getAmount());
        tx.setStatus(TransactionStatus.SUCCESS);
        tx.setChannel(req.getChannel() != null ? req.getChannel() : ChannelType.WEB);
        tx.setTest(isTestAccount || req.getChannel() == ChannelType.SIMULATOR);
        Transaction savedTx = transactionRepository.saveAndFlush(tx);

        String accountRef = formatAccountRef(req);
        log.debug("TX_BEGIN | txId={} | account={} | thread={} | operation={}",
                req.getTransactionId(), accountRef, threadName, req.getType());

        // Record thread execution duration and before/after balance snapshot in the same commit
        long duration = System.currentTimeMillis() - startTime;
        auditService.recordSuccessAudit(req.getTransactionId(), beforeBalance, afterBalance, duration);

        log.info("TX_SUCCESS | txId={} | account={} | thread={} | operation={} | result=SUCCESS | durationMs={} | errorCategory=NONE | amount={}",
                req.getTransactionId(), accountRef, threadName, req.getType(), duration, req.getAmount());

        response.setTimestamp(savedTx.getCreatedAt() != null ? savedTx.getCreatedAt() : LocalDateTime.now());
        return response;
    }

    private String formatAccountRef(TransactionRequest req) {
        String src = req.getSourceAccountId();
        String dest = req.getDestinationAccountId();
        if (src != null && dest != null) return src + "->" + dest;
        return src != null ? src : (dest != null ? dest : "N/A");
    }

    private void ensureActive(Account account) {
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new InvalidTransactionException("Account " + account.getAccountId()
                    + " is not ACTIVE (current status: " + account.getStatus() + ")");
        }
        // Non-test customer accounts are also blocked whenever the owning customer profile is suspended/inactive
        if (!account.isTest() && account.getCustomer() != null
                && account.getCustomer().getStatus() != CustomerStatus.ACTIVE) {
            throw new InvalidTransactionException("Account " + account.getAccountId()
                    + " cannot transact because customer profile is " + account.getCustomer().getStatus());
        }
    }
}
