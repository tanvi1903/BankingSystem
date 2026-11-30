-- ============================================================================
-- Core Banking & Transaction Engine - Normalized Relational Schema (MySQL 8.0+)
-- ============================================================================
-- Normalization Level: Third Normal Form (3NF)
-- Engine: InnoDB (ACID-compliant, row-level locking for PESSIMISTIC_WRITE)
-- ============================================================================

CREATE DATABASE IF NOT EXISTS banking_db
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE banking_db;

-- ----------------------------------------------------------------------------
-- 1. CUSTOMERS TABLE
-- Stores core customer profile attributes without transitive dependencies.
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS customers (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    full_name       VARCHAR(120) NOT NULL,
    email           VARCHAR(150) NOT NULL,
    phone           VARCHAR(20)  NOT NULL,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT uq_customers_email UNIQUE (email),
    CONSTRAINT uq_customers_phone UNIQUE (phone),
    CONSTRAINT chk_customers_name_nonempty CHECK (CHAR_LENGTH(TRIM(full_name)) >= 2)
) ENGINE=InnoDB;

-- ----------------------------------------------------------------------------
-- 2. ACCOUNTS TABLE
-- Links each bank account to an owning customer. Enforces non-negative balance
-- and strict lifecycle states (ACTIVE, FROZEN, CLOSED) at the database layer.
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS accounts (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    account_number  VARCHAR(32)    NOT NULL,
    customer_id     BIGINT         NOT NULL,
    account_type    VARCHAR(20)    NOT NULL DEFAULT 'SAVINGS',
    balance         DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    status          VARCHAR(20)    NOT NULL DEFAULT 'ACTIVE',
    created_at      TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT uq_accounts_account_number UNIQUE (account_number),
    CONSTRAINT fk_accounts_customer
        FOREIGN KEY (customer_id) REFERENCES customers(id)
        ON DELETE RESTRICT
        ON UPDATE CASCADE,

    CONSTRAINT chk_accounts_non_negative_balance CHECK (balance >= 0.00),
    CONSTRAINT chk_accounts_valid_type CHECK (account_type IN ('SAVINGS', 'CURRENT')),
    CONSTRAINT chk_accounts_valid_status CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED'))
) ENGINE=InnoDB;

-- ----------------------------------------------------------------------------
-- 3. TRANSACTIONS TABLE
-- Immutable financial ledger capturing every deposit, withdrawal, and transfer
-- leg, including rejected attempts for auditability and failure analysis.
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS transactions (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    reference_id    VARCHAR(64)    NOT NULL,
    account_id      BIGINT         NOT NULL,
    counterparty_account VARCHAR(32) NULL,
    type            VARCHAR(20)    NOT NULL,
    amount          DECIMAL(19, 2) NOT NULL,
    balance_after   DECIMAL(19, 2) NOT NULL,
    outcome         VARCHAR(20)    NOT NULL DEFAULT 'SUCCESS',
    failure_reason  VARCHAR(255)   NULL,
    description     VARCHAR(255)   NULL,
    correlation_id  VARCHAR(64)    NULL,
    created_at      TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_transactions_reference_id UNIQUE (reference_id),
    CONSTRAINT fk_transactions_account
        FOREIGN KEY (account_id) REFERENCES accounts(id)
        ON DELETE RESTRICT
        ON UPDATE CASCADE,

    CONSTRAINT chk_transactions_positive_amount CHECK (amount > 0.00),
    CONSTRAINT chk_transactions_non_negative_balance_after CHECK (balance_after >= 0.00),
    CONSTRAINT chk_transactions_valid_type CHECK (
        type IN ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER_IN', 'TRANSFER_OUT')
    ),
    CONSTRAINT chk_transactions_valid_outcome CHECK (
        outcome IN ('SUCCESS', 'FAILED', 'REJECTED')
    )
) ENGINE=InnoDB;

-- ----------------------------------------------------------------------------
-- 4. AUDIT_LOGS TABLE
-- Append-only governance trail for administrative actions, account status
-- transitions, concurrency simulations, and request correlation tracing.
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS audit_logs (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    action          VARCHAR(60)  NOT NULL,
    actor           VARCHAR(100) NOT NULL,
    target_account  VARCHAR(32)  NULL,
    details         TEXT         NULL,
    correlation_id  VARCHAR(64)  NULL,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

-- ============================================================================
-- JUSTIFIED PERFORMANCE INDEXES
-- ============================================================================

-- 1. Speeds up customer portfolio queries (fetching all accounts for a customer)
CREATE INDEX idx_accounts_customer_id
    ON accounts (customer_id);

-- 2. Optimizes admin status-filtering queries (e.g., listing all FROZEN accounts)
CREATE INDEX idx_accounts_status
    ON accounts (status);

-- 3. Composite index for paginated/chronological account statement & history lookups
--    (eliminates filesort on high-volume 50,000+ transaction ledger queries)
CREATE INDEX idx_transactions_account_created
    ON transactions (account_id, created_at DESC);

-- 4. Accelerates daily aggregation & failure-reason analytical reports
CREATE INDEX idx_transactions_type_outcome_created
    ON transactions (type, outcome, created_at);

-- 5. Enables fast end-to-end distributed/request tracing via X-Correlation-ID
CREATE INDEX idx_audit_logs_correlation_id
    ON audit_logs (correlation_id);

-- 6. Supports chronological admin audit log filtering by target account
CREATE INDEX idx_audit_logs_target_created
    ON audit_logs (target_account, created_at DESC);