-- ============================================================================
-- Multi-Threaded Banking Transaction Processing System
-- Normalized Relational DDL (MySQL 8.0+ / InnoDB)
-- ============================================================================

CREATE DATABASE IF NOT EXISTS banking_db
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE banking_db;

-- 1. CUSTOMER (Customer Master)
CREATE TABLE IF NOT EXISTS customer (
    customer_id      VARCHAR(20)  PRIMARY KEY,
    full_name        VARCHAR(100) NOT NULL,
    email            VARCHAR(120) NOT NULL,
    phone            VARCHAR(20)  NOT NULL,
    password_hash    VARCHAR(255) NOT NULL,
    role             VARCHAR(20)  NOT NULL DEFAULT 'CUSTOMER',
    status           VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    kyc_status       VARCHAR(20)  NOT NULL DEFAULT 'VERIFIED',
    rejection_reason VARCHAR(255) NULL,
    is_test          BIT(1)       NOT NULL DEFAULT 0,
    created_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT uq_customer_email UNIQUE (email),
    CONSTRAINT uq_customer_phone UNIQUE (phone),
    CONSTRAINT chk_customer_role CHECK (role IN ('CUSTOMER', 'ADMIN')),
    CONSTRAINT chk_customer_status CHECK (status IN ('PENDING', 'ACTIVE', 'REJECTED', 'SUSPENDED')),
    CONSTRAINT chk_kyc_status CHECK (kyc_status IN ('PENDING', 'VERIFIED', 'REJECTED')),
    INDEX idx_customer_status (status),
    INDEX idx_customer_role_test (role, is_test)
) ENGINE=InnoDB;

-- 2. ACCOUNT (Account Master & Current Balance)
CREATE TABLE IF NOT EXISTS account (
    account_id      VARCHAR(20)    PRIMARY KEY,
    customer_id     VARCHAR(20)    NOT NULL,
    account_type    VARCHAR(20)    NOT NULL DEFAULT 'SAVINGS',
    balance         DECIMAL(19, 4) NOT NULL DEFAULT 0.0000,
    status          VARCHAR(20)    NOT NULL DEFAULT 'ACTIVE',
    is_test         BIT(1)         NOT NULL DEFAULT 0,
    version         BIGINT         NOT NULL DEFAULT 0,
    created_at      TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT fk_account_customer FOREIGN KEY (customer_id) REFERENCES customer(customer_id) ON DELETE RESTRICT ON UPDATE CASCADE,
    CONSTRAINT chk_account_balance CHECK (balance >= 0.0000),
    CONSTRAINT chk_account_type CHECK (account_type IN ('SAVINGS', 'CURRENT', 'CORPORATE')),
    CONSTRAINT chk_account_status CHECK (status IN ('PENDING', 'ACTIVE', 'INACTIVE', 'FROZEN', 'REJECTED')),
    INDEX idx_account_customer (customer_id),
    INDEX idx_account_status (status),
    INDEX idx_account_test (is_test)
) ENGINE=InnoDB;

-- 3. ACCOUNT_REQUEST (Account Opening Requests & Approval Workflow)
CREATE TABLE IF NOT EXISTS account_request (
    request_id          VARCHAR(30)    PRIMARY KEY,
    customer_id         VARCHAR(20)    NOT NULL,
    account_type        VARCHAR(20)    NOT NULL DEFAULT 'SAVINGS',
    initial_deposit     DECIMAL(19, 4) NOT NULL DEFAULT 0.0000,
    purpose             VARCHAR(255)   NULL,
    status              VARCHAR(20)    NOT NULL DEFAULT 'PENDING',
    assigned_account_id VARCHAR(20)    NULL,
    rejection_reason    VARCHAR(255)   NULL,
    reviewed_by         VARCHAR(20)    NULL,
    requested_at        TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_at         TIMESTAMP      NULL,

    CONSTRAINT fk_accreq_customer FOREIGN KEY (customer_id) REFERENCES customer(customer_id),
    CONSTRAINT fk_accreq_account FOREIGN KEY (assigned_account_id) REFERENCES account(account_id),
    CONSTRAINT chk_accreq_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT chk_accreq_type CHECK (account_type IN ('SAVINGS', 'CURRENT', 'CORPORATE')),
    CONSTRAINT chk_accreq_deposit CHECK (initial_deposit >= 0.0000),
    INDEX idx_accreq_customer (customer_id),
    INDEX idx_accreq_status (status),
    INDEX idx_accreq_requested_at (requested_at)
) ENGINE=InnoDB;

-- 4. TRANSACTIONS (Immutable Transaction Ledger & Idempotency Key)
CREATE TABLE IF NOT EXISTS transactions (
    id                      BIGINT AUTO_INCREMENT PRIMARY KEY,
    transaction_id          VARCHAR(50)    NOT NULL UNIQUE,
    type                    VARCHAR(20)    NOT NULL,
    amount                  DECIMAL(19, 4) NOT NULL,
    source_account_id       VARCHAR(20)    NULL,
    destination_account_id  VARCHAR(20)    NULL,
    status                  VARCHAR(20)    NOT NULL,
    channel                 VARCHAR(20)    NOT NULL DEFAULT 'WEB',
    is_test                 BIT(1)         NOT NULL DEFAULT 0,
    created_at              TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_txn_source_account FOREIGN KEY (source_account_id) REFERENCES account(account_id),
    CONSTRAINT fk_txn_dest_account FOREIGN KEY (destination_account_id) REFERENCES account(account_id),
    CONSTRAINT chk_txn_amount CHECK (amount > 0.0000),
    CONSTRAINT chk_txn_type CHECK (type IN ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER')),
    CONSTRAINT chk_txn_status CHECK (status IN ('SUCCESS', 'FAILED', 'REJECTED')),
    CONSTRAINT chk_txn_channel CHECK (channel IN ('ATM', 'WEB', 'MOBILE', 'BRANCH', 'SIMULATOR')),
    INDEX idx_txn_source_account (source_account_id),
    INDEX idx_txn_dest_account (destination_account_id),
    INDEX idx_txn_created_type (created_at, type),
    INDEX idx_txn_status (status),
    INDEX idx_txn_test_created (is_test, created_at)
) ENGINE=InnoDB;

-- 5. TRANSACTION_AUDIT (Thread, Duration & Balance Snapshot Trail)
CREATE TABLE IF NOT EXISTS transaction_audit (
    audit_id        BIGINT AUTO_INCREMENT PRIMARY KEY,
    transaction_id  VARCHAR(50)    NOT NULL,
    thread_name     VARCHAR(100)   NOT NULL,
    duration_ms     BIGINT         NOT NULL,
    before_balance  DECIMAL(19, 4) NULL,
    after_balance   DECIMAL(19, 4) NULL,
    logged_at       TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_audit_txn FOREIGN KEY (transaction_id) REFERENCES transactions(transaction_id),
    INDEX idx_audit_txn_id (transaction_id)
) ENGINE=InnoDB;

-- 6. FAILED_TRANSACTION (Categorized Failure & Rejection Details)
CREATE TABLE IF NOT EXISTS failed_transaction (
    failure_id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    transaction_id          VARCHAR(50)    NOT NULL UNIQUE,
    error_category          VARCHAR(50)    NOT NULL,
    failure_reason          VARCHAR(255)   NOT NULL,
    source_account_id       VARCHAR(20)    NULL,
    destination_account_id  VARCHAR(20)    NULL,
    amount                  DECIMAL(19, 4) NULL,
    failed_at               TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,

    INDEX idx_failed_reason (error_category, failure_reason)
) ENGINE=InnoDB;

-- 7. ADMIN_AUDIT_LOG (Governance trail for approvals, rejections, status changes & benchmarks)
CREATE TABLE IF NOT EXISTS admin_audit_log (
    log_id       BIGINT AUTO_INCREMENT PRIMARY KEY,
    entity_type  VARCHAR(40)  NOT NULL,
    entity_id    VARCHAR(50)  NOT NULL,
    action       VARCHAR(40)  NOT NULL,
    actor_id     VARCHAR(20)  NOT NULL,
    actor_email  VARCHAR(120) NOT NULL,
    reason       VARCHAR(255) NULL,
    details      VARCHAR(500) NULL,
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,

    INDEX idx_admin_audit_entity (entity_type, entity_id),
    INDEX idx_admin_audit_created (created_at)
) ENGINE=InnoDB;

-- 8. PERFORMANCE_TEST_RUN (50,000-transaction benchmark runs)
CREATE TABLE IF NOT EXISTS performance_test_run (
    run_id                   VARCHAR(36)  PRIMARY KEY,
    triggered_by             VARCHAR(120) NOT NULL,
    thread_count             INT          NOT NULL,
    total_transactions       INT          NOT NULL,
    completed_transactions   INT          NOT NULL,
    successful_transactions  INT          NOT NULL,
    failed_transactions      INT          NOT NULL,
    pending_transactions     INT          NOT NULL,
    processing_time_ms       BIGINT       NOT NULL,
    tps                      DOUBLE       NOT NULL,
    avg_response_time_ms     DOUBLE       NOT NULL,
    min_response_time_ms     DOUBLE       NOT NULL,
    max_response_time_ms     DOUBLE       NOT NULL,
    success_rate             DOUBLE       NOT NULL,
    failure_rate             DOUBLE       NOT NULL,
    status                   VARCHAR(20)  NOT NULL,
    summary                  VARCHAR(500) NULL,
    started_at               TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at             TIMESTAMP    NULL,

    CONSTRAINT chk_perf_status CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED')),
    INDEX idx_perf_started_at (started_at)
) ENGINE=InnoDB;
