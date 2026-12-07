-- ============================================================================
-- INITIAL SEED DATA (ADMIN + CUSTOMERS + ACCOUNTS + INITIAL ACCOUNT REQUESTS)
-- Plaintext Seed Credentials (encoded to BCrypt automatically on app startup):
--   ADMIN    : admin@bankingsystem.com / Admin@123  (also admin@banking.com / admin@123)
--   CUSTOMER : tanvi@bankingsystem.com / Pass@123
--   CUSTOMER : aarav@bankingsystem.com / Pass@123
--   CUSTOMER : priya@bankingsystem.com / Pass@123
--   CUSTOMER : rohan@bankingsystem.com / Pass@123  (status: PENDING)
-- Note: DataInitializer provisions isolated benchmark accounts separately.
-- ============================================================================

INSERT IGNORE INTO customer (customer_id, full_name, email, phone, password_hash, role, status, kyc_status, is_test) VALUES
('CUST000', 'System Admin', 'admin@bankingsystem.com', '9000000000', 'Admin@123', 'ADMIN', 'ACTIVE', 'VERIFIED', 0),
('CUST001', 'Tanvi Juneja', 'tanvi@bankingsystem.com', '9876543210', 'Pass@123', 'CUSTOMER', 'ACTIVE', 'VERIFIED', 0),
('CUST002', 'Aarav Sharma', 'aarav@bankingsystem.com', '9876543211', 'Pass@123', 'CUSTOMER', 'ACTIVE', 'VERIFIED', 0),
('CUST003', 'Priya Verma', 'priya@bankingsystem.com', '9876543212', 'Pass@123', 'CUSTOMER', 'ACTIVE', 'VERIFIED', 0),
('CUST004', 'Rohan Mehta', 'rohan@bankingsystem.com', '9876543213', 'Pass@123', 'CUSTOMER', 'PENDING', 'PENDING', 0);

INSERT IGNORE INTO account (account_id, customer_id, account_type, balance, status, is_test, version) VALUES
('ACC1001', 'CUST001', 'SAVINGS', 10000.0000, 'ACTIVE', 0, 0),
('ACC1002', 'CUST001', 'CURRENT', 50000.0000, 'ACTIVE', 0, 0),
('ACC2004', 'CUST002', 'SAVINGS', 25000.0000, 'ACTIVE', 0, 0),
('ACC3001', 'CUST003', 'SAVINGS', 15000.0000, 'ACTIVE', 0, 0),
('ACC4001', 'CUST004', 'SAVINGS', 5000.0000, 'FROZEN', 0, 0);

INSERT IGNORE INTO account_request (request_id, customer_id, account_type, initial_deposit, purpose, status) VALUES
('REQ-SEED-001', 'CUST002', 'CURRENT', 15000.0000, 'Business operating expenses', 'PENDING'),
('REQ-SEED-002', 'CUST003', 'CORPORATE', 50000.0000, 'Vendor settlement & payroll', 'PENDING');
