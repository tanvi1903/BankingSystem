# Entity-Relationship Diagram & Database Schema

> **Database Engine:** MySQL 8.0+ (InnoDB) | **Test Engine:** H2 In-Memory (`MODE=MySQL`)  
> **Schema DDL:** [`sql/schema.sql`](../sql/schema.sql) and [`src/main/resources/db/schema.sql`](../src/main/resources/db/schema.sql)  
> **Seed Data:** [`sql/seed_data.sql`](../sql/seed_data.sql) and [`src/main/resources/db/seed.sql`](../src/main/resources/db/seed.sql)

---

## 1. Entity-Relationship Diagram (Mermaid)

```mermaid
erDiagram
    CUSTOMER ||--o{ ACCOUNT : "owns (1:N)"
    CUSTOMER ||--o{ ACCOUNT_REQUEST : "submits (1:N)"
    ACCOUNT ||--o| ACCOUNT_REQUEST : "fulfills (assigned_account_id)"
    ACCOUNT ||--o{ TRANSACTIONS : "source_account_id"
    ACCOUNT ||--o{ TRANSACTIONS : "destination_account_id"
    TRANSACTIONS ||--o{ TRANSACTION_AUDIT : "audited by (1:N)"
    TRANSACTIONS ||--o| FAILED_TRANSACTION : "failure detail (0:1)"

    CUSTOMER {
        varchar(20) customer_id PK
        varchar(100) full_name
        varchar(120) email UK
        varchar(20) phone UK
        varchar(255) password_hash
        varchar(20) role "ADMIN | CUSTOMER"
        varchar(20) status "PENDING | ACTIVE | REJECTED | SUSPENDED"
        varchar(20) kyc_status "PENDING | VERIFIED | REJECTED"
        varchar(255) rejection_reason
        bit is_test
        timestamp created_at
        timestamp updated_at
    }

    ACCOUNT {
        varchar(20) account_id PK
        varchar(20) customer_id FK
        varchar(20) account_type "SAVINGS | CURRENT | CORPORATE"
        decimal balance "DECIMAL(19,4) >= 0"
        varchar(20) status "PENDING | ACTIVE | INACTIVE | FROZEN | REJECTED"
        bit is_test
        bigint version "Optimistic version"
        timestamp created_at
        timestamp updated_at
    }

    ACCOUNT_REQUEST {
        varchar(30) request_id PK
        varchar(20) customer_id FK
        varchar(20) account_type "SAVINGS | CURRENT | CORPORATE"
        decimal initial_deposit "DECIMAL(19,4) >= 0"
        varchar(255) purpose
        varchar(20) status "PENDING | APPROVED | REJECTED"
        varchar(20) assigned_account_id FK
        varchar(255) rejection_reason
        varchar(20) reviewed_by
        timestamp requested_at
        timestamp reviewed_at
    }

    TRANSACTIONS {
        bigint id PK "AUTO_INCREMENT"
        varchar(50) transaction_id UK "Idempotency Key"
        varchar(20) type "DEPOSIT | WITHDRAWAL | TRANSFER"
        decimal amount "DECIMAL(19,4) > 0"
        varchar(20) source_account_id FK
        varchar(20) destination_account_id FK
        varchar(20) status "SUCCESS | FAILED | REJECTED"
        varchar(20) channel "ATM | WEB | MOBILE | BRANCH | SIMULATOR"
        bit is_test
        timestamp created_at
    }

    TRANSACTION_AUDIT {
        bigint audit_id PK "AUTO_INCREMENT"
        varchar(50) transaction_id FK
        varchar(100) thread_name
        bigint duration_ms
        decimal before_balance "DECIMAL(19,4)"
        decimal after_balance "DECIMAL(19,4)"
        timestamp logged_at
    }

    FAILED_TRANSACTION {
        bigint failure_id PK "AUTO_INCREMENT"
        varchar(50) transaction_id UK
        varchar(50) error_category
        varchar(255) failure_reason
        varchar(20) source_account_id
        varchar(20) destination_account_id
        decimal amount "DECIMAL(19,4)"
        timestamp failed_at
    }

    ADMIN_AUDIT_LOG {
        bigint log_id PK "AUTO_INCREMENT"
        varchar(40) entity_type
        varchar(50) entity_id
        varchar(40) action
        varchar(20) actor_id
        varchar(120) actor_email
        varchar(255) reason
        varchar(500) details
        timestamp created_at
    }

    PERFORMANCE_TEST_RUN {
        varchar(36) run_id PK
        varchar(120) triggered_by
        int thread_count
        int total_transactions
        int completed_transactions
        int successful_transactions
        int failed_transactions
        int pending_transactions
        bigint processing_time_ms
        double tps
        double avg_response_time_ms
        double min_response_time_ms
        double max_response_time_ms
        double success_rate
        double failure_rate
        varchar(20) status "RUNNING | COMPLETED | FAILED"
        varchar(500) summary
        timestamp started_at
        timestamp completed_at
    }
```

---

## 2. Table Breakdown & Normalization (3NF)

| Table | Purpose | Key Constraints & Integrity Rules | Indexes |
|---|---|---|---|
| `customer` | Master identity store for `CUSTOMER` and `ADMIN` actors | `PK(customer_id)`, `UNIQUE(email)`, `UNIQUE(phone)`, `CHECK` on `role`, `status`, `kyc_status` | `idx_customer_status`, `idx_customer_role_test` |
| `account` | Bank accounts & live balances | `PK(account_id)`, `FK(customer_id -> customer)` (`ON DELETE RESTRICT ON UPDATE CASCADE`), `CHECK(balance >= 0.0000)`, `CHECK` on `account_type`, `status` | `idx_account_customer`, `idx_account_status`, `idx_account_test` |
| `account_request` | Customer applications for new accounts reviewed by Admins | `PK(request_id)`, `FK(customer_id -> customer)`, `FK(assigned_account_id -> account)`, `CHECK(initial_deposit >= 0.0000)` | `idx_accreq_customer`, `idx_accreq_status`, `idx_accreq_requested_at` |
| `transactions` | Immutable transaction ledger & DB-level idempotency | `PK(id)`, `UNIQUE(transaction_id)`, `FK(source_account_id -> account)`, `FK(destination_account_id -> account)`, `CHECK(amount > 0.0000)` | `idx_txn_source_account`, `idx_txn_dest_account`, `idx_txn_created_type`, `idx_txn_status`, `idx_txn_test_created` |
| `transaction_audit` | Per-transaction thread, timing, and balance before/after trail | `PK(audit_id)`, `FK(transaction_id -> transactions.transaction_id)` | `idx_audit_txn_id` |
| `failed_transaction` | Categorized operational diagnostics for `FAILED` & `REJECTED` transactions | `PK(failure_id)`, `UNIQUE(transaction_id)` | `idx_failed_reason(error_category, failure_reason)` |
| `admin_audit_log` | Governance log for approvals, rejections, freezes, status changes, and benchmarks | `PK(log_id)` | `idx_admin_audit_entity`, `idx_admin_audit_created` |
| `performance_test_run` | Persistent metrics for 50k multi-threaded benchmark runs | `PK(run_id)`, `CHECK(status IN ('RUNNING','COMPLETED','FAILED'))` | `idx_perf_started_at` |

### Why 3NF & Audit Separation?
1. **No transitive balance dependencies:** Current balance lives solely in `account.balance`; historical balance transitions are captured in `transaction_audit (before_balance, after_balance)` rather than duplicating balances across `transactions`.
2. **Failure isolation (`REQUIRES_NEW`):** `failed_transaction` and `transaction_audit` records for failed/rejected transactions commit in an independent transaction boundary via `AuditService.recordFailureInNewTx(...)`, ensuring ledger rollbacks never erase diagnostic records.
3. **Test/Production isolation:** `is_test` flags on `customer`, `account`, and `transactions` prevent isolated 50k benchmark workloads (`PERF-ACC-*`, `PERF-FRZ-*`, `channel = 'SIMULATOR'`) from skewing customer balances or default SQL reports.
