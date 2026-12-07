package com.banking.bankingsystem.controller;

import com.banking.bankingsystem.entity.AdminAuditLog;
import com.banking.bankingsystem.enums.AccountRequestStatus;
import com.banking.bankingsystem.enums.AccountStatus;
import com.banking.bankingsystem.enums.CustomerStatus;
import com.banking.bankingsystem.enums.UserRole;
import com.banking.bankingsystem.repository.*;
import com.banking.bankingsystem.service.ConcurrencySimulationService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminController {

    private final AccountRepository accountRepository;
    private final CustomerRepository customerRepository;
    private final AccountRequestRepository accountRequestRepository;
    private final TransactionAuditRepository transactionAuditRepository;
    private final FailedTransactionRepository failedTransactionRepository;
    private final AdminAuditLogRepository adminAuditLogRepository;
    private final PerformanceTestRunRepository performanceTestRunRepository;
    private final ConcurrencySimulationService simulationService;
    private final JdbcTemplate jdbcTemplate;

    @PostMapping("/benchmark")
    public ResponseEntity<?> runMixed50kBenchmark(
            @RequestParam(defaultValue = "10") int threads,
            @RequestParam(defaultValue = "50000") int totalTransactions) throws InterruptedException {
        return ResponseEntity.ok(simulationService.simulateMixed50kBenchmark(threads, totalTransactions));
    }

    @GetMapping("/failed-transactions")
    public ResponseEntity<?> getFailedTransactions() {
        return ResponseEntity.ok(failedTransactionRepository.findAll());
    }

    @GetMapping("/audits")
    public ResponseEntity<?> getAuditTrail() {
        return ResponseEntity.ok(transactionAuditRepository.findAll());
    }

    @GetMapping("/activity-logs")
    public ResponseEntity<?> getAdminActivityLogs(
            @RequestParam(required = false) String entityType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size) {
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)));
        Page<AdminAuditLog> result = (entityType != null && !entityType.isBlank() && !"ALL".equalsIgnoreCase(entityType))
                ? adminAuditLogRepository.findByEntityTypeOrderByCreatedAtDesc(entityType.trim().toUpperCase(), pageable)
                : adminAuditLogRepository.findAllByOrderByCreatedAtDesc(pageable);
        return ResponseEntity.ok(result);
    }

    @GetMapping("/summary")
    public ResponseEntity<Map<String, Object>> getSystemSummary() {
        long totalCustomers = customerRepository.countByRoleAndIsTestFalse(UserRole.CUSTOMER);
        long activeCustomers = customerRepository.countByRoleAndStatusAndIsTestFalse(UserRole.CUSTOMER, CustomerStatus.ACTIVE);
        long pendingCustomers = customerRepository.countByRoleAndStatusAndIsTestFalse(UserRole.CUSTOMER, CustomerStatus.PENDING);
        long rejectedCustomers = customerRepository.countByRoleAndStatusAndIsTestFalse(UserRole.CUSTOMER, CustomerStatus.REJECTED);

        long totalAccounts = accountRepository.countByIsTestFalse();
        long activeAccounts = accountRepository.countByStatusAndIsTestFalse(AccountStatus.ACTIVE);
        long frozenAccounts = accountRepository.countByStatusAndIsTestFalse(AccountStatus.FROZEN);
        long pendingAccountRequests = accountRequestRepository.countByStatus(AccountRequestStatus.PENDING);

        BigDecimal totalSystemLiquidity = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(balance), 0) FROM account WHERE is_test = 0", BigDecimal.class);

        Map<String, Object> txStats = jdbcTemplate.queryForMap("""
                SELECT COUNT(*) AS totalTransactions,
                       SUM(CASE WHEN status = 'SUCCESS' THEN 1 ELSE 0 END) AS successfulTransactions,
                       SUM(CASE WHEN status IN ('FAILED', 'REJECTED') THEN 1 ELSE 0 END) AS failedTransactions,
                       COALESCE(SUM(CASE WHEN status = 'SUCCESS' AND is_test = 0 THEN amount ELSE 0 END), 0) AS realSettledVolume
                FROM transactions
                """);

        Double avgDurationMs = jdbcTemplate.queryForObject(
                "SELECT COALESCE(AVG(duration_ms), 0) FROM transaction_audit", Double.class);

        LinkedHashMap<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalCustomers", totalCustomers);
        summary.put("activeCustomers", activeCustomers);
        summary.put("pendingCustomers", pendingCustomers);
        summary.put("rejectedCustomers", rejectedCustomers);
        summary.put("totalAccounts", totalAccounts);
        summary.put("activeAccounts", activeAccounts);
        summary.put("frozenAccounts", frozenAccounts);
        summary.put("pendingAccountRequests", pendingAccountRequests);
        summary.put("totalSystemLiquidity", totalSystemLiquidity != null ? totalSystemLiquidity : BigDecimal.ZERO);
        summary.put("totalTransactions", txStats.get("totalTransactions"));
        summary.put("successfulTransactions", txStats.get("successfulTransactions"));
        summary.put("failedOrRejectedTransactions", txStats.get("failedTransactions"));
        summary.put("realSettledVolume", txStats.get("realSettledVolume"));
        summary.put("averageExecutionMs", avgDurationMs != null ? Math.round(avgDurationMs * 100.0) / 100.0 : 0.0);
        summary.put("performanceTestRuns", performanceTestRunRepository.count());
        return ResponseEntity.ok(summary);
    }
}
