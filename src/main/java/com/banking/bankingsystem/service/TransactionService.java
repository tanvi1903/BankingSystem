package com.banking.bankingsystem.service;

import com.banking.bankingsystem.dto.request.TransactionRequest;
import com.banking.bankingsystem.dto.response.TransactionResponse;
import com.banking.bankingsystem.entity.Transaction;

import java.util.List;

/**
 * Core transaction contract supporting ACID money movement ({@code deposit}, {@code withdraw},
 * {@code transfer}) and unified {@code processTransaction} dispatch with idempotency and audit trails.
 */
public interface TransactionService {

    /**
     * Credits an active destination account inside an ACID database transaction.
     */
    TransactionResponse deposit(TransactionRequest request);

    /**
     * Debits an active, sufficiently funded source account inside an ACID database transaction.
     */
    TransactionResponse withdraw(TransactionRequest request);

    /**
     * Atomically debits the source account and credits the destination account using
     * deterministic lock ordering to prevent circular deadlocks.
     */
    TransactionResponse transfer(TransactionRequest request);

    /**
     * Dispatches any transaction type ({@code DEPOSIT}, {@code WITHDRAWAL}, or {@code TRANSFER})
     * with idempotency enforcement and failure audit persistence.
     */
    TransactionResponse processTransaction(TransactionRequest request);

    /**
     * Retrieves chronological transaction history for an account (as source or destination).
     */
    List<Transaction> getAccountHistory(String accountId);

    /**
     * Retrieves all ledger entries.
     */
    List<Transaction> getAllTransactions();
}
