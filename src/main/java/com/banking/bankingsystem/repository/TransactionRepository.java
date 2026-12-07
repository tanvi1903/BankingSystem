package com.banking.bankingsystem.repository;

import com.banking.bankingsystem.entity.Transaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {
    Optional<Transaction> findByTransactionId(String transactionId);
    boolean existsByTransactionId(String transactionId);

    List<Transaction> findBySourceAccountIdOrDestinationAccountIdOrderByCreatedAtDesc(String sourceId, String destId);

    @Query("""
        SELECT t FROM Transaction t
        WHERE (t.sourceAccountId IN :accountIds OR t.destinationAccountId IN :accountIds)
          AND t.isTest = false
        ORDER BY t.createdAt DESC
        """)
    List<Transaction> findByCustomerAccountIds(@Param("accountIds") Collection<String> accountIds);

    @Query("""
        SELECT t FROM Transaction t
        WHERE (t.sourceAccountId IN :accountIds OR t.destinationAccountId IN :accountIds)
          AND t.isTest = false
        ORDER BY t.createdAt DESC
        """)
    Page<Transaction> findByCustomerAccountIds(@Param("accountIds") Collection<String> accountIds, Pageable pageable);

    @Query("""
        SELECT t FROM Transaction t
        WHERE t.isTest = false
        ORDER BY t.createdAt DESC
        """)
    Page<Transaction> findAllNonTest(Pageable pageable);

    Page<Transaction> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
