-- ============================================================================
-- Bulk Seed 52,000+ Transactions for Scale & Query-Plan Benchmarking
-- Schema-aligned with sql/schema.sql (MySQL 8.0+ InnoDB)
-- ============================================================================
USE banking_db;

-- Allow recursive CTE to generate 52,000 sequential rows in a single statement
SET SESSION cte_max_recursion_depth = 60000;

INSERT IGNORE INTO transactions (
    transaction_id,
    type,
    amount,
    source_account_id,
    destination_account_id,
    status,
    channel,
    is_test,
    created_at
)
WITH RECURSIVE seq(n) AS (
    SELECT 1
    UNION ALL
    SELECT n + 1 FROM seq WHERE n < 52000
)
SELECT
    CONCAT('TXN-50K-', LPAD(n, 6, '0')) AS transaction_id,
    CASE MOD(n, 3)
        WHEN 0 THEN 'DEPOSIT'
        WHEN 1 THEN 'WITHDRAWAL'
        ELSE 'TRANSFER'
    END AS type,
    ROUND(100 + MOD(n * 17, 4900), 2) AS amount,
    CASE
        WHEN MOD(n, 3) = 0 THEN NULL
        ELSE CASE MOD(n, 4)
            WHEN 0 THEN 'ACC1001'
            WHEN 1 THEN 'ACC1002'
            WHEN 2 THEN 'ACC2004'
            ELSE 'ACC3001'
        END
    END AS source_account_id,
    CASE
        WHEN MOD(n, 3) = 1 THEN NULL
        WHEN MOD(n, 3) = 2 THEN CASE MOD(n + 1, 4)
            WHEN 0 THEN 'ACC1001'
            WHEN 1 THEN 'ACC1002'
            WHEN 2 THEN 'ACC2004'
            ELSE 'ACC3001'
        END
        ELSE CASE MOD(n, 4)
            WHEN 0 THEN 'ACC1001'
            WHEN 1 THEN 'ACC1002'
            WHEN 2 THEN 'ACC2004'
            ELSE 'ACC3001'
        END
    END AS destination_account_id,
    CASE WHEN MOD(n, 25) = 0 THEN 'FAILED' ELSE 'SUCCESS' END AS status,
    CASE MOD(n, 4)
        WHEN 0 THEN 'ATM'
        WHEN 1 THEN 'WEB'
        WHEN 2 THEN 'MOBILE'
        ELSE 'BRANCH'
    END AS channel,
    1 AS is_test,
    TIMESTAMPADD(SECOND, -n, CURRENT_TIMESTAMP) AS created_at
FROM seq;

-- Indexed Volume Aggregation Benchmark Query across 52,000+ rows
SELECT
    COALESCE(source_account_id, destination_account_id) AS account_id,
    COUNT(*) AS total_tx,
    SUM(amount) AS total_volume
FROM transactions
GROUP BY COALESCE(source_account_id, destination_account_id)
ORDER BY total_volume DESC;
