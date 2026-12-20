-- =============================================================================
-- Checkout & Order Management Additive Migration (MySQL 8.0+)
-- Project: E-Commerce & Inventory Management System (com.shop)
--
-- Purpose:
--   1. Adds `contact_phone` to `orders` to persist validated delivery phone
--      collected on the Checkout Form.
--   2. Adds `idempotency_key` (UNIQUE, nullable) to `orders` to guarantee
--      database-level duplicate-order prevention on retries/double-clicks.
--
-- Safety:
--   - Preserves all existing tables, columns, rows, ENUMs, and foreign keys.
--   - Run AFTER `database/schema.sql`.
--   - Idempotent: checks INFORMATION_SCHEMA before altering.
-- =============================================================================

USE ecommerce_db;

SET @db_name = DATABASE();

-- Add contact_phone if missing
SET @col_phone_exists = (
    SELECT COUNT(*)
    FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = @db_name
      AND TABLE_NAME = 'orders'
      AND COLUMN_NAME = 'contact_phone'
);
SET @sql_phone = IF(
    @col_phone_exists = 0,
    'ALTER TABLE orders ADD COLUMN contact_phone VARCHAR(30) NULL AFTER shipping_address',
    'SELECT ''orders.contact_phone already exists'' AS status'
);
PREPARE stmt_phone FROM @sql_phone;
EXECUTE stmt_phone;
DEALLOCATE PREPARE stmt_phone;

-- Add idempotency_key if missing
SET @col_idem_exists = (
    SELECT COUNT(*)
    FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = @db_name
      AND TABLE_NAME = 'orders'
      AND COLUMN_NAME = 'idempotency_key'
);
SET @sql_idem = IF(
    @col_idem_exists = 0,
    'ALTER TABLE orders ADD COLUMN idempotency_key VARCHAR(80) NULL UNIQUE AFTER contact_phone',
    'SELECT ''orders.idempotency_key already exists'' AS status'
);
PREPARE stmt_idem FROM @sql_idem;
EXECUTE stmt_idem;
DEALLOCATE PREPARE stmt_idem;
