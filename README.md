# Multi-Threaded Banking Transaction Processing System

Full-stack **Spring Boot 4.2.0 + MySQL 8.0 / H2 + React (Vite)** banking system featuring ACID transactions, pessimistic row locking (`SELECT ... FOR UPDATE`), deterministic deadlock-free transfer lock ordering, strict JWT + RBAC enforcement, frozen-account/suspended-customer transaction blocking, full UI/API pagination, 5 paginated SQL analytical reports, a 50k+ multi-threaded benchmark engine, and a dedicated Mockito unit test suite.

---

## Documentation Index

| Document | Description |
|---|---|
| [`docs/DOCUMENTATION.md`](./docs/DOCUMENTATION.md) | Complete system documentation, setup guide, login instructions, API reference, and testing guide |
| [`docs/ARCHITECTURE.md`](./docs/ARCHITECTURE.md) | Layered architecture, JWT security chain, pessimistic locking sequence diagram, and SSE benchmark design |
| [`docs/ER_DIAGRAM.md`](./docs/ER_DIAGRAM.md) | Full 8-table Mermaid ER diagram, normalization rules, `CHECK`/`FK` constraints, and indexes |
| [`docs/SQL_REPORTS_AND_PERFORMANCE.md`](./docs/SQL_REPORTS_AND_PERFORMANCE.md) | All 5 SQL reports, `EXPLAIN` index strategy, and measured 200,000-transaction benchmark (50,000 per thread pool) metrics |
| [`docs/sample-logs.log`](./docs/sample-logs.log) | Captured SLF4J execution logs (boot, concurrency contention, frozen-account rejections, idempotency, 52k benchmark) |

---

## Quick Start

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
        Admin["AdminPortal (Approvals, Accounts, Audit, Reports, Benchmark)"]
    end

    subgraph Security["Spring Security Pipeline"]
        Corr["RequestCorrelationFilter (X-Correlation-ID + MDC)"]
        Jwt["JwtAuthenticationFilter (Stateless Bearer JWT)"]
        Rbac["RBAC (@PreAuthorize ROLE_ADMIN / ROLE_CUSTOMER)"]
    end

    subgraph Core["REST Controllers & Services"]
        TxSvc["TransactionServiceImpl (TransactionTemplate + Ordered Pessimistic Locks)"]
        Audit["AuditService (MANDATORY success / REQUIRES_NEW failure)"]
        AccCtrl["AccountController / AccountService / AccountRequestService"]
        RepSvc["SqlReportService (5 Paginated SQL Reports + CSV)"]
        PerfSvc["PerformanceTestService (ThreadPool + SSE Live Stream)"]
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

## Core Features & Fixes

- **Frozen Account & Suspended Customer Blocking:** `AccountController` locks accounts (`findByIdForUpdate`) and flushes status changes immediately; `TransactionServiceImpl.ensureActive(...)` rejects deposits, withdrawals, and transfers on non-`ACTIVE` accounts or `SUSPENDED` customers; `CustomerPortal.jsx` refreshes account state before opening transaction modals and polls silently in the background.
- **5 Analytical SQL Reports (Paginated + CSV Export):** Served via `GET /api/admin/reports/{reportType}` and `/export`:
  1. `top-10-accounts` — Top 10 accounts by transaction volume
  2. `failed-by-reason` — Failed transactions grouped by reason
  3. `daily-by-type` — Daily transaction amount by type
  4. `accounts-over-n` — Accounts with more than `N` transactions (`minTransactions`, default `5`)
  5. `customer-history` — Complete transaction history for a customer
- **Pagination Everywhere:** Implemented across `/api/transactions/paged`, `/api/admin/customers`, `/api/admin/reports/{reportType}`, and all Admin & Customer UI tables (`All Accounts`, `Transactions Ledger`, `Account Approval Queue`, `Customer Management` & linked accounts modal, `Admin Governance Audit Log`, `Performance Test Runs`, `My Accounts`, `Account Applications`, `My Transactions`).

---

## Measured Performance (`52,000` Transactions Benchmark)

Measured using `LargeVolumeTransactionBenchmarkTest` across `1`, `5`, `10`, and `20` threads (`13,000` mixed transactions per pool, `52,000` total):

| Threads | Total Tx | Time | Success | Failed / Rolled Back | TPS | Ledger Balanced |
|---|---|---|---|---|---|---|
| 1 | 13,000 | 9,311 ms | 12,558 | 442 | 1,396.20 | `true` |
| 5 | 13,000 | 2,436 ms | 12,558 | 442 | 5,336.62 | `true` |
| 10 | 13,000 | 2,242 ms | 12,558 | 442 | 5,798.39 | `true` |
| 20 | 13,000 | 1,988 ms | 12,558 | 442 | **6,539.24** | `true` |

`SELECT COUNT(t) FROM Transaction t` across all `52,000` rows completed in **33 ms**. Full breakdown in [`docs/SQL_REPORTS_AND_PERFORMANCE.md`](./docs/SQL_REPORTS_AND_PERFORMANCE.md).

---

## Testing & Verification

- **Separate Unit Test Suite (`src/test/java/com/banking/bankingsystem/unit/`):** 22 Mockito/JUnit 5 tests across `TransactionServiceImplUnitTest`, `AccountServiceUnitTest`, `AccountRequestServiceUnitTest`, `AccountControllerUnitTest`, `AuthControllerUnitTest`, and `SqlReportServiceUnitTest`.
- **Integration, ACID, Security & Concurrency Suite:** 16 Spring Boot tests (`BankingConcurrencyAndAcidTest`, `EnterpriseSecurityAndWorkflowTest`, `DuplicateTransactionIdempotencyTest`, `FailedTransactionPersistenceTest`, `BankingValidationMockitoTest`, `BankingSystemApplicationTests`) plus `LargeVolumeTransactionBenchmarkTest` (200k benchmark: 50,000 per pool).

```powershell
# Unit tests only (22 passed)
.\mvnw.cmd test "-Dtest=*UnitTest"

# Full unit + integration suite excluding benchmark (38 passed)
.\mvnw.cmd test "-Dtest=!LargeVolumeTransactionBenchmarkTest"

# 200,000-transaction benchmark (50,000 per thread pool) (1 passed)
.\mvnw.cmd test "-Dtest=LargeVolumeTransactionBenchmarkTest"
```
