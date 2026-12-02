-- ============================================================================
-- Required Analytical SQL Reports & Query Optimization Plans (Slide 11 / Sec 7)
-- Schema: customer, account, transactions, transaction_audit, failed_transaction
-- ============================================================================

USE banking_db;

-- ----------------------------------------------------------------------------
-- REPORT 1: Top 10 Accounts by Transaction Volume
-- Aggregates both outgoing (source) and incoming (destination) activity per
-- account and ranks the top 10 by total transaction count & monetary volume.
-- ----------------------------------------------------------------------------
SELECT
    a.account_id,
    c.full_name                                              AS customer_name,
    a.account_type,
    a.status                                                 AS account_status,
    COUNT(t.id)                                              AS total_transactions,
    SUM(CASE WHEN t.status = 'SUCCESS' THEN 1 ELSE 0 END)    AS successful_tx_count,
    COALESCE(SUM(CASE WHEN t.status = 'SUCCESS' THEN t.amount ELSE 0 END), 0.0000) AS total_settled_volume,
    a.balance                                                AS current_balance
FROM account a
JOIN customer c
    ON c.customer_id = a.customer_id
LEFT JOIN transactions t
    ON t.source_account_id = a.account_id
    OR t.destination_account_id = a.account_id
GROUP BY a.account_id, c.full_name, a.account_type, a.status, a.balance
ORDER BY total_transactions DESC, total_settled_volume DESC
LIMIT 10;


-- ----------------------------------------------------------------------------
-- REPORT 2: Failed Transactions Grouped by Reason
-- Summarizes all non-settled attempts (FAILED / REJECTED) by error category
-- and exact failure reason for operational root-cause investigation.
-- ----------------------------------------------------------------------------
SELECT
    ft.error_category,
    ft.failure_reason,
    t.status                                                 AS transaction_status,
    COUNT(*)                                                 AS failure_count,
    COALESCE(SUM(ft.amount), 0.0000)                         AS total_attempted_amount,
    MIN(ft.failed_at)                                        AS first_seen_at,
    MAX(ft.failed_at)                                        AS last_seen_at
FROM failed_transaction ft
JOIN transactions t
    ON t.transaction_id = ft.transaction_id
GROUP BY ft.error_category, ft.failure_reason, t.status
ORDER BY failure_count DESC, total_attempted_amount DESC;


-- ----------------------------------------------------------------------------
-- REPORT 3: Daily Transaction Amount by Transaction Type
-- Breaks down daily settled transaction count and monetary throughput across
-- DEPOSIT, WITHDRAWAL, and TRANSFER channels.
-- ----------------------------------------------------------------------------
SELECT
    DATE(t.created_at)                                       AS business_date,
    t.type                                                   AS transaction_type,
    COUNT(*)                                                 AS settled_count,
    SUM(t.amount)                                            AS total_amount,
    ROUND(AVG(t.amount), 2)                                  AS avg_amount,
    MAX(t.amount)                                            AS max_single_amount
FROM transactions t
WHERE t.status = 'SUCCESS'
GROUP BY DATE(t.created_at), t.type
ORDER BY business_date DESC, total_amount DESC;


-- ----------------------------------------------------------------------------
-- REPORT 4: Accounts with More Than N Transactions (Parameterized N = 5)
-- Identifies high-velocity accounts exceeding threshold N using HAVING.
-- Replace 5 with any target threshold N during review/demo.
-- ----------------------------------------------------------------------------
SELECT
    a.account_id,
    c.full_name                                              AS customer_name,
    a.status                                                 AS account_status,
    COUNT(t.id)                                              AS transaction_count,
    COALESCE(SUM(t.amount), 0.0000)                          AS gross_monetary_flow,
    a.balance                                                AS current_balance
FROM account a
JOIN customer c
    ON c.customer_id = a.customer_id
JOIN transactions t
    ON t.source_account_id = a.account_id
    OR t.destination_account_id = a.account_id
GROUP BY a.account_id, c.full_name, a.status, a.balance
HAVING COUNT(t.id) > 5
ORDER BY transaction_count DESC;


-- ----------------------------------------------------------------------------
-- REPORT 5: Complete Transaction History for a Customer
-- Joins customer -> account -> transactions -> transaction_audit -> failed_transaction
-- to produce a full end-to-end audit statement for a specific customer.
-- ----------------------------------------------------------------------------
SELECT
    c.customer_id,
    c.full_name                                              AS customer_name,
    a.account_id,
    t.transaction_id,
    t.type                                                   AS transaction_type,
    t.channel,
    t.source_account_id,
    t.destination_account_id,
    t.amount,
    t.status,
    ta.before_balance,
    ta.after_balance,
    ta.duration_ms,
    ta.thread_name,
    ft.error_category,
    ft.failure_reason,
    t.created_at
FROM customer c
JOIN account a
    ON a.customer_id = c.customer_id
JOIN transactions t
    ON t.source_account_id = a.account_id
    OR t.destination_account_id = a.account_id
LEFT JOIN transaction_audit ta
    ON ta.transaction_id = t.transaction_id
LEFT JOIN failed_transaction ft
    ON ft.transaction_id = t.transaction_id
WHERE c.customer_id = 'CUST001'
ORDER BY t.created_at DESC;


-- ============================================================================
-- QUERY PLAN ANALYSIS (3 EXPLAIN / EXPLAIN ANALYZE QUERIES)
-- ============================================================================

-- ----------------------------------------------------------------------------
-- EXPLAIN ANALYZE #1: Source Account Chronological Statement Lookup
-- Index Used  : idx_transactions_src_created (source_account_id, created_at DESC)
-- Observation : Uses an index range scan on (source_account_id, created_at)
--               avoiding a full table scan and external filesort on 50,000+ rows.
-- ----------------------------------------------------------------------------
EXPLAIN ANALYZE
SELECT
    transaction_id,
    type,
    destination_account_id,
    amount,
    status,
    created_at
FROM transactions
WHERE source_account_id = 'ACC1001'
ORDER BY created_at DESC
LIMIT 25;


-- ----------------------------------------------------------------------------
-- EXPLAIN ANALYZE #2: Daily Settled Volume Aggregation by Transaction Type
-- Index Used  : idx_transactions_status_type_created (status, type, created_at)
-- Observation : Composite index prefix filters status = 'SUCCESS' directly in
--               the B-Tree, skipping FAILED/REJECTED rows before grouping.
-- ----------------------------------------------------------------------------
EXPLAIN ANALYZE
SELECT
    DATE(created_at) AS tx_date,
    type,
    COUNT(*) AS tx_count,
    SUM(amount) AS total_amount
FROM transactions
WHERE status = 'SUCCESS'
  AND created_at >= NOW() - INTERVAL 30 DAY
GROUP BY DATE(created_at), type;


-- ----------------------------------------------------------------------------
-- EXPLAIN ANALYZE #3: Failure Root-Cause Grouping
-- Index Used  : idx_failed_tx_category (error_category)
-- Observation : Index group scan aggregates failure categories without scanning
--               the main transactions table when only category counts are needed.
-- ----------------------------------------------------------------------------
EXPLAIN ANALYZE
SELECT
    error_category,
    COUNT(*) AS total_failures,
    SUM(amount) AS total_failed_amount
FROM failed_transaction
GROUP BY error_category;
