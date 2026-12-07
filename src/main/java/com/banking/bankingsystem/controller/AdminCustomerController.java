package com.banking.bankingsystem.controller;

import com.banking.bankingsystem.dto.response.AccountResponse;
import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.AccountRequest;
import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.enums.CustomerStatus;
import com.banking.bankingsystem.enums.UserRole;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.repository.AccountRequestRepository;
import com.banking.bankingsystem.repository.CustomerRepository;
import com.banking.bankingsystem.service.AccountService;
import com.banking.bankingsystem.service.AdminAuditService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/api/admin/customers")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminCustomerController {

    private final CustomerRepository customerRepository;
    private final AccountRepository accountRepository;
    private final AccountRequestRepository accountRequestRepository;
    private final AccountService accountService;
    private final PasswordEncoder passwordEncoder;
    private final AdminAuditService adminAuditService;

    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getCustomerStats() {
        long total = customerRepository.countByRoleAndIsTestFalse(UserRole.CUSTOMER);
        long active = customerRepository.countByRoleAndStatusAndIsTestFalse(UserRole.CUSTOMER, CustomerStatus.ACTIVE);
        long pending = customerRepository.countByRoleAndStatusAndIsTestFalse(UserRole.CUSTOMER, CustomerStatus.PENDING);
        long rejected = customerRepository.countByRoleAndStatusAndIsTestFalse(UserRole.CUSTOMER, CustomerStatus.REJECTED);
        long suspended = customerRepository.countByRoleAndStatusAndIsTestFalse(UserRole.CUSTOMER, CustomerStatus.SUSPENDED);

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalCustomers", total);
        stats.put("activeCustomers", active);
        stats.put("pendingCustomers", pending);
        stats.put("rejectedCustomers", rejected);
        stats.put("suspendedCustomers", suspended);
        return ResponseEntity.ok(stats);
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> listCustomers(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir) {

        CustomerStatus filterStatus = null;
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            filterStatus = CustomerStatus.valueOf(status.trim().toUpperCase());
        }

        String safeSort = switch (sortBy) {
            case "fullName", "email", "customerId", "status", "createdAt" -> sortBy;
            default -> "createdAt";
        };
        Sort sort = "asc".equalsIgnoreCase(sortDir) ? Sort.by(safeSort).ascending() : Sort.by(safeSort).descending();
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)), sort);

        Page<Customer> pageResult = customerRepository.searchCustomers(UserRole.CUSTOMER, filterStatus, search, pageable);

        List<Map<String, Object>> content = pageResult.getContent().stream().map(c -> {
            List<Account> accs = accountRepository.findNonTestByCustomerId(c.getCustomerId());
            BigDecimal totalBal = accs.stream()
                    .map(a -> a.getBalance() != null ? a.getBalance() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("customerId", c.getCustomerId());
            row.put("fullName", c.getFullName());
            row.put("email", c.getEmail());
            row.put("phone", c.getPhone());
            row.put("role", c.getRole().name());
            row.put("status", c.getStatus().name());
            row.put("kycStatus", c.getKycStatus());
            row.put("rejectionReason", c.getRejectionReason());
            row.put("accountCount", accs.size());
            row.put("totalBalance", totalBal);
            row.put("createdAt", c.getCreatedAt());
            return row;
        }).toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", content);
        result.put("page", pageResult.getNumber());
        result.put("size", pageResult.getSize());
        result.put("totalElements", pageResult.getTotalElements());
        result.put("totalPages", pageResult.getTotalPages());
        return ResponseEntity.ok(result);
    }

    @GetMapping("/{customerId}")
    public ResponseEntity<?> getCustomerDetails(@PathVariable String customerId) {
        Customer c = customerRepository.findById(customerId).orElse(null);
        if (c == null || c.isTest()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Customer not found: " + customerId));
        }

        List<AccountResponse> accounts = accountService.getAccountsByCustomerId(customerId);
        List<AccountRequest> requests = accountRequestRepository.findByCustomerIdWithCustomer(customerId);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("customerId", c.getCustomerId());
        resp.put("fullName", c.getFullName());
        resp.put("email", c.getEmail());
        resp.put("phone", c.getPhone());
        resp.put("role", c.getRole().name());
        resp.put("status", c.getStatus().name());
        resp.put("kycStatus", c.getKycStatus());
        resp.put("rejectionReason", c.getRejectionReason());
        resp.put("createdAt", c.getCreatedAt());
        resp.put("accounts", accounts);
        resp.put("accountRequests", requests.stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("requestId", r.getRequestId());
            m.put("accountType", r.getAccountType().name());
            m.put("initialDeposit", r.getInitialDeposit());
            m.put("status", r.getStatus().name());
            m.put("assignedAccountId", r.getAssignedAccountId());
            m.put("rejectionReason", r.getRejectionReason());
            m.put("requestedAt", r.getRequestedAt());
            m.put("reviewedAt", r.getReviewedAt());
            return m;
        }).toList());
        return ResponseEntity.ok(resp);
    }

    @PostMapping
    public ResponseEntity<?> createCustomer(@RequestBody Map<String, String> body, Authentication auth) {
        String fullName = body.getOrDefault("fullName", "").trim();
        String email = body.getOrDefault("email", "").trim().toLowerCase();
        String phone = body.getOrDefault("phone", "").trim();
        String password = body.getOrDefault("password", "Pass@123");
        String statusStr = body.getOrDefault("status", "ACTIVE").trim().toUpperCase();

        if (fullName.isEmpty() || email.isEmpty() || phone.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Full name, email, and phone are required."));
        }
        if (customerRepository.existsByEmailIgnoreCase(email)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "Email already registered."));
        }
        if (customerRepository.existsByPhone(phone)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "Phone number already registered."));
        }

        CustomerStatus initialStatus = CustomerStatus.valueOf(statusStr);
        String cid;
        do {
            cid = "CUST" + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
        } while (customerRepository.existsById(cid));

        Customer saved = customerRepository.save(Customer.builder()
                .customerId(cid)
                .fullName(fullName)
                .email(email)
                .phone(phone)
                .passwordHash(passwordEncoder.encode(password))
                .role(UserRole.CUSTOMER)
                .status(initialStatus)
                .kycStatus(initialStatus == CustomerStatus.ACTIVE ? "VERIFIED" : "PENDING")
                .isTest(false)
                .build());

        adminAuditService.log("CUSTOMER", saved.getCustomerId(), "CREATED", auth, null,
                "Admin created customer " + saved.getFullName() + " (" + saved.getEmail() + ")");

        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @RequestMapping(value = "/{customerId}/approve", method = {RequestMethod.PATCH, RequestMethod.POST})
    public ResponseEntity<?> approveCustomer(@PathVariable String customerId, Authentication auth) {
        Customer c = customerRepository.findById(customerId).orElse(null);
        if (c == null || c.isTest()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Customer not found: " + customerId));
        }
        c.setStatus(CustomerStatus.ACTIVE);
        c.setKycStatus("VERIFIED");
        c.setRejectionReason(null);
        customerRepository.save(c);

        adminAuditService.log("CUSTOMER", customerId, "APPROVED", auth, null,
                "Customer profile approved and KYC verified for " + c.getEmail());

        return ResponseEntity.ok(Map.of("message", "Customer approved successfully.", "customerId", customerId, "status", "ACTIVE"));
    }

    @RequestMapping(value = "/{customerId}/reject", method = {RequestMethod.PATCH, RequestMethod.POST})
    public ResponseEntity<?> rejectCustomer(
            @PathVariable String customerId,
            @RequestBody(required = false) Map<String, String> body,
            Authentication auth) {
        Customer c = customerRepository.findById(customerId).orElse(null);
        if (c == null || c.isTest()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Customer not found: " + customerId));
        }
        String reason = body != null && body.get("reason") != null && !body.get("reason").isBlank()
                ? body.get("reason").trim()
                : "KYC verification failed";

        c.setStatus(CustomerStatus.REJECTED);
        c.setKycStatus("REJECTED");
        c.setRejectionReason(reason);
        customerRepository.save(c);

        adminAuditService.log("CUSTOMER", customerId, "REJECTED", auth, reason,
                "Customer registration rejected: " + reason);

        return ResponseEntity.ok(Map.of("message", "Customer rejected.", "customerId", customerId, "status", "REJECTED", "reason", reason));
    }

    @RequestMapping(value = "/{customerId}/status", method = {RequestMethod.PATCH, RequestMethod.POST})
    public ResponseEntity<?> updateCustomerStatus(
            @PathVariable String customerId,
            @RequestBody Map<String, String> body,
            Authentication auth) {
        Customer c = customerRepository.findById(customerId).orElse(null);
        if (c == null || c.isTest()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Customer not found: " + customerId));
        }
        CustomerStatus newStatus = CustomerStatus.valueOf(body.getOrDefault("status", "ACTIVE").trim().toUpperCase());
        c.setStatus(newStatus);
        if (newStatus == CustomerStatus.ACTIVE) {
            c.setKycStatus("VERIFIED");
            c.setRejectionReason(null);
        } else if (newStatus == CustomerStatus.REJECTED) {
            c.setKycStatus("REJECTED");
            c.setRejectionReason(body.getOrDefault("reason", "Rejected by administrator"));
        }
        customerRepository.save(c);

        adminAuditService.log("CUSTOMER", customerId, "STATUS_" + newStatus.name(), auth, body.get("reason"),
                "Updated customer status to " + newStatus.name());

        return ResponseEntity.ok(Map.of("customerId", customerId, "status", newStatus.name()));
    }
}
