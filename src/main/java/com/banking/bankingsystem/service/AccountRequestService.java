package com.banking.bankingsystem.service;

import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.AccountRequest;
import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.enums.AccountRequestStatus;
import com.banking.bankingsystem.enums.AccountStatus;
import com.banking.bankingsystem.enums.AccountType;
import com.banking.bankingsystem.enums.CustomerStatus;
import com.banking.bankingsystem.exception.InvalidTransactionException;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.repository.AccountRequestRepository;
import com.banking.bankingsystem.repository.CustomerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class AccountRequestService {

    private final AccountRequestRepository accountRequestRepository;
    private final AccountRepository accountRepository;
    private final CustomerRepository customerRepository;
    private final AdminAuditService adminAuditService;

    @Transactional
    public Map<String, Object> submitRequest(String customerId, AccountType accountType,
                                             BigDecimal initialDeposit, String purpose,
                                             Authentication auth) {
        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new InvalidTransactionException("Customer not found: " + customerId));

        if (customer.getStatus() == CustomerStatus.REJECTED || customer.getStatus() == CustomerStatus.SUSPENDED) {
            throw new InvalidTransactionException("Your customer profile is not eligible to request new accounts.");
        }

        BigDecimal deposit = initialDeposit != null ? initialDeposit : BigDecimal.ZERO;
        if (deposit.compareTo(BigDecimal.ZERO) < 0) {
            throw new InvalidTransactionException("Initial deposit cannot be negative.");
        }

        String requestId;
        do {
            requestId = "REQ-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        } while (accountRequestRepository.existsById(requestId));

        AccountRequest req = AccountRequest.builder()
                .requestId(requestId)
                .customer(customer)
                .accountType(accountType != null ? accountType : AccountType.SAVINGS)
                .initialDeposit(deposit)
                .purpose(purpose != null ? purpose.trim() : "Personal Banking")
                .status(AccountRequestStatus.PENDING)
                .build();

        AccountRequest saved = accountRequestRepository.save(req);

        adminAuditService.log("ACCOUNT_REQUEST", saved.getRequestId(), "SUBMITTED", auth, null,
                "Customer " + customer.getFullName() + " requested " + saved.getAccountType() + " account (initial deposit: " + deposit + ")");

        return toMap(saved);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getRequestsForCustomer(String customerId) {
        return accountRequestRepository.findByCustomerIdWithCustomer(customerId).stream()
                .map(this::toMap)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAllRequests(String statusFilter) {
        List<AccountRequest> list;
        if (statusFilter != null && !statusFilter.isBlank() && !"ALL".equalsIgnoreCase(statusFilter)) {
            AccountRequestStatus st = AccountRequestStatus.valueOf(statusFilter.trim().toUpperCase());
            list = accountRequestRepository.findByStatusWithCustomerOrderByRequestedAtDesc(st);
        } else {
            list = accountRequestRepository.findAllWithCustomerOrderByRequestedAtDesc();
        }
        return list.stream().map(this::toMap).toList();
    }

    @Transactional
    public Map<String, Object> approveRequest(String requestId, String adminCustomerId, Authentication auth) {
        AccountRequest req = accountRequestRepository.findById(requestId)
                .orElseThrow(() -> new InvalidTransactionException("Account request not found: " + requestId));

        if (req.getStatus() != AccountRequestStatus.PENDING) {
            throw new InvalidTransactionException("Account request " + requestId + " has already been " + req.getStatus());
        }

        Customer customer = req.getCustomer();
        if (customer.getStatus() == CustomerStatus.REJECTED) {
            throw new InvalidTransactionException("Cannot approve account request for a rejected customer.");
        }

        // Automatically verify pending customer upon first approved bank account if desired, or activate customer
        if (customer.getStatus() == CustomerStatus.PENDING) {
            customer.setStatus(CustomerStatus.ACTIVE);
            customer.setKycStatus("VERIFIED");
            customerRepository.save(customer);
        }

        String assignedAccountId = generateUniqueAccountNumber();
        Account account = Account.builder()
                .accountId(assignedAccountId)
                .customer(customer)
                .accountType(req.getAccountType())
                .balance(req.getInitialDeposit())
                .status(AccountStatus.ACTIVE)
                .isTest(false)
                .version(0L)
                .build();
        accountRepository.save(account);

        req.setStatus(AccountRequestStatus.APPROVED);
        req.setAssignedAccountId(assignedAccountId);
        req.setReviewedBy(adminCustomerId);
        req.setReviewedAt(LocalDateTime.now());
        req.setRejectionReason(null);
        accountRequestRepository.save(req);

        adminAuditService.log("ACCOUNT_REQUEST", requestId, "APPROVED", auth, null,
                "Approved request for " + customer.getFullName() + " (" + customer.getCustomerId() + ") -> Assigned Account: " + assignedAccountId);

        return toMap(req);
    }

    @Transactional
    public Map<String, Object> rejectRequest(String requestId, String reason, String adminCustomerId, Authentication auth) {
        AccountRequest req = accountRequestRepository.findById(requestId)
                .orElseThrow(() -> new InvalidTransactionException("Account request not found: " + requestId));

        if (req.getStatus() != AccountRequestStatus.PENDING) {
            throw new InvalidTransactionException("Account request " + requestId + " has already been " + req.getStatus());
        }

        String finalReason = (reason != null && !reason.isBlank()) ? reason.trim() : "Application did not meet eligibility criteria";
        req.setStatus(AccountRequestStatus.REJECTED);
        req.setRejectionReason(finalReason);
        req.setReviewedBy(adminCustomerId);
        req.setReviewedAt(LocalDateTime.now());
        accountRequestRepository.save(req);

        adminAuditService.log("ACCOUNT_REQUEST", requestId, "REJECTED", auth, finalReason,
                "Rejected account request for " + req.getCustomer().getFullName() + " (" + req.getCustomer().getCustomerId() + ")");

        return toMap(req);
    }

    private String generateUniqueAccountNumber() {
        Random rnd = new Random();
        String accId;
        do {
            accId = "ACC" + (100000 + rnd.nextInt(900000));
        } while (accountRepository.existsById(accId));
        return accId;
    }

    private Map<String, Object> toMap(AccountRequest r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requestId", r.getRequestId());
        m.put("customerId", r.getCustomer().getCustomerId());
        m.put("customerName", r.getCustomer().getFullName());
        m.put("customerEmail", r.getCustomer().getEmail());
        m.put("customerPhone", r.getCustomer().getPhone());
        m.put("customerStatus", r.getCustomer().getStatus().name());
        m.put("accountType", r.getAccountType().name());
        m.put("initialDeposit", r.getInitialDeposit());
        m.put("purpose", r.getPurpose());
        m.put("status", r.getStatus().name());
        m.put("assignedAccountId", r.getAssignedAccountId());
        m.put("rejectionReason", r.getRejectionReason());
        m.put("reviewedBy", r.getReviewedBy());
        m.put("requestedAt", r.getRequestedAt());
        m.put("reviewedAt", r.getReviewedAt());
        return m;
    }
}
