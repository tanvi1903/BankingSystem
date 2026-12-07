package com.banking.bankingsystem.controller;

import com.banking.bankingsystem.service.SqlReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/reports")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class SqlReportController {

    private final SqlReportService sqlReportService;

    @GetMapping("/{reportType}")
    public ResponseEntity<Map<String, Object>> getReport(
            @PathVariable String reportType,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String customerId,
            @RequestParam(defaultValue = "5") int minTransactions,
            @RequestParam(defaultValue = "false") boolean includeTest,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir) {
        return ResponseEntity.ok(sqlReportService.generateReport(
                reportType, startDate, endDate, customerId, minTransactions, includeTest, page, size, sortBy, sortDir));
    }

    @GetMapping("/{reportType}/export")
    public ResponseEntity<byte[]> exportCsv(
            @PathVariable String reportType,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String customerId,
            @RequestParam(defaultValue = "5") int minTransactions,
            @RequestParam(defaultValue = "false") boolean includeTest,
            @RequestParam(required = false) String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir) {
        byte[] csv = sqlReportService.exportReportCsv(
                reportType, startDate, endDate, customerId, minTransactions, includeTest, sortBy, sortDir);
        String filename = reportType + "-" + LocalDate.now() + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv);
    }
}
