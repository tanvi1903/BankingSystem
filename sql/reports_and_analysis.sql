-- ============================================================================
-- Core Banking & Transaction Engine - Reporting & Query Optimization Analysis
-- ============================================================================
-- Target Database: MySQL 8.0+ (banking_db)
-- Aligns 1:1 with normalized schema & composite indexes in sql/schema.sql
-- ============================================================================

USE banking_db;

-- ============================================================================
-- REPORT 1: Daily Transaction Volume & Net Cash-Flow Summary (by Type & Outcome)
-- Purpose : Tracks daily operational throughput, gross volume, average ticket
--           size, and success rate across DEPOSIT, WITHDRAWAL, and TRANSFERS.
-- ============================================================================
SELECT
    DATE(t.created_at)                                                  AS tx_date,
    t.type                                                              AS transaction_type,
    COUNT(*)                                                            AS total_attempts,
    SUM(CASE WHEN t.outcome = 'SUCCESS' THEN 1 ELSE 0 END)              AS successful_count,
    SUM(CASE WHEN t.outcome <> 'SUCCESS' THEN 1 ELSE 0 END)             AS failed_or_rejected_count,
    ROUND(
        100.0 * SUM(CASE WHEN t.outcome = 'SUCCESS' THEN 1 ELSE 0 END) / COUNT(*),
        2
    )                                                                   AS success_rate_pct,
    COALESCE(SUM(CASE WHEN t.outcome = 'SUCCESS' THEN t.amount END), 0) AS settled_volume,
    ROUND(
        COALESCE(AVG(CASE WHEN t.outcome = 'SUCCESS' THEN t.amount END), 0),
        2
    )                                                                   AS avg_settled_amount
FROM transactions t
GROUP BY DATE(t.created_at), t.type
ORDER BY tx_date DESC, settled_volume DESC;


-- ============================================================================
-- REPORT 2: Customer Portfolio & Liquidity Exposure Ranking
-- Purpose : Aggregates active/frozen account counts and total liquidity per
--           customer, ranking top depositors using window functions (DENSE_RANK).
-- ============================================================================
SELECT
    DENSE_RANK() OVER (ORDER BY COALESCE(SUM(a.balance), 0) DESC)        AS liquidity_rank,
    c.id                                                                AS customer_id,
    c.full_name,
    c.email,
    COUNT(a.id)                                                         AS total_accounts,
    SUM(CASE WHEN a.status = 'ACTIVE' THEN 1 ELSE 0 END)                AS active_accounts,
    SUM(CASE WHEN a.status = 'FROZEN' THEN 1 ELSE 0 END)                AS frozen_accounts,
    COALESCE(SUM(a.balance), 0.00)                                      AS total_balance,
    ROUND(
        100.0 * COALESCE(SUM(a.balance), 0) /
        NULLIF(SUM(COALESCE(SUM(a.balance), 0)) OVER (), 0),
        2
    )                                                                   AS bank_liquidity_share_pct
FROM customers c
LEFT JOIN accounts a
    ON a.customer_id = c.id
GROUP BY c.id, c.full_name, c.email
ORDER BY total_balance DESC, c.id ASC;


-- ============================================================================
-- REPORT 3: Failed & Rejected Transaction Root-Cause Analysis
-- Purpose : Surfaces operational bottlenecks, insufficient-balance declines,
--           frozen-account rejections, and duplicate-reference collisions.
-- ============================================================================
SELECT
    t.outcome                                                           AS failure_category,
    COALESCE(t.failure_reason, 'UNSPECIFIED_ERROR')                     AS failure_reason,
    t.type                                                              AS transaction_type,
    COUNT(*)                                                            AS incident_count,
    COUNT(DISTINCT t.account_id)                                        AS impacted_accounts,
    SUM(t.amount)                                                       AS attempted_amount_total,
    MIN(t.created_at)                                                   AS first_seen_at,
    MAX(t.created_at)                                                   AS last_seen_at
FROM transactions t
WHERE t.outcome IN ('FAILED', 'REJECTED')
GROUP BY t.outcome, COALESCE(t.failure_reason, 'UNSPECIFIED_ERROR'), t.type
ORDER BY incident_count DESC, attempted_amount_total DESC;


-- ============================================================================
-- REPORT 4: High-Value Account Activity & Rolling 7-Day Velocity Alert Report
-- Purpose : Identifies accounts exhibiting unusually high outflow velocity or
--           repeated rapid debits for risk & compliance review.
-- ============================================================================
SELECT
    a.account_number,
    c.full_name                                                         AS account_holder,
    a.account_type,
    a.status                                                            AS account_status,
    a.balance                                                           AS current_balance,
    COUNT(t.id)                                                         AS debit_tx_count_7d,
    COALESCE(SUM(t.amount), 0.00)                                       AS total_outflow_7d,
    MAX(t.amount)                                                       AS max_single_debit_7d
FROM accounts a
JOIN customers c
    ON c.id = a.customer_id
JOIN transactions t
    ON t.account_id = a.id
WHERE t.outcome = 'SUCCESS'
  AND t.type IN ('WITHDRAWAL', 'TRANSFER_OUT')
  AND t.created_at >= NOW() - INTERVAL 7 DAY
GROUP BY a.id, a.account_number, c.full_name, a.account_type, a.status, a.balance
HAVING COUNT(t.id) >= 3 OR SUM(t.amount) >= 10000.00
ORDER BY total_outflow_7d DESC;


-- ============================================================================
-- REPORT 5: Ledger Reconciliation & Balance Integrity Audit
-- Purpose : Verifies double-entry/ledger consistency by comparing each account's
--           stored balance against net settled credits minus settled debits.
-- ============================================================================
WITH ledger_net AS (
    SELECT
        t.account_id,
        COALESCE(SUM(
            CASE
                WHEN t.outcome = 'SUCCESS' AND t.type IN ('DEPOSIT', 'TRANSFER_IN')  THEN  t.amount
                WHEN t.outcome = 'SUCCESS' AND t.type IN ('WITHDRAWAL', 'TRANSFER_OUT') THEN -t.amount
                ELSE 0.00
            END
        ), 0.00) AS computed_net_balance,
        COUNT(CASE WHEN t.outcome = 'SUCCESS' THEN 1 END) AS settled_tx_count
    FROM transactions t
    GROUP BY t.account_id
)
SELECT
    a.account_number,
    c.full_name                                                         AS customer_name,
    a.status,
    a.balance                                                           AS recorded_balance,
    COALESCE(ln.computed_net_balance, 0.00)                             AS ledger_computed_balance,
    (a.balance - COALESCE(ln.computed_net_balance, 0.00))               AS discrepancy,
    COALESCE(ln.settled_tx_count, 0)                                    AS settled_tx_count,
    CASE
        WHEN a.balance = COALESCE(ln.computed_net_balance, 0.00) THEN 'RECONCILED'
        ELSE 'MISMATCH_ALERT'
    END                                                                 AS reconciliation_status
FROM accounts a
JOIN customers c
    ON c.id = a.customer_id
LEFT JOIN ledger_net ln
    ON ln.account_id = a.id
ORDER BY ABS(a.balance - COALESCE(ln.computed_net_balance, 0.00)) DESC, a.account_number ASC;


-- ============================================================================
-- PERFORMANCE & INDEX OPTIMIZATION PLANS (3 EXPLAIN ANALYZE QUERIES)
-- ============================================================================

-- ----------------------------------------------------------------------------
-- EXPLAIN ANALYZE #1: Paginated Account Statement History
-- Index Leveraged : idx_transactions_account_created (account_id, created_at DESC)
-- Optimization    : Index range scan in reverse chronological order avoids an
--                   expensive O(N log N) filesort across 50,000+ ledger rows.
-- ----------------------------------------------------------------------------
EXPLAIN ANALYZE
SELECT
    t.reference_id,
    t.type,
    t.counterparty_account,
    t.amount,
    t.balance_after,
    t.outcome,
    t.created_at
FROM transactions t
WHERE t.account_id = 1
ORDER BY t.created_at DESC
LIMIT 25 OFFSET 0;


-- ----------------------------------------------------------------------------
-- EXPLAIN ANALYZE #2: Operational Failure Aggregation by Type & Time Window
-- Index Leveraged : idx_transactions_type_outcome_created (type, outcome, created_at)
-- Optimization    : Composite covering-prefix lookup prunes SUCCESS rows directly
--                   in the B-Tree index without scanning the full clustered table.
-- ----------------------------------------------------------------------------
EXPLAIN ANALYZE
SELECT
    t.type,
    t.failure_reason,
    COUNT(*) AS failure_count,
    SUM(t.amount) AS rejected_volume
FROM transactions t
WHERE t.type = 'TRANSFER_OUT'
  AND t.outcome = 'REJECTED'
  AND t.created_at >= NOW() - INTERVAL 30 DAY
GROUP BY t.type, t.failure_reason;


-- ----------------------------------------------------------------------------
-- EXPLAIN ANALYZE #3: End-to-End Distributed Request Correlation Trace
-- Index Leveraged : idx_audit_logs_correlation_id (correlation_id)
-- Optimization    : Direct non-unique B-Tree lookup resolves all audit entries
--                   for an X-Correlation-ID in O(log N) instead of a full scan.
-- ----------------------------------------------------------------------------
EXPLAIN ANALYZE
SELECT
    al.id,
    al.action,
    al.actor,
    al.target_account,
    al.details,
    al.created_at
FROM audit_logs al
WHERE al.correlation_id = 'CORR-2026-SAMPLE-001'
ORDER BY al.created_at ASC;