package com.banking.bankingsystem.controller;

import com.banking.bankingsystem.security.CustomerUserDetails;
import com.banking.bankingsystem.service.PerformanceTestService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/performance-tests")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class PerformanceTestController {

    private final PerformanceTestService performanceTestService;

    @PostMapping("/start")
    public ResponseEntity<Map<String, Object>> startBenchmark(
            @RequestParam(defaultValue = "50000") int totalTransactions,
            @RequestParam(defaultValue = "20") int threads,
            Authentication auth) {
        String actorId = "ADMIN";
        String actorEmail = "admin@bankingsystem.com";
        if (auth != null && auth.getPrincipal() instanceof CustomerUserDetails user) {
            actorId = user.getCustomerId();
            actorEmail = user.getEmail();
        }
        return ResponseEntity.ok(performanceTestService.startPerformanceTest(totalTransactions, threads, actorId, actorEmail));
    }

    @GetMapping("/{runId}/status")
    public ResponseEntity<Map<String, Object>> getRunStatus(@PathVariable String runId) {
        return ResponseEntity.ok(performanceTestService.getRunStatus(runId));
    }

    @GetMapping(value = "/{runId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamRunProgress(@PathVariable String runId) {
        return performanceTestService.createStream(runId);
    }

    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> getRunHistory() {
        return ResponseEntity.ok(performanceTestService.getRunHistory());
    }
}
