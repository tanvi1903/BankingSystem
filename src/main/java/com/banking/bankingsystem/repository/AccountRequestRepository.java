package com.banking.bankingsystem.repository;

import com.banking.bankingsystem.entity.AccountRequest;
import com.banking.bankingsystem.enums.AccountRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface AccountRequestRepository extends JpaRepository<AccountRequest, String> {
    @Query("SELECT r FROM AccountRequest r JOIN FETCH r.customer c WHERE c.customerId = :customerId ORDER BY r.requestedAt DESC")
    List<AccountRequest> findByCustomerIdWithCustomer(@Param("customerId") String customerId);

    @Query("SELECT r FROM AccountRequest r JOIN FETCH r.customer c ORDER BY r.requestedAt DESC")
    List<AccountRequest> findAllWithCustomerOrderByRequestedAtDesc();

    @Query("SELECT r FROM AccountRequest r JOIN FETCH r.customer c WHERE r.status = :status ORDER BY r.requestedAt DESC")
    List<AccountRequest> findByStatusWithCustomerOrderByRequestedAtDesc(@Param("status") AccountRequestStatus status);

    long countByStatus(AccountRequestStatus status);
}
