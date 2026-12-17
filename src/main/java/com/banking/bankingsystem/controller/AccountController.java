package com.banking.bankingsystem.controller;

import com.banking.bankingsystem.dto.response.AccountResponse;
import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.enums.AccountStatus;
import com.banking.bankingsystem.enums.AccountType;
import com.banking.bankingsystem.enums.CustomerStatus;
import com.banking.bankingsystem.enums.UserRole;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.repository.CustomerRepository;
import com.banking.bankingsystem.security.CustomerUserDetails;
import com.banking.bankingsystem.service.AccountRequestService;
import com.banking.bankingsystem.service.AccountService;
import com.banking.bankingsystem.service.AdminAuditService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
public class AccountController {

    private final AccountService accountService;
    private final AccountRequestService accountRequestService;
    private final AccountRepository accountRepository;
    private final CustomerRepository customerRepository;
    private final PasswordEncoder passwordEncoder;
    private final AdminAuditService adminAuditService;

    private CustomerUserDetails requireUser(Authentication auth) {
        if (auth == null || !(auth.getPrincipal() instanceof CustomerUserDetails user)) {
            throw new AccessDeniedException("Authentication required.");
        }
        return user;
    }

    private boolean isAdmin(Authentication auth) {
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    @GetMapping
    public ResponseEntity<List<AccountResponse>> getAllAccounts(Authentication auth) {
        CustomerUserDetails user = requireUser(auth);
        if (isAdmin(auth)) {
            return ResponseEntity.ok(accountService.getAllAccounts());
        }
        return ResponseEntity.ok(accountService.getAccountsByCustomerId(user.getCustomerId()));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/directory")
    public ResponseEntity<List<Map<String, String>>> getTransferDirectory() {
        List<Map<String, String>> directory = accountService.getAllAccounts().stream()
                .filter(a -> a.getStatus() == AccountStatus.ACTIVE)
                .map(a -> {
                    Map<String, String> item = new LinkedHashMap<>();
                    item.put("accountId", a.getAccountId());
                    item.put("customerName", a.getCustomerName() != null ? a.getCustomerName() : a.getCustomerId());
                    item.put("accountType", a.getAccountType() != null ? a.getAccountType().name() : "SAVINGS");
                    return item;
                })
                .toList();
        return ResponseEntity.ok(directory);
    }

    @GetMapping("/{accountId}")
    public ResponseEntity<?> getAccountById(@PathVariable String accountId, Authentication auth) {
        CustomerUserDetails user = requireUser(auth);
        AccountResponse account = accountService.getAccountById(accountId);
        if (!isAdmin(auth) && !user.getCustomerId().equalsIgnoreCase(account.getCustomerId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message", "Access denied: you can only view your own accounts."));
        }
        return ResponseEntity.ok(account);
    }

    @GetMapping("/customer/{customerId}")
    public ResponseEntity<?> getAccountsByCustomer(@PathVariable String customerId, Authentication auth) {
        CustomerUserDetails user = requireUser(auth);
        if (!isAdmin(auth) && !user.getCustomerId().equalsIgnoreCase(customerId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message", "Access denied: you can only view your own linked accounts."));
        }
        return ResponseEntity.ok(accountService.getAccountsByCustomerId(customerId));
    }

    @GetMapping("/{accountId}/balance")
    public ResponseEntity<Object> getAccountBalance(@PathVariable String accountId, Authentication auth) {
        CustomerUserDetails user = requireUser(auth);
        AccountResponse account = accountService.getAccountById(accountId);
        if (!isAdmin(auth) && !user.getCustomerId().equalsIgnoreCase(account.getCustomerId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message", "Access denied to another customer's balance."));
        }
        LinkedHashMap<String, Object> response = new LinkedHashMap<>();
        response.put("accountId", account.getAccountId());
        response.put("customerId", account.getCustomerId());
        response.put("customerName", account.getCustomerName());
        response.put("accountType", account.getAccountType());
        response.put("balance", account.getBalance() != null ? account.getBalance() : BigDecimal.ZERO);
        response.put("status", account.getStatus());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/request")
    public ResponseEntity<?> requestNewAccount(@RequestBody Map<String, Object> body, Authentication auth) {
        CustomerUserDetails user = requireUser(auth);
        AccountType type = AccountType.SAVINGS;
        if (body.get("accountType") != null) {
            type = AccountType.valueOf(body.get("accountType").toString().trim().toUpperCase());
        }
        BigDecimal initialDeposit = BigDecimal.ZERO;
        Object rawDeposit = body.get("initialDeposit") != null ? body.get("initialDeposit") : body.get("balance");
        if (rawDeposit != null && !rawDeposit.toString().isBlank()) {
            initialDeposit = new BigDecimal(rawDeposit.toString().trim());
        }
        String purpose = body.get("purpose") != null ? body.get("purpose").toString() : "Personal Banking";
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(accountRequestService.submitRequest(user.getCustomerId(), type, initialDeposit, purpose, auth));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping
    public ResponseEntity<?> createAccountByAdmin(@RequestBody Map<String, Object> body, Authentication auth) {
        String accId = body.get("accountId") != null ? body.get("accountId").toString().trim().toUpperCase() : "";
        String custId = body.get("customerId") != null ? body.get("customerId").toString().trim().toUpperCase() : "";
        String custName = body.get("customerName") != null ? body.get("customerName").toString().trim() : custId;
        if (accId.isEmpty() || custId.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Account ID and Customer ID are required."));
        }
        if (accountRepository.existsById(accId)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("message", "Account ID " + accId + " already exists."));
        }

        Customer customer = customerRepository.findById(custId).orElseGet(() -> {
            String email = body.get("customerEmail") != null
                    ? body.get("customerEmail").toString().trim().toLowerCase()
                    : custId.toLowerCase() + "@bankingsystem.com";
            String phone = body.get("customerPhone") != null
                    ? body.get("customerPhone").toString().trim()
                    : "9" + String.format("%09d", Math.abs(custId.hashCode()) % 1000000000);
            Customer newCust = Customer.builder()
                    .customerId(custId)
                    .fullName(custName)
                    .email(email)
                    .phone(phone)
                    .passwordHash(passwordEncoder.encode("Pass@123"))
                    .role(UserRole.CUSTOMER)
                    .status(CustomerStatus.ACTIVE)
                    .kycStatus("VERIFIED")
                    .isTest(false)
                    .build();
            return customerRepository.save(newCust);
        });

        AccountType type = AccountType.SAVINGS;
        if (body.get("accountType") != null) {
            type = AccountType.valueOf(body.get("accountType").toString().trim().toUpperCase());
        }

        BigDecimal bal = BigDecimal.ZERO;
        if (body.get("balance") != null && !body.get("balance").toString().isBlank()) {
            bal = new BigDecimal(body.get("balance").toString().trim());
        }

        Account account = Account.builder()
                .accountId(accId)
                .customer(customer)
                .accountType(type)
                .balance(bal)
                .status(AccountStatus.ACTIVE)
                .isTest(false)
                .version(0L)
                .build();
        accountRepository.save(account);

        adminAuditService.log("ACCOUNT", accId, "CREATED", auth, null,
                "Admin directly opened " + type + " account " + accId + " for customer " + customer.getCustomerId() + " with balance " + bal);

        return ResponseEntity.status(HttpStatus.CREATED).body(accountService.getAccountById(accId));
    }

    /**
     * Approves a pending account under a pessimistic write lock and flushes immediately
     * so concurrent transaction threads see ACTIVE status right away.
     */
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    @RequestMapping(value = "/{accountId}/approve", method = {RequestMethod.PATCH, RequestMethod.PUT, RequestMethod.POST})
    public ResponseEntity<?> approveAccount(@PathVariable String accountId, Authentication auth) {
        String id = accountId.trim();
        return accountRepository.findByIdForUpdate(id)
                .map(acc -> {
                    acc.setStatus(AccountStatus.ACTIVE);
                    accountRepository.saveAndFlush(acc);
                    adminAuditService.log("ACCOUNT", acc.getAccountId(), "APPROVED", auth, null, "Account activated by admin");
                    return ResponseEntity.ok(accountService.getAccountById(acc.getAccountId()));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    @RequestMapping(value = "/{accountId}/reject", method = {RequestMethod.PATCH, RequestMethod.PUT, RequestMethod.POST})
    public ResponseEntity<?> rejectAccount(
            @PathVariable String accountId,
            @RequestBody(required = false) Map<String, String> body,
            Authentication auth) {
        String id = accountId.trim();
        String reason = body != null ? body.get("reason") : "Rejected by admin";
        return accountRepository.findByIdForUpdate(id)
                .map(acc -> {
                    acc.setStatus(AccountStatus.REJECTED);
                    accountRepository.saveAndFlush(acc);
                    adminAuditService.log("ACCOUNT", acc.getAccountId(), "REJECTED", auth, reason, "Account rejected by admin");
                    return ResponseEntity.ok(accountService.getAccountById(acc.getAccountId()));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    /**
     * Transitions an account status (e.g. ACTIVE <-> FROZEN) under a pessimistic write lock
     * so in-flight or subsequent transactions immediately respect freeze/unfreeze state.
     */
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    @RequestMapping(value = "/{accountId}/status", method = {RequestMethod.PATCH, RequestMethod.PUT, RequestMethod.POST})
    public ResponseEntity<?> updateAccountStatus(
            @PathVariable String accountId,
            @RequestBody(required = false) Map<String, String> body,
            @RequestParam(required = false) String status,
            Authentication auth) {
        String id = accountId.trim();
        String newStatus = (body != null && body.get("status") != null) ? body.get("status") : status;
        return accountRepository.findByIdForUpdate(id)
                .map(acc -> {
                    AccountStatus target = (newStatus != null && !newStatus.isBlank())
                            ? AccountStatus.valueOf(newStatus.trim().toUpperCase())
                            : (acc.getStatus() == AccountStatus.FROZEN ? AccountStatus.ACTIVE : AccountStatus.FROZEN);
                    acc.setStatus(target);
                    accountRepository.saveAndFlush(acc);
                    adminAuditService.log("ACCOUNT", acc.getAccountId(), "STATUS_" + target.name(), auth,
                            body != null ? body.get("reason") : null,
                            "Changed account " + acc.getAccountId() + " status to " + target.name());
                    return ResponseEntity.ok(accountService.getAccountById(acc.getAccountId()));
                })
                .orElse(ResponseEntity.notFound().build());
    }
}
