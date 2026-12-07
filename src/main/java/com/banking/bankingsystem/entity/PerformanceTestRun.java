package com.banking.bankingsystem.entity;

import com.banking.bankingsystem.enums.PerformanceTestStatus;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "performance_test_run")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PerformanceTestRun {

    @Id
    @Column(name = "run_id", length = 36)
    private String runId;

    @Column(name = "triggered_by", nullable = false, length = 120)
    private String triggeredBy;

    @Column(name = "thread_count", nullable = false)
    private int threadCount;

    @Column(name = "total_transactions", nullable = false)
    private int totalTransactions;

    @Column(name = "completed_transactions", nullable = false)
    private int completedTransactions;

    @Column(name = "successful_transactions", nullable = false)
    private int successfulTransactions;

    @Column(name = "failed_transactions", nullable = false)
    private int failedTransactions;

    @Column(name = "pending_transactions", nullable = false)
    private int pendingTransactions;

    @Column(name = "processing_time_ms", nullable = false)
    private long processingTimeMs;

    @Column(nullable = false)
    private double tps;

    @Column(name = "avg_response_time_ms", nullable = false)
    private double avgResponseTimeMs;

    @Column(name = "min_response_time_ms", nullable = false)
    private double minResponseTimeMs;

    @Column(name = "max_response_time_ms", nullable = false)
    private double maxResponseTimeMs;

    @Column(name = "success_rate", nullable = false)
    private double successRate;

    @Column(name = "failure_rate", nullable = false)
    private double failureRate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PerformanceTestStatus status;

    @Column(length = 500)
    private String summary;

    @Column(name = "started_at", nullable = false, updatable = false)
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @PrePersist
    protected void onCreate() {
        if (this.startedAt == null) this.startedAt = LocalDateTime.now();
    }
}
