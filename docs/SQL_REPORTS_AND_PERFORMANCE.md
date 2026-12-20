# SQL Analytical Reports & Performance Benchmark Report

> **Implemented In:** [`SqlReportService.java`](../src/main/java/com/banking/bankingsystem/service/SqlReportService.java), [`SqlReportController.java`](../src/main/java/com/banking/bankingsystem/controller/SqlReportController.java), [`sql/reports_and_analysis.sql`](../sql/reports_and_analysis.sql), [`sql/seed_50k_transactions.sql`](../sql/seed_50k_transactions.sql), and [`LargeVolumeTransactionBenchmarkTest.java`](../src/test/java/com/banking/bankingsystem/LargeVolumeTransactionBenchmarkTest.java)

---

## 1. The 5 Analytical SQL Reports (Paginated + CSV Export)

All 5 reports are exposed under `GET /api/admin/reports/{reportType}` and `GET /api/admin/reports/{reportType}/export` (Admin role required), supporting `startDate`, `endDate`, `customerId`, `minTransactions` (default `5`), `includeTest` (default `false`), `page` (default `0`), `size` (default `10`, max `100`), `sortBy`, and `sortDir`.

| # | Report Key | Title | Key SQL Technique | Summary Metrics & Chart |
|---|---|---|---|---|
| 1 | `top-10-accounts` | Top 10 Accounts by Transaction Volume | `JOIN` + `LEFT JOIN` (`source` OR `dest`), `SUM(CASE ...)`, `LIMIT 10` cap | Top accounts returned, page tx count, settled volume; bar chart by `account_id` |
| 2 | `failed-by-reason` | Failed Transactions Grouped by Reason | `LEFT JOIN transactions`, `GROUP BY error_category, failure_reason` | Total failed tx, distinct reasons, attempted amount; bar chart by `error_category` |
| 3 | `daily-by-type` | Daily Transaction Amount by Type | `CAST(t.created_at AS DATE)` + `GROUP BY date, type` where `status = 'SUCCESS'` | Total settled tx, total settled amount, average amount; bar chart by `t.type` |
| 4 | `accounts-over-n` | Accounts with More Than N Transactions | `GROUP BY a.account_id ... HAVING COUNT(t.id) > ?` (`minTransactions`) | Threshold `N`, matching accounts, page gross flow; bar chart by `account_id` |
| 5 | `customer-history` | Complete Transaction History for a Customer | 5-table join (`customer -> account -> transactions -> transaction_audit -> failed_transaction`) | Total entries, success vs failed/rejected counts, settled volume; bar chart by `status` |

### Core SQL Reference

#### Report 1: Top 10 Accounts by Transaction Volume
```sql
SELECT a.account_id,
       c.full_name AS customer_name,
       a.account_type,
       a.status AS account_status,
       COUNT(t.id) AS total_transactions,
       SUM(CASE WHEN t.status = 'SUCCESS' THEN 1 ELSE 0 END) AS successful_tx_count,
       COALESCE(SUM(CASE WHEN t.status = 'SUCCESS' THEN t.amount ELSE 0 END), 0) AS total_settled_volume,
       a.balance AS current_balance
FROM account a
JOIN customer c ON c.customer_id = a.customer_id
LEFT JOIN transactions t
  ON (t.source_account_id = a.account_id OR t.destination_account_id = a.account_id)
 AND t.is_test = 0
WHERE a.is_test = 0
GROUP BY a.account_id, c.full_name, a.account_type, a.status, a.balance
ORDER BY total_settled_volume DESC, total_transactions DESC
LIMIT 10;
```

#### Report 2: Failed Transactions Grouped by Reason
```sql
SELECT ft.error_category,
       ft.failure_reason,
       COALESCE(t.status, 'REJECTED') AS transaction_status,
       COUNT(*) AS failure_count,
       COALESCE(SUM(ft.amount), 0) AS total_attempted_amount,
       MAX(ft.failed_at) AS last_seen_at
FROM failed_transaction ft
LEFT JOIN transactions t ON t.transaction_id = ft.transaction_id
WHERE (t.is_test IS NULL OR t.is_test = 0)
GROUP BY ft.error_category, ft.failure_reason, COALESCE(t.status, 'REJECTED')
ORDER BY failure_count DESC;
```

#### Report 3: Daily Transaction Amount by Type
```sql
SELECT CAST(t.created_at AS DATE) AS business_date,
       t.type AS transaction_type,
       COUNT(*) AS settled_count,
       COALESCE(SUM(t.amount), 0) AS total_amount,
       ROUND(COALESCE(AVG(t.amount), 0), 2) AS avg_amount,
       COALESCE(MAX(t.amount), 0) AS max_amount
FROM transactions t
WHERE t.status = 'SUCCESS'
  AND t.is_test = 0
GROUP BY CAST(t.created_at AS DATE), t.type
ORDER BY business_date DESC, total_amount DESC;
```

#### Report 4: Accounts with More Than N Transactions (`N = 5` default)
```sql
SELECT a.account_id,
       c.full_name AS customer_name,
       a.status AS account_status,
       COUNT(t.id) AS transaction_count,
       COALESCE(SUM(t.amount), 0) AS gross_monetary_flow,
       a.balance AS current_balance
FROM account a
JOIN customer c ON c.customer_id = a.customer_id
JOIN transactions t
  ON (t.source_account_id = a.account_id OR t.destination_account_id = a.account_id)
WHERE a.is_test = 0 AND t.is_test = 0
GROUP BY a.account_id, c.full_name, a.status, a.balance
HAVING COUNT(t.id) > 5
ORDER BY transaction_count DESC;
```

#### Report 5: Complete Transaction History for a Customer
```sql
SELECT c.customer_id,
       c.full_name AS customer_name,
       a.account_id,
       t.transaction_id,
       t.type AS transaction_type,
       t.channel,
       t.source_account_id,
       t.destination_account_id,
       t.amount,
       t.status,
       ta.before_balance,
       ta.after_balance,
       ta.duration_ms,
       ft.failure_reason,
       t.created_at
FROM customer c
JOIN account a ON a.customer_id = c.customer_id
JOIN transactions t ON (t.source_account_id = a.account_id OR t.destination_account_id = a.account_id)
LEFT JOIN transaction_audit ta ON ta.transaction_id = t.transaction_id
LEFT JOIN failed_transaction ft ON ft.transaction_id = t.transaction_id
WHERE a.is_test = 0 AND t.is_test = 0 AND c.customer_id = ?
ORDER BY t.created_at DESC;
```

---

## 2. Query Optimization, Indexing & `EXPLAIN ANALYZE` Observations

The schema in [`sql/schema.sql`](../sql/schema.sql) and [`sql/reports_and_analysis.sql`](../sql/reports_and_analysis.sql) pairs reporting queries with targeted B-Tree indexes:

| Index | Table | Columns | Query Benefit |
|---|---|---|---|
| `idx_txn_source_account` | `transactions` | `(source_account_id)` | Fast customer/account debit ledger lookups |
| `idx_txn_dest_account` | `transactions` | `(destination_account_id)` | Fast incoming credit statement lookups |
| `idx_txn_created_type` | `transactions` | `(created_at, type)` | Date-range & type aggregations in Report 3 |
| `idx_txn_status` | `transactions` | `(status)` | Filters `status = 'SUCCESS'` without full scan |
| `idx_txn_test_created` | `transactions` | `(is_test, created_at)` | Excludes `is_test = 1` benchmark noise from operational reports |
| `idx_failed_reason` | `failed_transaction` | `(error_category, failure_reason)` | Index-assisted grouping in Report 2 |
| `idx_audit_txn_id` | `transaction_audit` | `(transaction_id)` | O(log N) balance snapshot lookup for Report 5 |

### `EXPLAIN ANALYZE` Observations (Documented in [`sql/reports_and_analysis.sql`](../sql/reports_and_analysis.sql))
1. **Source Account Chronological Statement Lookup (`WHERE source_account_id = 'ACC1001' ORDER BY created_at DESC LIMIT 25`):** Uses `idx_txn_source_account` to narrow candidate rows to the single account before sorting the top 25, avoiding a full 50k+ ledger scan.
2. **Daily Settled Volume Aggregation (`WHERE status = 'SUCCESS' AND created_at >= NOW() - INTERVAL 30 DAY GROUP BY DATE(created_at), type`):** Uses `idx_txn_created_type` and `idx_txn_status` to bound the date window and exclude rejected/failed rows before grouping.
3. **Failure Root-Cause Grouping (`SELECT error_category, COUNT(*), SUM(amount) FROM failed_transaction GROUP BY error_category`):** Uses `idx_failed_reason` so failure summaries aggregate only failed records without scanning the much larger `transactions` ledger.

---

## 3. Measured 50,000+ Multi-Thread Benchmark Performance

Executed via `LargeVolumeTransactionBenchmarkTest.runFiftyThousandPlusMultiThreadBenchmark` (`50,000` mixed transactions per worker-pool run = `200,000` total transactions: 40% Deposits, 40% Withdrawals, 20% Transfers with intentional frozen-account & insufficient-balance rollback cases across `1`, `5`, `10`, and `20` worker threads on H2 in `MODE=MySQL`):

| Worker Threads | Total Transactions | Total Elapsed Time | Succeeded | Failed / Rolled Back | Throughput (TPS) | Zero Ledger Corruption |
|---|---|---|---|---|---|---|
| **1 thread** | 50,000 | 31,059 ms | 48,300 | 1,700 | **1,609.84 TPS** | `true` |
| **5 threads** | 50,000 | 16,478 ms | 48,298 | 1,702 | **3,034.35 TPS** | `true` |
| **10 threads** | 50,000 | 22,928 ms | 48,277 | 1,723 | **2,180.74 TPS** | `true` |
| **20 threads** | 50,000 | 34,319 ms | 48,269 | 1,731 | **1,456.92 TPS** | `true` |
| **Total (4 pools)** | **200,000** | **117.3 s** (full test) | **193,144** | **6,856** | **Peak 3,034.35 TPS @ 5 threads** | **100% Balanced** |

### Scale Query Timing
- **Full Ledger Count (`SELECT COUNT(t) FROM Transaction t` across `199,944` committed DB ledger rows):** **81 ms** (`56` excess-contention attempts rolled back cleanly via `CannotAcquireLockException` / lock timeout under 5-20 thread contention while keeping **zero ledger corruption**).

### Throughput Chart (Measured TPS by Worker Count)

```mermaid
xychart-beta
    title "Measured Throughput (TPS) Across Worker Pool Sizes (50,000 tx/run)"
    x-axis ["1 Thread", "5 Threads", "10 Threads", "20 Threads"]
    y-axis "Transactions Per Second (TPS)" 0 --> 3500
    bar [1609.84, 3034.35, 2180.74, 1456.92]
    line [1609.84, 3034.35, 2180.74, 1456.92]
```

---

## 4. Database Bottleneck & Diminishing Returns Analysis

Notice how throughput jumps **1.88x** from `1` thread (`1,609.84 TPS`) to `5` threads (`3,034.35 TPS`), then exhibits classic **negative scaling / diminishing returns** at `10` threads (`2,180.74 TPS`) and `20` threads (`1,456.92 TPS`):

1. **Hot-Row Lock Contention (`SELECT ... FOR UPDATE`):** All 50,000 transactions per pool target just 4 active accounts (`ACC1001`, `ACC1002`, `ACC2004`, `ACC3001`). By Amdahl's Law, pessimistic write locks serialize concurrent mutations per account row, and transfers lock two rows at once — so raising threads from 5 to 20 creates long lock-wait queues instead of parallel progress (and caused 56 H2 lock-timeout rollbacks, all rolled back cleanly with `ledgerBalanced=true`).
2. **Database Lock Manager & Context-Switching Overhead:** At 10–20 concurrent threads, worker threads repeatedly block, wake up, and contend on lock acquisition + Hibernate flush coordination, burning CPU cycles on thread context switches.
3. **Commit Log / WAL & Index Write Amplification:** Each successful transaction flushes three writes (`account` balance update + `transactions` row insert + `transaction_audit` insert) and updates secondary B-Tree indexes (`idx_txn_source_account`, `idx_txn_dest_account`, `idx_txn_created_type`, `idx_txn_status`).
4. **Connection Pool Boundaries:** When worker threads compete near or above pool concurrency limits, waiting for HikariCP connections (`maximum-pool-size=40` in MySQL config) plus separate `REQUIRES_NEW` connections on failures adds queueing latency.
