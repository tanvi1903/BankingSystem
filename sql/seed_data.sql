-- ============================================================================
-- Seed Data for Reproducible Setup & Demo Execution (sql/seed_data.sql)
-- Readable Passwords (DataInitializer/AuthController upgrade to BCrypt at runtime):
--   ADMIN    : admin@newgenbank.in        / Admin@123
--   CUSTOMER : aarav.sharma@newgenbank.in / Pass@123
--   CUSTOMER : priya.verma@newgenbank.in  / Pass@123
--   CUSTOMER : rohan.mehta@newgenbank.in  / Pass@123
-- ============================================================================
USE banking_db;

INSERT IGNORE INTO customer (customer_id, full_name, email, phone, password_hash, role, status, kyc_status) VALUES
('CUST001', 'Aarav Sharma',  'aarav.sharma@newgenbank.in',  '9810010001', 'Pass@123',  'CUSTOMER', 'ACTIVE', 'VERIFIED'),
('CUST002', 'Priya Verma',   'priya.verma@newgenbank.in',   '9810010002', 'Pass@123',  'CUSTOMER', 'ACTIVE', 'VERIFIED'),
('CUST003', 'Rohan Mehta',   'rohan.mehta@newgenbank.in',   '9810010003', 'Pass@123',  'CUSTOMER', 'ACTIVE', 'VERIFIED'),
('ADMIN01', 'Bank Ops Admin','admin@newgenbank.in',         '9810019999', 'Admin@123', 'ADMIN',    'ACTIVE', 'VERIFIED');

INSERT IGNORE INTO account (account_id, customer_id, account_type, balance, status, version) VALUES
('ACC1001', 'CUST001', 'SAVINGS', 10000.0000, 'ACTIVE', 0),
('ACC1002', 'CUST001', 'CURRENT', 25000.0000, 'ACTIVE', 0),
('ACC2004', 'CUST002', 'SAVINGS', 15000.0000, 'ACTIVE', 0),
('ACC3001', 'CUST003', 'SAVINGS', 50000.0000, 'ACTIVE', 0),
('ACC4001', 'CUST003', 'CURRENT',  5000.0000, 'FROZEN', 0);

INSERT IGNORE INTO transactions (transaction_id, type, amount, source_account_id, destination_account_id, status, channel) VALUES
('TXN-SEED-001', 'DEPOSIT',    5000.0000, NULL,      'ACC1001', 'SUCCESS',  'BRANCH'),
('TXN-SEED-002', 'TRANSFER',   2500.0000, 'ACC1002', 'ACC2004', 'SUCCESS',  'MOBILE'),
('TXN-SEED-003', 'WITHDRAWAL', 1500.0000, 'ACC3001', NULL,      'SUCCESS',  'ATM'),
('TXN-SEED-004', 'WITHDRAWAL', 99000.0000,'ACC1001', NULL,      'FAILED',   'WEB'),
('TXN-SEED-005', 'DEPOSIT',    1000.0000, NULL,      'ACC4001', 'REJECTED', 'WEB');

INSERT IGNORE INTO transaction_audit (transaction_id, thread_name, duration_ms, before_balance, after_balance) VALUES
('TXN-SEED-001', 'http-nio-8080-exec-1', 12,  5000.0000, 10000.0000),
('TXN-SEED-002', 'http-nio-8080-exec-2', 18, 27500.0000, 25000.0000),
('TXN-SEED-003', 'http-nio-8080-exec-3', 11, 51500.0000, 50000.0000);

INSERT IGNORE INTO failed_transaction (transaction_id, error_category, failure_reason, source_account_id, destination_account_id, amount) VALUES
('TXN-SEED-004', 'INSUFFICIENT_BALANCE', 'Insufficient funds in account ACC1001 for withdrawal of 99000.0000', 'ACC1001', NULL, 99000.0000),
('TXN-SEED-005', 'VALIDATION_ERROR',     'Destination account ACC4001 is FROZEN and cannot accept deposits',   NULL, 'ACC4001', 1000.0000);
