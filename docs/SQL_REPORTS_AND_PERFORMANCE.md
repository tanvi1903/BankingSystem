# SQL Analytical Reports & Performance Benchmark Report

> **Implemented In:** [`SqlReportService.java`](../src/main/java/com/banking/bankingsystem/service/SqlReportService.java), [`SqlReportController.java`](../src/main/java/com/banking/bankingsystem/controller/SqlReportController.java), [`sql/reports_and_analysis.sql`](../sql/reports_and_analysis.sql), [`PerformanceTestService.java`](../src/main/java/com/banking/bankingsystem/service/PerformanceTestService.java), and [`LargeVolumeTransactionBenchmarkTest.java`](../src/test/java/com/banking/bankingsystem/LargeVolumeTransactionBenchmarkTest.java)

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

## 2. Query Optimization & Indexing Strategy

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

---

## 3. Measured 50,000+ Multi-Thread Benchmark Performance

Executed via `LargeVolumeTransactionBenchmarkTest.runFiftyThousandPlusMultiThreadBenchmark` (52,000 mixed transactions: 40% Deposits, 40% Withdrawals, 20% Transfers with intentional frozen-account & insufficient-balance rollback cases across 1, 5, 10, and 20 worker threads on H2 in `MODE=MySQL`):

| Thread Pool Size | Total Transactions | Total Elapsed Time | Succeeded | Failed / Rolled Back | Throughput (TPS) | Zero Ledger Corruption |
|---|---|---|---|---|---|---|
| **1 thread** | 13,000 | 9,311 ms | 12,558 | 442 | **1,396.20 TPS** | `true` |
| **5 threads** | 13,000 | 2,436 ms | 12,558 | 442 | **5,336.62 TPS** | `true` |
| **10 threads** | 13,000 | 2,242 ms | 12,558 | 442 | **5,798.39 TPS** | `true` |
| **20 threads** | 13,000 | 1,988 ms | 12,558 | 442 | **6,539.24 TPS** | `true` |
| **Total** | **52,000** | **23.78 s** (full test) | **50,232** | **1,768** | **Peak 6,539.24 TPS** | **100% Balanced** |

### Scale Query Timing
- **Full Ledger Count (`SELECT COUNT(t) FROM Transaction t` across 52,000 rows):** **33 ms**
- **Throughput Scaling:** Moving from `1` thread (`1,396.20 TPS`) to `20` threads (`6,539.24 TPS`) yielded a **4.68x throughput speedup** while enforcing pessimistic row locks, ordered transfer locking, and zero ledger corruption.

### Throughput Chart (Measured TPS by Thread Count)

```mermaid
xychart-beta
    title "Measured Throughput (TPS) Across Thread Pool Sizes (13,000 tx/run)"
    x-axis ["1 Thread", "5 Threads", "10 Threads", "20 Threads"]
    y-axis "Transactions Per Second (TPS)" 0 --> 7000
    bar [1396.20, 5336.62, 5798.39, 6539.24]
    line [1396.20, 5336.62, 5798.39, 6539.24]
```

> **Note:** In live MySQL runs triggered from the Admin UI (`PerformanceTestService`), batch runs execute against 60 isolated `ACTIVE` test accounts (`PERF-ACC-001`..`060`) + 2 `FROZEN` test accounts (`PERF-FRZ-001`..`002`), streaming live SSE snapshots every `400 ms` and saving summary telemetry in `performance_test_run`.
