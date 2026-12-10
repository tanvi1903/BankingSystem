# System Architecture & Concurrency Design

This document details the layered architecture, security pipeline, pessimistic concurrency control, deadlock prevention, and live performance-benchmark streaming of the **Multi-Threaded Banking Transaction Processing System**.

---

## 1. High-Level System Architecture

```mermaid
flowchart TB
    subgraph Client["React + Vite Frontend (Port 5173 / Bundled Static)"]
        AuthUI["AuthPage (Login / Register)"]
        CustUI["CustomerPortal (Accounts, Tx Modal, Live Polling, Paged Ledger)"]
        AdminUI["AdminPortal (Approvals, Customers, All Accounts, Paged Ledger, Audit Logs)"]
        PerfUI["PerformanceTestView (SSE Stream & Charts)"]
        RepUI["SqlReportsView (5 Reports, Paging, CSV Export)"]
    end

    subgraph Security["Spring Security Filter Chain"]
        CorrFilter["RequestCorrelationFilter (X-Correlation-ID + MDC)"]
        JwtFilter["JwtAuthenticationFilter (Bearer Token -> SecurityContext)"]
        RBAC["Method & Route RBAC (@PreAuthorize ROLE_ADMIN / ROLE_CUSTOMER)"]
    end

    subgraph API["REST Controllers (/api/*)"]
        AuthCtrl["AuthController"]
        AccCtrl["AccountController"]
        ReqCtrl["AccountRequestController"]
        TxCtrl["TransactionController"]
        AdminCtrl["AdminController & AdminCustomerController"]
        RepCtrl["SqlReportController"]
        PerfCtrl["PerformanceTestController & SimulationController"]
    end

    subgraph Services["Transactional & Concurrent Service Layer"]
        TxSvc["TransactionServiceImpl (TransactionTemplate + Pessimistic Locks)"]
        AuditSvc["AuditService (MANDATORY success / REQUIRES_NEW failure)"]
        AccSvc["AccountService & AccountRequestService"]
        AdminAudit["AdminAuditService"]
        SqlSvc["SqlReportService (JdbcTemplate + Parameterized SQL)"]
        PerfSvc["PerformanceTestService & ConcurrencySimulationService"]
    end

    subgraph DB["Persistence (HikariCP Max Pool: 40)"]
        MySQL["MySQL 8.0 InnoDB / H2 Test DB (SELECT ... FOR UPDATE)"]
    end

    Client -->|HTTPS / REST + SSE| CorrFilter
    CorrFilter --> JwtFilter
    JwtFilter --> RBAC
    RBAC --> API
    API --> Services
    Services -->|Spring Data JPA + JDBC| MySQL
```

---

## 2. Transaction ACID, Pessimistic Locking & Failure Audit Flow

Transactions run inside `TransactionTemplate` (managed by `TransactionServiceImpl`) so that **pessimistic row locks are released on rollback before `AuditService.recordFailureInNewTx(...)` commits the failure record in a `REQUIRES_NEW` transaction**.

```mermaid
sequenceDiagram
    autonumber
    participant C as Client / Worker Thread
    participant TC as TransactionController
    participant TS as TransactionServiceImpl
    participant AR as AccountRepository
    participant TR as TransactionRepository
    participant AS as AuditService
    participant DB as MySQL InnoDB / H2

    C->>TC: POST /api/transactions/transfer (txId, src, dest, amount)
    TC->>TC: Trim IDs & verify customer ownership (equalsIgnoreCase)
    TC->>TS: processTransaction(req)
    TS->>TR: existsByTransactionId(txId)
    alt Duplicate txId
        TS-->>AS: recordFailureInNewTx(REJECTED, DUPLICATE_TRANSACTION)
        TS-->>C: 409 Conflict (DuplicateTransactionException)
    else Unique txId
        TS->>TS: Order lock IDs (min(src, dest) then max(src, dest))
        TS->>AR: findByIdForUpdate(firstAccountId)
        AR->>DB: SELECT ... FROM account WHERE account_id=? FOR UPDATE
        TS->>AR: findByIdForUpdate(secondAccountId)
        AR->>DB: SELECT ... FROM account WHERE account_id=? FOR UPDATE
        TS->>TS: ensureActive(src) & ensureActive(dest)
        alt Account FROZEN/INACTIVE or Customer SUSPENDED
            TS-->>DB: Rollback transaction & release row locks
            TS->>AS: recordFailureInNewTx(REJECTED, VALIDATION_ERROR)
            TS-->>C: 400 Bad Request
        else Insufficient Balance
            TS-->>DB: Rollback transaction & release row locks
            TS->>AS: recordFailureInNewTx(FAILED, INSUFFICIENT_BALANCE)
            TS-->>C: 400 Bad Request
        else Valid & Funded
            TS->>AR: save(src - amount), save(dest + amount)
            TS->>TR: saveAndFlush(Transaction SUCCESS)
            TS->>AS: recordSuccessAudit(MANDATORY, before, after, durationMs)
            TS-->>DB: Commit ACID transaction & release locks
            TS-->>C: 201 Created / 200 OK (TransactionResponse)
        end
    end
```

---

## 3. Core Concurrency, Governance & Security Mechanisms

1. **Deterministic Lock Ordering (Deadlock Prevention):**
   - Transfers between two accounts `A` and `B` always acquire `PESSIMISTIC_WRITE` locks in lexicographical ascending order (`firstId.compareToIgnoreCase(secondId) <= 0 ? firstId : secondId`).
   - Concurrent bidirectional transfers (`ACC1001 -> ACC1002` and `ACC1002 -> ACC1001`) serialize cleanly without circular-wait deadlocks.
2. **Frozen Account & Suspended Customer Enforcement:**
   - **Write-lock consistency on status updates:** `AccountController` executes `approveAccount`, `rejectAccount`, and `updateAccountStatus` under `@Transactional` using `accountRepository.findByIdForUpdate(...)` + `saveAndFlush(...)`.
   - **Transaction-time gate (`ensureActive`):** Every `DEPOSIT`, `WITHDRAWAL`, and `TRANSFER` rejects if `account.getStatus() != AccountStatus.ACTIVE` **or** if a non-test customer has `customer.getStatus() != CustomerStatus.ACTIVE`.
   - **Frontend live enforcement:** `CustomerPortal.jsx` refreshes `/api/accounts` before opening a transaction modal, polls silently every 10 seconds and on window focus/visibility, disables actions on frozen accounts, and auto-closes any open modal if an account transitions out of `ACTIVE`.
3. **Stateless JWT Auth & Legacy Password Compatibility:**
   - `JwtAuthenticationFilter` validates `Bearer` tokens via `JwtService` and loads `CustomerUserDetails` (`ROLE_ADMIN` or `ROLE_CUSTOMER`).
   - `AuthController.matchesPassword(...)` verifies BCrypt hashes seamlessly and also upgrades plaintext or placeholder seed passwords on login, while `DataInitializer` normalizes passwords at startup and guarantees active default admin accounts.
4. **Correlation ID Logging (`RequestCorrelationFilter`):**
   - Propagates or generates `X-Correlation-ID` on every HTTP request, binds `correlationId` and `actor` into SLF4J MDC, and logs method, URI, HTTP status, and duration in the `finally` block.
5. **50k Multi-Threaded Benchmark Engine (`PerformanceTestService`):**
   - Pre-provisions 60 active (`PERF-ACC-001`..`060`) and 2 frozen (`PERF-FRZ-001`..`002`) isolated test accounts (`is_test = true`).
   - Executes fixed-thread-pool workloads (`ExecutorService`), samples live TPS and response latency percentiles every 400ms via `ScheduledExecutorService`, streams snapshots over Server-Sent Events (`GET /api/admin/performance-tests/{runId}/stream`), and persists final run telemetry to `performance_test_run`.
