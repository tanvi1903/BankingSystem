package com.banking.bankingsystem.repository;

import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.enums.AccountStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.accountId = :accountId")
    Optional<Account> findByIdForUpdate(@Param("accountId") String accountId);

    List<Account> findByCustomerCustomerId(String customerId);

    @Query("SELECT a FROM Account a JOIN FETCH a.customer c WHERE a.isTest = false ORDER BY a.createdAt DESC")
    List<Account> findAllNonTestAccounts();

    @Query("SELECT a FROM Account a JOIN FETCH a.customer c WHERE c.customerId = :customerId AND a.isTest = false ORDER BY a.createdAt DESC")
    List<Account> findNonTestByCustomerId(@Param("customerId") String customerId);

    List<Account> findByIsTestTrue();

    long countByStatusAndIsTestFalse(AccountStatus status);
    long countByIsTestFalse();
}
