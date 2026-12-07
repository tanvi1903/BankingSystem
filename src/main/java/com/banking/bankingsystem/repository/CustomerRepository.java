package com.banking.bankingsystem.repository;

import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.enums.CustomerStatus;
import com.banking.bankingsystem.enums.UserRole;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, String> {
    Optional<Customer> findByEmail(String email);
    Optional<Customer> findByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCase(String email);
    boolean existsByPhone(String phone);

    long countByRoleAndIsTestFalse(UserRole role);
    long countByRoleAndStatusAndIsTestFalse(UserRole role, CustomerStatus status);

    @Query("""
        SELECT c FROM Customer c
        WHERE c.role = :role AND c.isTest = false
          AND (:status IS NULL OR c.status = :status)
          AND (:search IS NULL OR :search = '' OR
               LOWER(c.fullName) LIKE LOWER(CONCAT('%', :search, '%')) OR
               LOWER(c.email) LIKE LOWER(CONCAT('%', :search, '%')) OR
               LOWER(c.customerId) LIKE LOWER(CONCAT('%', :search, '%')) OR
               c.phone LIKE CONCAT('%', :search, '%'))
        """)
    Page<Customer> searchCustomers(
            @Param("role") UserRole role,
            @Param("status") CustomerStatus status,
            @Param("search") String search,
            Pageable pageable);
}
