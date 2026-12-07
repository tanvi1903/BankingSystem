# Core Banking & Transaction Management System

Full-stack **Spring Boot + React** banking application with strict role-based access control (RBAC), pessimistic row locking (`@Lock(LockModeType.PESSIMISTIC_WRITE)`), deadlock prevention, account lifecycle governance, and real-time customer activity auditing.

## Quick Start (single Command)
```bash
npm run dev
```
* **React Frontend:** `http://localhost:5173`
* **Spring Boot Backend:** `http://localhost:8081`

## Portal Credentials
* **Customer Portal (Deposit, Withdraw, Transfer, Ledger & CSV Export):** `customer1` / `cust123`
* **Admin Governance Portal (Open Accounts, Freeze/Activate/Close, Logs & System Audit):** `admin` / `admin123`

## Core Architecture & Validations
* **ACID Transactions & Rollbacks:** Atomic `@Transactional` deposit, withdrawal, and inter-account transfers with full rollback on validation or constraint failure.
* **Concurrency & Race-Condition Protection:** Prevents double-spending under simultaneous withdrawals (e.g., Rs. 5,000 balance vs Rs. 3,000 + Rs. 4,000 concurrent requests) via pessimistic row locking (`SELECT ... FOR UPDATE`).
* **Deadlock Prevention:** Deterministic ascending account-number lock ordering across bidirectional transfers (`ACC1001 <-> ACC1002`), eliminating circular-wait deadlocks.
* **Account Lifecycle Governance (`ACTIVE`, `FROZEN`, `CLOSED`):** Enforces status transitions (`PATCH /api/accounts/{accountNumber}/status`) and immediately blocks transactions on frozen or closed accounts.
* **Global Exception Handling & Correlation Tracing:** Tags every incoming request with `X-Correlation-ID` and normalizes errors into structured JSON payloads.
* **Audit Trail & CSV Export:** Tracks customer activity logs, admin status updates, and blocked validation attempts in real time, with one-click CSV statement downloads.
* **Frontend UX & Error Feedback:** Light/Dark theme toggle, categorized alert banners (`ERR_INSUFFICIENT_FUNDS`, `ERR_ACCOUNT_STATUS`, `ERR_VALIDATION`, `ERR_UNAUTHORIZED`), and button loading spinners to prevent duplicate submissions.

## Database Schema & High-Volume Scale (`sql/`)
* **Normalized 3NF Schema (`sql/schema.sql`):** MySQL 8.0 InnoDB DDL for `customers`, `accounts`, `transactions`, and `audit_logs` with `CHECK` constraints (`balance >= 0.00`, `amount > 0.00`), `UNIQUE` constraints, `ON DELETE RESTRICT` foreign keys, and composite ledger indexes (`(account_id, created_at DESC)`).
* **50,000+ Transactions Scale Dataset (`sql/seed_50k_transactions.sql`):** Bulk SQL seed script for benchmarking high-volume ledger queries and balance consistency at scale.

## REST API Endpoints
* **Account Management (`/api/accounts`):**
  * `POST /api/accounts` — Open a new customer bank account (Admin)
  * `GET /api/accounts/{accountNumber}` — Fetch account details, status, and live balance
  * `PATCH /api/accounts/{accountNumber}/status` — Update account status to `ACTIVE`, `FROZEN`, or `CLOSED` (Admin)
* **Transactions (`/api/transactions`):**
  * `POST /api/transactions/deposit` — Deposit funds into an active account
  * `POST /api/transactions/withdraw` — Withdraw funds with pessimistic write lock and balance validation
  * `POST /api/transactions/transfer` — Atomic inter-account transfer with deadlock-safe lock ordering
  * `GET /api/transactions/{accountNumber}` — Retrieve chronological transaction history
* **Administration & Simulation (`/api/admin`):**
  * `GET /api/admin/audit-logs` — View system-wide activity and blocked-attempt audit logs
  * `GET /api/admin/reports` — Fetch platform-wide summary reporting metrics
  * `POST /api/admin/simulate-concurrency` — Trigger multi-threaded withdrawal contention simulation

## Testing & Verification (`mvn test`)
* **Mockito `@Mock` Validation Unit Tests:** Verifies service-layer rejections for insufficient funds, frozen/closed accounts, and invalid inputs in isolation.
* **ACID Rollback & Multi-Threaded Concurrency Tests:** Validates zero negative balances and exact ledger conservation (`Opening + Credits - Debits == Closing`) under parallel worker threads.
* **50,000+ Volume Benchmark (`LargeVolumeTransactionBenchmarkTest`):** Verifies ledger accuracy and query throughput across 50,000+ records.
