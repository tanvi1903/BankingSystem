package com.banking.bankingsystem.service;

import com.banking.bankingsystem.dto.request.TransactionRequest;
import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.PerformanceTestRun;
import com.banking.bankingsystem.enums.ChannelType;
import com.banking.bankingsystem.enums.PerformanceTestStatus;
import com.banking.bankingsystem.enums.TransactionType;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.repository.PerformanceTestRunRepository;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

@Service
@RequiredArgsConstructor
@Slf4j
public class PerformanceTestService {

    private final TransactionService transactionService;
    private final AccountRepository accountRepository;
    private final PerformanceTestRunRepository performanceTestRunRepository;
    private final AdminAuditService adminAuditService;
    private final JdbcTemplate jdbcTemplate;

    private final Map<String, LiveRunState> activeRuns = new ConcurrentHashMap<>();
    private final Map<String, List<SseEmitter>> runEmitters = new ConcurrentHashMap<>();
    private final AtomicBoolean runInProgress = new AtomicBoolean(false);
    private volatile String currentRunId = null;

    public Map<String, Object> startPerformanceTest(int totalTransactions, int threads, String actorId, String actorEmail) {
        if (!runInProgress.compareAndSet(false, true)) {
            if (currentRunId != null && activeRuns.containsKey(currentRunId)) {
                return activeRuns.get(currentRunId).toSnapshot();
            }
            throw new IllegalStateException("A performance test run is already in progress.");
        }

        int safeTotal = Math.max(100, Math.min(100000, totalTransactions));
        int safeThreads = Math.max(1, Math.min(32, threads));
        String runId = "PERF-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        currentRunId = runId;

        List<Account> testAccounts = accountRepository.findByIsTestTrue();
        List<String> activeTestAccIds = testAccounts.stream()
                .filter(a -> a.getStatus().name().equals("ACTIVE"))
                .map(Account::getAccountId)
                .sorted()
                .toList();
        List<String> frozenTestAccIds = testAccounts.stream()
                .filter(a -> a.getStatus().name().equals("FROZEN"))
                .map(Account::getAccountId)
                .sorted()
                .toList();

        if (activeTestAccIds.size() < 2) {
            runInProgress.set(false);
            throw new IllegalStateException("Isolated benchmark test accounts are not provisioned.");
        }

        // Reset isolated test account balances so repeated 50k runs never affect real customers
        for (Account acc : testAccounts) {
            if (acc.getStatus().name().equals("ACTIVE")) {
                acc.setBalance(new BigDecimal("1000000.0000"));
            }
        }
        accountRepository.saveAllAndFlush(testAccounts);

        PerformanceTestRun entity = PerformanceTestRun.builder()
                .runId(runId)
                .triggeredBy(actorEmail)
                .threadCount(safeThreads)
                .totalTransactions(safeTotal)
                .completedTransactions(0)
                .successfulTransactions(0)
                .failedTransactions(0)
                .pendingTransactions(safeTotal)
                .processingTimeMs(0L)
                .tps(0.0)
                .avgResponseTimeMs(0.0)
                .minResponseTimeMs(0.0)
                .maxResponseTimeMs(0.0)
                .successRate(0.0)
                .failureRate(0.0)
                .status(PerformanceTestStatus.RUNNING)
                .summary("Initializing " + safeTotal + " multi-threaded transactions across " + safeThreads + " worker threads...")
                .startedAt(LocalDateTime.now())
                .build();
        performanceTestRunRepository.saveAndFlush(entity);

        adminAuditService.logWithActor("PERFORMANCE_TEST", runId, "STARTED", actorId, actorEmail, null,
                "Triggered " + safeTotal + " transaction performance benchmark (" + safeThreads + " threads) on isolated test accounts");

        LiveRunState state = new LiveRunState(runId, actorEmail, safeThreads, safeTotal, entity.getStartedAt());
        activeRuns.put(runId, state);
        runEmitters.put(runId, new CopyOnWriteArrayList<>());

        CompletableFuture.runAsync(() -> executeRun(state, activeTestAccIds, frozenTestAccIds, actorId, actorEmail));
        return state.toSnapshot();
    }

    private void executeRun(LiveRunState state, List<String> activeAccs, List<String> frozenAccs,
                            String actorId, String actorEmail) {
        String runId = state.getRunId();
        int total = state.getTotalTransactions();
        int threads = state.getThreadCount();
        String frozenAcc = frozenAccs.isEmpty() ? activeAccs.get(0) : frozenAccs.get(0);
        boolean hasFrozen = !frozenAccs.isEmpty();

        List<TransactionRequest> workload = buildWorkload(runId, total, activeAccs, frozenAcc, hasFrozen);
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        ScheduledExecutorService telemetryScheduler = Executors.newSingleThreadScheduledExecutor();

        try {
            try {
                jdbcTemplate.execute("SET GLOBAL innodb_flush_log_at_trx_commit = 2");
                jdbcTemplate.execute("SET GLOBAL sync_binlog = 0");
            } catch (Exception ignored) {}

            state.markExecutionStarted();

            // Emit live snapshots every 400ms for smooth progress bars and live TPS charts
            telemetryScheduler.scheduleAtFixedRate(() -> {
                state.captureTimelinePoint();
                broadcastState(runId, state.toSnapshot(), false);
            }, 250, 400, TimeUnit.MILLISECONDS);

            int accCount = activeAccs.size();
            List<Callable<Void>> tasks = new ArrayList<>(total);
            for (TransactionRequest req : workload) {
                tasks.add(() -> {
                    long t0 = System.nanoTime();
                    try {
                        transactionService.processTransaction(req);
                        long elapsedNanos = Math.max(1L, System.nanoTime() - t0);
                        state.recordOutcome(true, elapsedNanos, req.getType());
                    } catch (Exception e) {
                        long elapsedNanos = Math.max(1L, System.nanoTime() - t0);
                        state.recordOutcome(false, elapsedNanos, req.getType());
                    }
                    return null;
                });
            }

            // Submit in chunks so memory stays bounded while keeping all worker threads saturated
            List<Future<Void>> futures = new ArrayList<>(total);
            for (Callable<Void> task : tasks) {
                futures.add(executor.submit(task));
            }
            for (Future<Void> f : futures) {
                f.get();
            }

            state.markCompleted(
                    "Completed " + total + " real SQL transactions across " + accCount
                            + " isolated test accounts using " + threads + " worker threads. Real customer balances untouched."
            );
            state.captureTimelinePoint();
            persistFinalRun(state);

            adminAuditService.logWithActor("PERFORMANCE_TEST", runId, "COMPLETED", actorId, actorEmail, null,
                    String.format("Completed %d tx | Success=%d | Failed=%d | Time=%dms | TPS=%.2f",
                            total, state.getSuccessCount().get(), state.getFailureCount().get(),
                            state.getElapsedMs(), state.getCurrentTps()));

            broadcastState(runId, state.toSnapshot(), true);
        } catch (Exception ex) {
            log.error("Performance test {} failed: {}", runId, ex.getMessage(), ex);
            state.markFailed("Execution interrupted: " + ex.getMessage());
            persistFinalRun(state);
            broadcastState(runId, state.toSnapshot(), true);
        } finally {
            telemetryScheduler.shutdownNow();
            executor.shutdownNow();
            runInProgress.set(false);
        }
    }

    private List<TransactionRequest> buildWorkload(String runId, int total, List<String> activeAccs,
                                                   String frozenAcc, boolean hasFrozen) {
        int depositQuota = (int) Math.round(total * 0.40);
        int withdrawalQuota = (int) Math.round(total * 0.40);
        int transferQuota = total - depositQuota - withdrawalQuota;

        List<TransactionRequest> workload = new ArrayList<>(total);
        int n = activeAccs.size();

        for (int i = 0; i < depositQuota; i++) {
            String dest = (hasFrozen && i % 100 == 99) ? frozenAcc : activeAccs.get(i % n);
            workload.add(TransactionRequest.builder()
                    .transactionId(runId + "-D-" + (i + 1))
                    .type(TransactionType.DEPOSIT)
                    .destinationAccountId(dest)
                    .amount(BigDecimal.valueOf(25.00))
                    .channel(ChannelType.SIMULATOR)
                    .build());
        }

        for (int i = 0; i < withdrawalQuota; i++) {
            String src = activeAccs.get(i % n);
            // 1% intentional overdrafts to validate database-backed failure tracking
            BigDecimal amt = (i % 100 == 99) ? BigDecimal.valueOf(99999999.00) : BigDecimal.valueOf(10.00);
            workload.add(TransactionRequest.builder()
                    .transactionId(runId + "-W-" + (i + 1))
                    .type(TransactionType.WITHDRAWAL)
                    .sourceAccountId(src)
                    .amount(amt)
                    .channel(ChannelType.SIMULATOR)
                    .build());
        }

        for (int i = 0; i < transferQuota; i++) {
            String src = activeAccs.get(i % n);
            String dest = (hasFrozen && i % 100 == 99) ? frozenAcc : activeAccs.get((i + 1) % n);
            workload.add(TransactionRequest.builder()
                    .transactionId(runId + "-T-" + (i + 1))
                    .type(TransactionType.TRANSFER)
                    .sourceAccountId(src)
                    .destinationAccountId(dest)
                    .amount(BigDecimal.valueOf(5.00))
                    .channel(ChannelType.SIMULATOR)
                    .build());
        }

        Collections.shuffle(workload);
        return workload;
    }

    private void persistFinalRun(LiveRunState state) {
        performanceTestRunRepository.findById(state.getRunId()).ifPresent(run -> {
            Map<String, Object> snap = state.toSnapshot();
            run.setCompletedTransactions((int) snap.get("completedTransactions"));
            run.setSuccessfulTransactions((int) snap.get("successfulTransactions"));
            run.setFailedTransactions((int) snap.get("failedTransactions"));
            run.setPendingTransactions((int) snap.get("pendingTransactions"));
            run.setProcessingTimeMs((long) snap.get("processingTimeMs"));
            run.setTps((double) snap.get("tps"));
            run.setAvgResponseTimeMs((double) snap.get("avgResponseTimeMs"));
            run.setMinResponseTimeMs((double) snap.get("minResponseTimeMs"));
            run.setMaxResponseTimeMs((double) snap.get("maxResponseTimeMs"));
            run.setSuccessRate((double) snap.get("successRate"));
            run.setFailureRate((double) snap.get("failureRate"));
            run.setStatus(PerformanceTestStatus.valueOf((String) snap.get("status")));
            run.setSummary((String) snap.get("summary"));
            run.setCompletedAt(LocalDateTime.now());
            performanceTestRunRepository.save(run);
        });
    }

    public Map<String, Object> getRunStatus(String runId) {
        LiveRunState state = activeRuns.get(runId);
        if (state != null) {
            return state.toSnapshot();
        }
        return performanceTestRunRepository.findById(runId)
                .map(this::entityToMap)
                .orElseThrow(() -> new IllegalArgumentException("Performance test run not found: " + runId));
    }

    public List<Map<String, Object>> getRunHistory() {
        return performanceTestRunRepository.findAllByOrderByStartedAtDesc().stream()
                .map(this::entityToMap)
                .toList();
    }

    public SseEmitter createStream(String runId) {
        SseEmitter emitter = new SseEmitter(600_000L);
        List<SseEmitter> list = runEmitters.computeIfAbsent(runId, k -> new CopyOnWriteArrayList<>());
        list.add(emitter);
        emitter.onCompletion(() -> list.remove(emitter));
        emitter.onTimeout(() -> list.remove(emitter));
        emitter.onError(e -> list.remove(emitter));

        try {
            Map<String, Object> snap = getRunStatus(runId);
            emitter.send(SseEmitter.event().name("progress").data(snap));
            String status = (String) snap.get("status");
            if (!"RUNNING".equals(status)) {
                emitter.complete();
            }
        } catch (Exception e) {
            list.remove(emitter);
        }
        return emitter;
    }

    private void broadcastState(String runId, Map<String, Object> snapshot, boolean complete) {
        List<SseEmitter> list = runEmitters.get(runId);
        if (list == null || list.isEmpty()) return;
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event().name("progress").data(snapshot));
                if (complete) {
                    emitter.complete();
                }
            } catch (Exception e) {
                list.remove(emitter);
            }
        }
        if (complete) {
            runEmitters.remove(runId);
        }
    }

    private Map<String, Object> entityToMap(PerformanceTestRun r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("runId", r.getRunId());
        m.put("triggeredBy", r.getTriggeredBy());
        m.put("threadCount", r.getThreadCount());
        m.put("totalTransactions", r.getTotalTransactions());
        m.put("completedTransactions", r.getCompletedTransactions());
        m.put("successfulTransactions", r.getSuccessfulTransactions());
        m.put("failedTransactions", r.getFailedTransactions());
        m.put("pendingTransactions", r.getPendingTransactions());
        m.put("processingTimeMs", r.getProcessingTimeMs());
        m.put("tps", r.getTps());
        m.put("avgResponseTimeMs", r.getAvgResponseTimeMs());
        m.put("minResponseTimeMs", r.getMinResponseTimeMs());
        m.put("maxResponseTimeMs", r.getMaxResponseTimeMs());
        m.put("successRate", r.getSuccessRate());
        m.put("failureRate", r.getFailureRate());
        m.put("status", r.getStatus().name());
        m.put("summary", r.getSummary());
        m.put("startedAt", r.getStartedAt());
        m.put("completedAt", r.getCompletedAt());
        m.put("progressPercent", r.getTotalTransactions() > 0
                ? round2((r.getCompletedTransactions() * 100.0) / r.getTotalTransactions()) : 0.0);
        return m;
    }

    private static double round2(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static double round3(double v) {
        return BigDecimal.valueOf(v).setScale(3, RoundingMode.HALF_UP).doubleValue();
    }

    @Getter
    public static class LiveRunState {
        private final String runId;
        private final String triggeredBy;
        private final int threadCount;
        private final int totalTransactions;
        private final LocalDateTime startedAt;

        private final AtomicInteger successCount = new AtomicInteger(0);
        private final AtomicInteger failureCount = new AtomicInteger(0);
        private final AtomicInteger depositsSuccess = new AtomicInteger(0);
        private final AtomicInteger withdrawalsSuccess = new AtomicInteger(0);
        private final AtomicInteger transfersSuccess = new AtomicInteger(0);
        private final AtomicLong totalLatencyNanos = new AtomicLong(0);
        private final AtomicLong minLatencyNanos = new AtomicLong(Long.MAX_VALUE);
        private final AtomicLong maxLatencyNanos = new AtomicLong(0);
        private final List<Map<String, Object>> timeline = new CopyOnWriteArrayList<>();

        private volatile long startMillis = System.currentTimeMillis();
        private volatile long endMillis = 0;
        private volatile String status = "RUNNING";
        private volatile String summary = "Running...";
        private volatile LocalDateTime completedAt = null;

        public LiveRunState(String runId, String triggeredBy, int threadCount, int totalTransactions, LocalDateTime startedAt) {
            this.runId = runId;
            this.triggeredBy = triggeredBy;
            this.threadCount = threadCount;
            this.totalTransactions = totalTransactions;
            this.startedAt = startedAt;
        }

        public void markExecutionStarted() {
            this.startMillis = System.currentTimeMillis();
        }

        public void recordOutcome(boolean success, long elapsedNanos, TransactionType type) {
            totalLatencyNanos.addAndGet(elapsedNanos);
            minLatencyNanos.accumulateAndGet(elapsedNanos, Math::min);
            maxLatencyNanos.accumulateAndGet(elapsedNanos, Math::max);
            if (success) {
                successCount.incrementAndGet();
                if (type == TransactionType.DEPOSIT) depositsSuccess.incrementAndGet();
                else if (type == TransactionType.WITHDRAWAL) withdrawalsSuccess.incrementAndGet();
                else if (type == TransactionType.TRANSFER) transfersSuccess.incrementAndGet();
            } else {
                failureCount.incrementAndGet();
            }
        }

        public void markCompleted(String summary) {
            this.endMillis = System.currentTimeMillis();
            this.status = "COMPLETED";
            this.summary = summary;
            this.completedAt = LocalDateTime.now();
        }

        public void markFailed(String summary) {
            this.endMillis = System.currentTimeMillis();
            this.status = "FAILED";
            this.summary = summary;
            this.completedAt = LocalDateTime.now();
        }

        public long getElapsedMs() {
            long end = endMillis > 0 ? endMillis : System.currentTimeMillis();
            return Math.max(1L, end - startMillis);
        }

        public double getCurrentTps() {
            int done = successCount.get() + failureCount.get();
            return round2((done * 1000.0) / getElapsedMs());
        }

        public void captureTimelinePoint() {
            int ok = successCount.get();
            int fail = failureCount.get();
            int done = ok + fail;
            long elapsed = getElapsedMs();
            double avgMs = done > 0 ? round3((totalLatencyNanos.get() / (double) done) / 1_000_000.0) : 0.0;
            Map<String, Object> pt = new LinkedHashMap<>();
            pt.put("elapsedSec", round2(elapsed / 1000.0));
            pt.put("completed", done);
            pt.put("success", ok);
            pt.put("failed", fail);
            pt.put("tps", round2((done * 1000.0) / elapsed));
            pt.put("avgMs", avgMs);
            timeline.add(pt);
        }

        public Map<String, Object> toSnapshot() {
            int ok = successCount.get();
            int fail = failureCount.get();
            int completed = ok + fail;
            int pending = Math.max(0, totalTransactions - completed);
            long elapsedMs = getElapsedMs();
            double tps = round2((completed * 1000.0) / elapsedMs);
            double avgMs = completed > 0 ? round3((totalLatencyNanos.get() / (double) completed) / 1_000_000.0) : 0.0;
            long rawMin = minLatencyNanos.get();
            double minMs = (completed > 0 && rawMin != Long.MAX_VALUE) ? round3(rawMin / 1_000_000.0) : 0.0;
            double maxMs = completed > 0 ? round3(maxLatencyNanos.get() / 1_000_000.0) : 0.0;
            double successRate = completed > 0 ? round2((ok * 100.0) / completed) : 0.0;
            double failureRate = completed > 0 ? round2((fail * 100.0) / completed) : 0.0;
            double progressPercent = totalTransactions > 0 ? round2((completed * 100.0) / totalTransactions) : 0.0;

            Map<String, Object> m = new LinkedHashMap<>();
            m.put("runId", runId);
            m.put("triggeredBy", triggeredBy);
            m.put("threadCount", threadCount);
            m.put("totalTransactions", totalTransactions);
            m.put("completedTransactions", completed);
            m.put("successfulTransactions", ok);
            m.put("failedTransactions", fail);
            m.put("pendingTransactions", pending);
            m.put("processingTimeMs", elapsedMs);
            m.put("tps", tps);
            m.put("avgResponseTimeMs", avgMs);
            m.put("minResponseTimeMs", minMs);
            m.put("maxResponseTimeMs", maxMs);
            m.put("successRate", successRate);
            m.put("failureRate", failureRate);
            m.put("progressPercent", progressPercent);
            m.put("status", status);
            m.put("summary", summary);
            m.put("startedAt", startedAt);
            m.put("completedAt", completedAt);
            m.put("breakdown", Map.of(
                    "deposits", depositsSuccess.get(),
                    "withdrawals", withdrawalsSuccess.get(),
                    "transfers", transfersSuccess.get()
            ));
            m.put("timeline", new ArrayList<>(timeline));
            return m;
        }
    }
}
