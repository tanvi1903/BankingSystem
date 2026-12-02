-- ============================================================================
-- Multi-Threaded Banking Transaction Processing System
-- Normalized Relational DDL (MySQL 8.0+ / InnoDB) — Matches JPA Entities & PDF 5-Table Model
-- ============================================================================

CREATE DATABASE IF NOT EXISTS banking_db
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE banking_db;

-- 1. CUSTOMER (Customer Master)
CREATE TABLE IF NOT EXISTS customer (
    customer_id     VARCHAR(20)  PRIMARY KEY,
    full_name       VARCHAR(100) NOT NULL,
    email           VARCHAR(120) NOT NULL,
    phone           VARCHAR(20)  NOT NULL,
    password_hash   VARCHAR(255) NOT NULL,
    role            VARCHAR(20)  NOT NULL DEFAULT 'CUSTOMER',
    kyc_status      VARCHAR(20)  NOT NULL DEFAULT 'VERIFIED',
    created_at      DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    CONSTRAINT uq_customer_email UNIQUE (email),
    CONSTRAINT uq_customer_phone UNIQUE (phone),
    CONSTRAINT chk_customer_name CHECK (CHAR_LENGTH(TRIM(full_name)) >= 2),
    CONSTRAINT chk_customer_role CHECK (role IN ('CUSTOMER', 'ADMIN'))
) ENGINE=InnoDB;

-- 2. ACCOUNT (Account Master & Current Balance)
CREATE TABLE IF NOT EXISTS account (
    account_id      VARCHAR(20)    PRIMARY KEY,
    customer_id     VARCHAR(20)    NOT NULL,
    account_type    VARCHAR(20)    NOT NULL DEFAULT 'SAVINGS',
    balance         DECIMAL(19, 4) NOT NULL DEFAULT 0.0000,
    status          VARCHAR(20)    NOT NULL DEFAULT 'ACTIVE',
    version         BIGINT         NOT NULL DEFAULT 0,
    created_at      DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),

    CONSTRAINT fk_account_customer
        FOREIGN KEY (customer_id) REFERENCES customer(customer_id)
        ON DELETE RESTRICT ON UPDATE CASCADE,
    CONSTRAINT chk_account_non_negative_balance CHECK (balance >= 0.0000),
    CONSTRAINT chk_account_type CHECK (account_type IN ('SAVINGS', 'CURRENT')),
    CONSTRAINT chk_account_status CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED'))
) ENGINE=InnoDB;

-- 3. TRANSACTIONS (Immutable Transaction Ledger & Idempotency Key)
CREATE TABLE IF NOT EXISTS transactions (
    id                      BIGINT AUTO_INCREMENT PRIMARY KEY,
    transaction_id          VARCHAR(50)    NOT NULL,
    type                    VARCHAR(20)    NOT NULL,
    amount                  DECIMAL(19, 4) NOT NULL,
    source_account_id       VARCHAR(20)    NULL,
    destination_account_id  VARCHAR(20)    NULL,
    status                  VARCHAR(20)    NOT NULL,
    channel                 VARCHAR(20)    NOT NULL DEFAULT 'WEB',
    created_at              DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    CONSTRAINT uq_transactions_transaction_id UNIQUE (transaction_id),
    CONSTRAINT chk_transactions_positive_amount CHECK (amount > 0.0000),
    CONSTRAINT chk_transactions_type CHECK (type IN ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER')),
    CONSTRAINT chk_transactions_status CHECK (status IN ('SUCCESS', 'FAILED', 'REJECTED'))
) ENGINE=InnoDB;

-- 4. TRANSACTION_AUDIT (Thread, Duration & Balance Snapshot Trail)
CREATE TABLE IF NOT EXISTS transaction_audit (
    audit_id        BIGINT AUTO_INCREMENT PRIMARY KEY,
    transaction_id  VARCHAR(50)    NOT NULL,
    thread_name     VARCHAR(100)   NOT NULL,
    duration_ms     BIGINT         NOT NULL,
    before_balance  DECIMAL(19, 4) NULL,
    after_balance   DECIMAL(19, 4) NULL,
    logged_at       DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    CONSTRAINT fk_audit_transaction
        FOREIGN KEY (transaction_id) REFERENCES transactions(transaction_id)
        ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB;

-- 5. FAILED_TRANSACTION (Categorized Failure & Rejection Details)
CREATE TABLE IF NOT EXISTS failed_transaction (
    failure_id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    transaction_id          VARCHAR(50)    NOT NULL,
    error_category          VARCHAR(50)    NOT NULL,
    failure_reason          VARCHAR(255)   NOT NULL,
    source_account_id       VARCHAR(20)    NULL,
    destination_account_id  VARCHAR(20)    NULL,
    amount                  DECIMAL(19, 4) NULL,
    failed_at               DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    CONSTRAINT uq_failed_transaction_tx_id UNIQUE (transaction_id),
    CONSTRAINT fk_failed_transaction_tx
        FOREIGN KEY (transaction_id) REFERENCES transactions(transaction_id)
        ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB;

-- ============================================================================
-- JUSTIFIED PERFORMANCE INDEXES
-- ============================================================================
CREATE INDEX idx_account_customer_id ON account (customer_id);
CREATE INDEX idx_account_status ON account (status);
CREATE INDEX idx_transactions_src_created ON transactions (source_account_id, created_at DESC);
CREATE INDEX idx_transactions_dest_created ON transactions (destination_account_id, created_at DESC);
CREATE INDEX idx_transactions_status_type_created ON transactions (status, type, created_at);
CREATE INDEX idx_failed_tx_category ON failed_transaction (error_category);
CREATE INDEX idx_audit_tx_id ON transaction_audit (transaction_id);
