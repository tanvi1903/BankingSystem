# Multi-Threaded Banking Transaction Processing System

Full-stack **Spring Boot 4.2.0 + MySQL 8.0 / H2 + React (Vite)** banking system featuring `@Transactional` ACID ledger operations (`deposit`, `withdraw`, `transfer`), pessimistic row locking (`SELECT ... FOR UPDATE`), deterministic deadlock-free transfer lock ordering, strict JWT + RBAC enforcement, frozen-account/suspended-customer transaction blocking, full UI/API pagination, 5 paginated SQL analytical reports, SLF4J + Logback structured logging, and comprehensive JUnit 5 unit + concurrency integration tests.

---

## Documentation Index

| Document | Description |
|---|---|
| [`docs/DOCUMENTATION.md`](./docs/DOCUMENTATION.md) | Complete system documentation, setup guide, login instructions, API reference, and testing guide |
| [`docs/ARCHITECTURE.md`](./docs/ARCHITECTURE.md) | Layered architecture, JWT security chain, pessimistic locking sequence diagram, and transaction boundaries |
| [`docs/ER_DIAGRAM.md`](./docs/ER_DIAGRAM.md) | Full 8-table Mermaid ER diagram, normalization rules, `CHECK`/`FK` constraints, and indexes |
| [`docs/SQL_REPORTS_AND_PERFORMANCE.md`](./docs/SQL_REPORTS_AND_PERFORMANCE.md) | All 5 SQL reports, `EXPLAIN ANALYZE` observations, bottleneck analysis, and 200k benchmark results |
| [`docs/sample-logs.log`](./docs/sample-logs.log) | Captured SLF4J + Logback execution logs (`DEBUG`/`INFO`/`WARN`/`ERROR` with `txId`, `account`, `thread`, `operation`, `result`, `durationMs`, `errorCategory`) |

---

## Quick Start & Assumptions

### Prerequisites & Assumptions
- **Java 17+** (verified with Java 21.0.9) and Maven Wrapper (`.\mvnw.cmd`).
- **MySQL 8.0+** running on `localhost:3306` (`banking_db` is auto-created via `createDatabaseIfNotExist=true`). Update `spring.datasource.username` and `spring.datasource.password` in [`src/main/resources/application.properties`](./src/main/resources/application.properties) to match your local MySQL credentials before starting.
- Automated JUnit/Spring Boot tests run cleanly against **H2 in-memory MySQL mode** (`src/test/resources/application.properties`) with zero external DB setup required.
- All monetary columns use fixed-point `DECIMAL(19, 4)` arithmetic to avoid floating-point rounding drift.
- The 50,000+ multi-threaded benchmark runs via Maven (`LargeVolumeTransactionBenchmarkTest`) rather than being shown in the Admin UI so operational dashboards focus on governance and SQL reporting.

### Dev Mode (React Vite + Spring Boot)
```bash
npm run dev
```
Or on Windows PowerShell:
```powershell
.\start-demo.ps1
```
- **React Frontend:** `http://localhost:5173`
- **Spring Boot Backend:** `http://localhost:8081`

### Standalone JAR (Port 8081 Serves Built Frontend)
```powershell
.\mvnw.cmd spring-boot:run
# or
java -jar target/banking-system-0.0.1-SNAPSHOT.jar
```

---

## Login Credentials

Seeded passwords in [`sql/seed_data.sql`](./sql/seed_data.sql) and [`src/main/resources/db/seed.sql`](./src/main/resources/db/seed.sql) are stored in readable plaintext and upgraded to BCrypt automatically by [`DataInitializer.java`](./src/main/java/com/banking/bankingsystem/config/DataInitializer.java) and [`AuthController.java`](./src/main/java/com/banking/bankingsystem/controller/AuthController.java).

| Role | Email | Password | Accounts / Scope |
|---|---|---|---|
| **Admin** | `admin@bankingsystem.com` | `Admin@123` | Default Admin (`CUST000`) |
| **Admin** | `admin@banking.com` | `admin@123` | Secondary Admin (`ADMIN001`) |
| **Admin (Seeded)** | `admin@newgenbank.in` | `Admin@123` | Seeded Ops Admin (`ADMIN01`) |
| **Customer** | `aarav.sharma@newgenbank.in` | `Pass@123` | `ACC1001` (SAVINGS), `ACC1002` (CURRENT) |
| **Customer** | `priya.verma@newgenbank.in` | `Pass@123` | `ACC2004` (SAVINGS) |
| **Customer** | `rohan.mehta@newgenbank.in` | `Pass@123` | `ACC3001` (ACTIVE), `ACC4001` (FROZEN) |

---

## System Architecture

```mermaid
flowchart TB
    subgraph Client["React + Vite Frontend (5173 / Static Bundle)"]
        Auth["AuthPage"]
        Cust["CustomerPortal (Live Freeze Sync + Paged Ledger)"]
        Admin["AdminPortal (Approvals, Accounts, Audit Logs, SQL Reports)"]
    end

    subgraph Security["Spring Security Pipeline"]
        Corr["RequestCorrelationFilter (X-Correlation-ID + MDC)"]
        Jwt["JwtAuthenticationFilter (Stateless Bearer JWT)"]
        Rbac["RBAC (@PreAuthorize ROLE_ADMIN / ROLE_CUSTOMER)"]
    end

    subgraph Core["REST Controllers & Services"]
        TxFacade["TransactionServiceImpl (Failure Audit Coordinator)"]
        Ledger["TransactionalLedgerService (@Transactional deposit/withdraw/transfer)"]
        Audit["AuditService (MANDATORY success / REQUIRES_NEW failure)"]
        AccCtrl["AccountController / AccountService / AccountRequestService"]
        RepSvc["SqlReportService (5 Paginated SQL Reports + CSV)"]
    end

    subgraph Storage["Persistence Layer (HikariCP Pool: 40)"]
        DB["MySQL 8.0 InnoDB / H2 Test DB"]
    end

    Client --> Corr --> Jwt --> Rbac --> Core --> DB
```

See [`docs/ARCHITECTURE.md`](./docs/ARCHITECTURE.md) for sequence diagrams of pessimistic locking, deadlock prevention, and `REQUIRES_NEW` failure auditing.

---

## Entity-Relationship Diagram (ER)

```mermaid
erDiagram
    CUSTOMER ||--o{ ACCOUNT : "owns"
    CUSTOMER ||--o{ ACCOUNT_REQUEST : "requests"
    ACCOUNT ||--o| ACCOUNT_REQUEST : "assigned_account_id"
    ACCOUNT ||--o{ TRANSACTIONS : "source_account_id"
    ACCOUNT ||--o{ TRANSACTIONS : "destination_account_id"
    TRANSACTIONS ||--o{ TRANSACTION_AUDIT : "audited_by"
    TRANSACTIONS ||--o| FAILED_TRANSACTION : "failure_detail"

    CUSTOMER {
        varchar customer_id PK
        varchar full_name
        varchar email UK
        varchar phone UK
        varchar role "ADMIN | CUSTOMER"
        varchar status "PENDING | ACTIVE | REJECTED | SUSPENDED"
        varchar kyc_status
        bit is_test
    }

    ACCOUNT {
        varchar account_id PK
        varchar customer_id FK
        varchar account_type "SAVINGS | CURRENT | CORPORATE"
        decimal balance "CHECK >= 0"
        varchar status "PENDING | ACTIVE | INACTIVE | FROZEN | REJECTED"
        bit is_test
        bigint version
    }

    ACCOUNT_REQUEST {
        varchar request_id PK
        varchar customer_id FK
        varchar assigned_account_id FK
        varchar account_type
        decimal initial_deposit
        varchar status "PENDING | APPROVED | REJECTED"
    }

    TRANSACTIONS {
        bigint id PK
        varchar transaction_id UK
        varchar type "DEPOSIT | WITHDRAWAL | TRANSFER"
        decimal amount "CHECK > 0"
        varchar source_account_id FK
        varchar destination_account_id FK
        varchar status "SUCCESS | FAILED | REJECTED"
        varchar channel "ATM | WEB | MOBILE | BRANCH | SIMULATOR"
        bit is_test
        timestamp created_at
    }

    TRANSACTION_AUDIT {
        bigint audit_id PK
        varchar transaction_id FK
        varchar thread_name
        bigint duration_ms
        decimal before_balance
        decimal after_balance
    }

    FAILED_TRANSACTION {
        bigint failure_id PK
        varchar transaction_id UK
        varchar error_category
        varchar failure_reason
        decimal amount
    }

    ADMIN_AUDIT_LOG {
        bigint log_id PK
        varchar entity_type
        varchar entity_id
        varchar action
        varchar actor_id
        timestamp created_at
    }

    PERFORMANCE_TEST_RUN {
        varchar run_id PK
        int thread_count
        int total_transactions
        double tps
        varchar status
    }
```

Full column types, constraints, and indexes are documented in [`docs/ER_DIAGRAM.md`](./docs/ER_DIAGRAM.md) and [`sql/schema.sql`](./sql/schema.sql).

---

## Short Design Note (Transactions, Locking, Idempotency & Indexes)

1. **Transaction Boundaries:** [`TransactionalLedgerService`](./src/main/java/com/banking/bankingsystem/service/TransactionalLedgerService.java) annotates `deposit`, `withdraw`, and `transfer` with `@Transactional(rollbackFor = Exception.class)`. On any validation failure or exception, Spring rolls back balance mutations and releases `FOR UPDATE` row locks *before* [`TransactionServiceImpl`](./src/main/java/com/banking/bankingsystem/service/TransactionServiceImpl.java) persists failure diagnostics in `AuditService.recordFailureInNewTx(...)` (`Propagation.REQUIRES_NEW`).
2. **Pessimistic Locking & Deadlock Prevention:** Every debit/credit acquires a pessimistic write lock (`@Lock(LockModeType.PESSIMISTIC_WRITE)` -> `SELECT ... FOR UPDATE`). Transfers lock both participating accounts in deterministic ascending ID order, preventing AB/BA circular-wait deadlocks, lost updates, and negative balances.
3. **Dual Idempotency:** Duplicate `transactionId` payloads are blocked both at the application layer (`existsByTransactionId`) and by a database `UNIQUE` constraint on `transactions.transaction_id` (`DataIntegrityViolationException` -> `DuplicateTransactionException` / HTTP `409 Conflict`).
4. **Index Choices:** Targeted B-Tree indexes (`idx_txn_source_account`, `idx_txn_dest_account`, `idx_txn_created_type`, `idx_txn_status`, `idx_txn_test_created`, `idx_failed_reason`, `idx_audit_txn_id`) accelerate ledger pagination and all 5 SQL reports without full table scans.

---

## Core Features & API Highlights

- **Sample JSON Compatibility:** `TransactionRequest` accepts both `sourceAccountId`/`destinationAccountId` and `@JsonAlias("sourceAccount")`/`@JsonAlias("destinationAccount")`.
- **Frozen Account & Suspended Customer Blocking:** `AccountController` locks accounts (`findByIdForUpdate`) and flushes status changes immediately; `TransactionalLedgerService.ensureActive(...)` rejects deposits, withdrawals, and transfers on non-`ACTIVE` accounts or `SUSPENDED` customers; `CustomerPortal.jsx` refreshes account state before opening transaction modals and polls silently in the background.
- **5 Analytical SQL Reports (Paginated + CSV Export):** Served via `GET /api/admin/reports/{reportType}` and `/export`:
  1. `top-10-accounts` — Top 10 accounts by transaction volume
  2. `failed-by-reason` — Failed transactions grouped by reason
  3. `daily-by-type` — Daily transaction amount by type
  4. `accounts-over-n` — Accounts with more than `N` transactions (`minTransactions`, default `5`)
  5. `customer-history` — Complete transaction history for a customer
- **Pagination Everywhere:** Implemented across `/api/transactions/paged`, `/api/admin/customers`, `/api/admin/reports/{reportType}`, and all Admin & Customer UI tables (`All Accounts`, `Transactions Ledger`, `Account Approval Queue`, `Customer Management` & linked accounts modal, `Admin Governance Audit Log`, `My Accounts`, `Account Applications`, `My Transactions`).

---

## Measured Performance (`50,000` Transactions per Worker Pool / `200,000` Total)

Measured using `LargeVolumeTransactionBenchmarkTest` across `1`, `5`, `10`, and `20` threads (`50,000` mixed transactions per pool, `200,000` total):

| Threads | Total Tx | Time | Success | Failed / Rolled Back | TPS | Ledger Balanced |
|---|---|---|---|---|---|---|
| 1 | 50,000 | 31,059 ms | 48,300 | 1,700 | 1,609.84 | `true` |
| 5 | 50,000 | 16,478 ms | 48,298 | 1,702 | **3,034.35** | `true` |
| 10 | 50,000 | 22,928 ms | 48,277 | 1,723 | 2,180.74 | `true` |
| 20 | 50,000 | 34,319 ms | 48,269 | 1,731 | 1,456.92 | `true` |

`SELECT COUNT(t) FROM Transaction t` across `199,944` committed ledger rows completed in **81 ms**. Peak throughput occurs at 5 worker threads; higher thread counts exhibit lock-contention diminishing returns on hot accounts (`sql` & bottleneck details in [`docs/SQL_REPORTS_AND_PERFORMANCE.md`](./docs/SQL_REPORTS_AND_PERFORMANCE.md)).

---

## Testing & Verification

- **Separate Unit Test Suite (`src/test/java/com/banking/bankingsystem/unit/`):** 25 Mockito/JUnit 5 tests across `TransactionServiceImplUnitTest` (10 tests including concurrent withdrawal contention & `@Transactional` verification), `AccountServiceUnitTest` (3), `AccountRequestServiceUnitTest` (3), `AccountControllerUnitTest` (3), `AuthControllerUnitTest` (3), and `SqlReportServiceUnitTest` (3).
- **Integration, ACID, Security & Concurrency Suite:** 17 Spring Boot tests (`BankingConcurrencyAndAcidTest` [5], `EnterpriseSecurityAndWorkflowTest` [5], `DuplicateTransactionIdempotencyTest` [2], `FailedTransactionPersistenceTest` [2], `BankingValidationMockitoTest` [2], `BankingSystemApplicationTests` [1]) plus `LargeVolumeTransactionBenchmarkTest` (`1` benchmark test running 200,000 transactions).

```powershell
# Unit tests only (25 tests in *UnitTest)
.\mvnw.cmd test "-Dtest=*UnitTest"

# Full unit + integration suite excluding 200k benchmark (42 tests)
.\mvnw.cmd test "-Dtest=!LargeVolumeTransactionBenchmarkTest"

# Mandatory concurrency, duplicate, and rollback JUnit integration tests (9 tests)
.\mvnw.cmd test "-Dtest=BankingConcurrencyAndAcidTest,DuplicateTransactionIdempotencyTest,FailedTransactionPersistenceTest"

# 200,000-transaction benchmark (50,000 per thread pool: 1, 5, 10, 20 threads)
.\mvnw.cmd test "-Dtest=LargeVolumeTransactionBenchmarkTest"
```