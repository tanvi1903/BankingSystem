# Enterprise Banking Transaction Processing System — Documentation

## 1. Overview
This project is a full-stack **Spring Boot 4.2.0 + MySQL 8.0 / H2 + React 19 (Vite)** banking application engineered for ACID correctness, high-throughput multi-threaded concurrency, strict Role-Based Access Control (RBAC), full auditability, paginated administration/reporting, and live performance benchmarking.

---

## 2. Technology Stack
| Layer | Technology |
|---|---|
| **Backend** | Java 17+, Spring Boot 4.2.0 (`spring-boot-starter-webmvc`, `data-jpa`, `security`, `validation`), Lombok |
| **Database** | MySQL 8.0+ (InnoDB, HikariCP max pool 40), H2 In-Memory DB (`MODE=MySQL`) for tests |
| **Frontend** | React + Vite (`frontend/`), bundled to `src/main/resources/static/` for standalone JAR execution |
| **Testing** | JUnit 5, Mockito (`@Mock`), Spring MockMvc, Multi-threaded `ExecutorService` ACID/benchmark tests |

---

## 3. Prerequisites & Running the Application

### Prerequisites
- **Java 17+** (verified with Java 21.0.9)
- **MySQL 8.0+** running on `localhost:3306` (database `banking_db` is auto-created if missing per `spring.datasource.url`)
- **Node.js & npm** (only needed if running the Vite dev server separately)

### Option A: Single-Command Full-Stack Dev Mode
From `banking-system/`:
```bash
npm run dev
```
Or on Windows PowerShell:
```powershell
.\start-demo.ps1
```
- **Frontend (Vite Dev Server):** `http://localhost:5173`
- **Backend (Spring Boot API):** `http://localhost:8081`

### Option B: Standalone Spring Boot JAR (Built-In Frontend Bundle)
`src/main/resources/static/` serves the built React production bundle directly on port `8081`:
```powershell
.\mvnw.cmd spring-boot:run
# Or run the packaged jar:
java -jar target/banking-system-0.0.1-SNAPSHOT.jar
```
Then open `http://localhost:8081/`.

### Database Configuration
Configured in [`src/main/resources/application.properties`](../src/main/resources/application.properties):
- `spring.datasource.url=jdbc:mysql://localhost:3306/banking_db?createDatabaseIfNotExist=true&...`
- `spring.sql.init.schema-locations=classpath:db/schema.sql`
- `spring.sql.init.data-locations=classpath:db/seed.sql`
- Connection pool: HikariCP (`maximum-pool-size=40`, `minimum-idle=10`)

---

## 4. Login Credentials & How to Log In

Seeded data in [`sql/seed_data.sql`](../sql/seed_data.sql) and [`src/main/resources/db/seed.sql`](../src/main/resources/db/seed.sql) uses readable plaintext passwords that `DataInitializer` and `AuthController` upgrade to BCrypt automatically. `DataInitializer` also guarantees active default Admin accounts on startup.

| Role | Email | Password | Notes |
|---|---|---|---|
| **Admin** | `admin@bankingsystem.com` | `Admin@123` | Default Admin provisioned by `DataInitializer` (`CUST000`) |
| **Admin** | `admin@banking.com` | `admin@123` | Secondary Admin provisioned by `DataInitializer` (`ADMIN001`) |
| **Admin (Seeded)** | `admin@newgenbank.in` | `Admin@123` | Seeded Ops Admin (`ADMIN01`) |
| **Customer** | `aarav.sharma@newgenbank.in` | `Pass@123` | Owns `ACC1001` (SAVINGS), `ACC1002` (CURRENT) |
| **Customer** | `priya.verma@newgenbank.in` | `Pass@123` | Owns `ACC2004` (SAVINGS) |
| **Customer** | `rohan.mehta@newgenbank.in` | `Pass@123` | Owns `ACC3001` (ACTIVE), `ACC4001` (FROZEN) |

**Login Steps:**
1. Navigate to `http://localhost:5173` (dev) or `http://localhost:8081` (bundled).
2. Enter an email and password from the table above (or register a new customer via **Register**, which creates a `PENDING` customer requiring Admin approval).
3. Admin logins route to the **Admin Governance Portal**; Customer logins route to the **Customer Banking Portal**.

---

## 5. Key Functional Guarantees

1. **Frozen & Suspended Enforcement:**
   - Freezing an account (`PATCH /api/accounts/{accountId}/status` with `status=FROZEN`) or suspending a customer (`SUSPENDED`) acquires a pessimistic row lock and flushes immediately.
   - Any subsequent `DEPOSIT`, `WITHDRAWAL`, or `TRANSFER` targeting that account (as source **or** destination) is rejected (`TX_REJECTED`), recorded in `failed_transaction` and `transaction_audit`, and rolled back cleanly.
2. **Idempotency:**
   - Every transaction requires a unique `transactionId` backed by a `UNIQUE` index on `transactions.transaction_id`. Duplicate IDs return `409 Conflict` (`DUPLICATE_TRANSACTION`).
3. **Pagination Everywhere:**
   - **Admin Portal:** Customer Management (server-side), Account Approval Queue & Audit Log, All Accounts, Transactions Ledger (`/api/transactions/paged`), Complete Admin Governance Audit Log, Inspect Customer linked accounts modal, 5 SQL Reports (server-side `page` & `size`), and Historical Performance Test Runs.
   - **Customer Portal:** My Accounts, Account Applications, and My Transactions (`/api/transactions/paged`).

---

## 6. REST API Reference

### Authentication (`/api/auth`)
- `POST /api/auth/login` — Authenticate via email + password; returns JWT token & profile
- `POST /api/auth/register` — Register a new customer (`PENDING` approval)
- `GET /api/auth/me` — Fetch current authenticated profile

### Accounts (`/api/accounts`)
- `GET /api/accounts` — List accounts (Admin sees all non-test accounts; Customer sees own accounts)
- `GET /api/accounts/directory` — Lookup active non-test destination accounts for transfers
- `GET /api/accounts/{accountId}` & `GET /api/accounts/{accountId}/balance` — Fetch account details/balance
- `GET /api/accounts/customer/{customerId}` — List accounts for a customer
- `POST /api/accounts/request` & `POST /api/accounts` — Open/request account
- `POST|PATCH|PUT /api/accounts/{accountId}/approve` — Approve pending account (Admin)
- `POST|PATCH|PUT /api/accounts/{accountId}/reject` — Reject pending account (Admin)
- `POST|PATCH|PUT /api/accounts/{accountId}/status` — Update status (`ACTIVE`, `FROZEN`, `INACTIVE`) (Admin)

### Account Opening Requests (`/api/account-requests`)
- `POST /api/account-requests` — Customer applies for a new account
- `GET /api/account-requests` — List applications (filterable by `status`)
- `POST|PATCH|PUT /api/account-requests/{requestId}/approve` & `/reject` — Admin review workflow

### Transactions (`/api/transactions`)
- `POST /api/transactions/process` — Unified transaction endpoint
- `POST /api/transactions/deposit` — Deposit into an `ACTIVE` account
- `POST /api/transactions/withdraw` — Withdraw from an `ACTIVE` account
- `POST /api/transactions/transfer` — Atomic inter-account transfer with ordered locks
- `GET /api/transactions/account/{accountId}` — Account transaction history
- `GET /api/transactions` — List transactions (supports `includeTest`)
- `GET /api/transactions/paged` — Paginated ledger (`page`, `size`, `includeTest`)

### Admin, Governance, SQL Reports & Benchmarks (`/api/admin`)
- `GET /api/admin/customers/stats`, `GET /api/admin/customers`, `GET /api/admin/customers/{customerId}`, `POST /api/admin/customers` — Paginated customer CRUD & search
- `POST|PATCH|PUT /api/admin/customers/{customerId}/approve|reject|status` — Customer KYC/lifecycle actions
- `GET /api/admin/summary`, `GET /api/admin/failed-transactions`, `GET /api/admin/audits`, `GET /api/admin/activity-logs`
- `POST /api/admin/benchmark`, `POST /api/admin/simulate/withdrawals`, `POST /api/admin/simulate/bidirectional-transfers`
- `POST /api/admin/performance-tests/start`, `GET /api/admin/performance-tests`, `GET /api/admin/performance-tests/{runId}/status`, `GET /api/admin/performance-tests/{runId}/stream` (SSE)
- `GET /api/admin/reports/{reportType}` & `GET /api/admin/reports/{reportType}/export` (CSV) — 5 SQL Reports (`top-10-accounts`, `failed-by-reason`, `daily-by-type`, `accounts-over-n`, `customer-history`)

---

## 7. Testing & Verification

### Separate Unit Test Suite (`src/test/java/com/banking/bankingsystem/unit/`)
- `TransactionServiceImplUnitTest` (7 tests) — Transfers, self-transfer rejection, missing destination, insufficient funds rollback/audit, frozen account blocking (deposit/withdraw/transfer), suspended customer blocking, duplicate idempotency, deposit success.
- `AccountServiceUnitTest` (3 tests) — Account lookup, status transitions, non-active status errors.
- `AccountRequestServiceUnitTest` (3 tests) — Request creation, approval provisioning, rejection.
- `AccountControllerUnitTest` (3 tests) — Freeze/activate/reject response & status assertions.
- `AuthControllerUnitTest` (3 tests) — Admin/customer login, BCrypt upgrade of plaintext seed password, rejection of unapproved/wrong password.
- `SqlReportServiceUnitTest` (3 tests) — Validates the 5 supported SQL reports, `minTransactions` parameter forwarding, pagination metadata, CSV export, and rejection of unsupported report keys.

### Integration, Concurrency & Benchmark Tests (`src/test/java/com/banking/bankingsystem/`)
- `BankingConcurrencyAndAcidTest` (4 tests) — Double-withdrawal race condition, bidirectional deadlock stress test, ACID transfer rollback, duplicate idempotency.
- `EnterpriseSecurityAndWorkflowTest` (5 tests) — RBAC enforcement, customer/account request approvals, frozen account & suspended customer blocking, seeded/default admin login, 5 SQL reports & `/api/transactions/paged`.
- `DuplicateTransactionIdempotencyTest` (2 tests)
- `FailedTransactionPersistenceTest` (2 tests)
- `BankingValidationMockitoTest` (2 tests)
- `BankingSystemApplicationTests` (1 test)
- `LargeVolumeTransactionBenchmarkTest` (1 test) — 52,000-transaction multi-threaded benchmark (1, 5, 10, 20 threads).

### Commands
```powershell
# Run unit tests only (22 tests)
.\mvnw.cmd test "-Dtest=*UnitTest"

# Run full unit + integration suite excluding 50k benchmark (38 tests)
.\mvnw.cmd test "-Dtest=!LargeVolumeTransactionBenchmarkTest"

# Run 52,000-transaction multi-threaded benchmark
.\mvnw.cmd test "-Dtest=LargeVolumeTransactionBenchmarkTest"

# Build frontend & lint
cd frontend
npm run lint
npm run build
```

---

## 8. Related Documentation Files
- **System Architecture & Sequences:** [`docs/ARCHITECTURE.md`](./ARCHITECTURE.md)
- **Entity-Relationship Diagram & Schema:** [`docs/ER_DIAGRAM.md`](./ER_DIAGRAM.md)
- **SQL Reports & Benchmark Performance:** [`docs/SQL_REPORTS_AND_PERFORMANCE.md`](./SQL_REPORTS_AND_PERFORMANCE.md)
- **Sample Execution Logs:** [`docs/sample-logs.log`](./sample-logs.log)
