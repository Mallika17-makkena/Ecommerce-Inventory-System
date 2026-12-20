# Checkout & Order Management Integration Guide

**Package root:** `com.shop`  
**Database:** `ecommerce_db` (MySQL 8.0+, JDBC)  
**Java version:** 17  
**Recommended Git branch:** `feature/checkout-order-management`  

---

## 1. Preserved Existing Project Files
All existing authentication, category management, product management, and product catalogue files were preserved unchanged:
- Unchanged: `Main.java`, `DBConnection.java`, `PasswordUtil.java`, `User.java`, `Product.java`, `Category.java`, `UserDAO.java`, `CategoryDAO.java`, `ProductDAO.java`, `AuthService.java`, `CatalogService.java`, `LoginPanel.java`, `RegisterPanel.java`, `CategoryPanel.java`, `ProductPanel.java`, `CataloguePanel.java`, `database/schema.sql`, `config.properties.example`, `.gitignore`.
- Minimal navigation updates:
  - `DashboardPanel.java` — added `Checkout` and `My Order History` buttons (customer role only).
  - `MainFrame.java` — registered `checkout`, `orderHistory`, `orderDetails` cards and `showCheckout(User)`, `showOrderHistory(User)`, `showOrderDetails(User, int)`. Window size increased from `900x550` to `1040x680` (minimum `900x580`).
  - `pom.xml` — declared `maven-surefire-plugin:3.2.5` for deterministic JUnit 5 test execution (Java version and dependencies unchanged).

---

## 2. Database Changes (`database/migrations/001_checkout_order_management.sql`)
`database/schema.sql` is preserved verbatim. One additive, idempotent migration adds:

| Table | Column | Type | Purpose |
|---|---|---|---|
| `orders` | `contact_phone` | `VARCHAR(30) NULL` | Persists validated delivery contact phone collected at checkout |
| `orders` | `idempotency_key` | `VARCHAR(80) NULL UNIQUE` | Prevents duplicate orders from repeated clicks or retries at the DB layer |

No existing columns, ENUMs, foreign keys, or rows are modified or removed.

---

## 3. Transaction Flow (`OrderService.placeOrder`)
Executed inside a single JDBC transaction (`TRANSACTION_READ_COMMITTED`, `autoCommit = false`):
1. Validates logged-in `User`, matching `request.userId`, shipping address (10–500 chars), phone (7–15 digits), payment method (`COD` only), and optional `idempotency_key` (`<= 80` chars).
2. Checks `orders.idempotency_key`: if already present for the same user, returns existing order (`duplicate = true`) without side effects; if owned by a different user, throws `FORBIDDEN`.
3. Reads customer's `cart_items` via `CartReadRepository.findCartItemsByUserId(conn, userId)`, sorted ascending by `product_id` to prevent deadlocks.
4. Locks each product row with `SELECT ... FROM products WHERE id = ? FOR UPDATE`, verifies `is_active = TRUE`, valid non-negative `price`, and `stock_quantity >= quantity`.
5. Computes every `line_total` and `total_amount` strictly with `BigDecimal` (`HALF_UP`, scale 2) from locked DB prices.
6. Inserts `orders` row with `status = 'confirmed'`, `total_amount`, `shipping_address`, `contact_phone`, `idempotency_key`.
7. For each item:
   - Executes conditional `UPDATE products SET stock_quantity = stock_quantity - ? WHERE id = ? AND is_active = TRUE AND stock_quantity >= ?` and verifies `rowCount == 1`.
   - Inserts `order_items` row with authoritative `product_name`, `unit_price`, `quantity`, `line_total`.
   - Inserts `inventory_transactions` row (`transaction_type = 'sale'`, negative `quantity_change`, `note = 'Order #' + orderId`).
8. Inserts `payments` row via `PaymentRecordWriter` (`payment_method = 'COD'`, `payment_status = 'pending'`, `amount = total_amount`, `transaction_reference = 'COD-ORD-' + orderId`).
9. Clears `cart_items` via `CartReadRepository.clearCartByUserId(conn, userId)` **only after** all preceding steps succeed (keeps parent `cart` row intact).
10. Reloads the full `Order` snapshot and calls `conn.commit()`.
11. Rolls back completely on any `OrderException`, `SQLException`, or `RuntimeException`, then restores original `autoCommit` and `transactionIsolation` and closes `conn` in `finally`.

---

## 4. Integration Contracts for Other Modules

### Shopping Cart Module
- **Interface:** `com.shop.dao.CartReadRepository`
- **Default implementation:** `com.shop.dao.JdbcCartReadDAO`
- **Contract:**
  - `findCartItemsByUserId(int userId)` — reads `cart` joined with `cart_items` and `LEFT JOIN products` (missing/deleted products are explicitly flagged as unavailable).
  - `findCartItemsByUserId(Connection conn, int userId)` — same read inside the open checkout transaction.
  - `clearCartByUserId(Connection conn, int userId)` — deletes only `cart_items` rows for `userId` inside the transaction.
- **Schema note:** Cart integration expects `ecommerce_db`'s `INT` foreign keys (`users.id`, `products.id`). If adapting an external cart module that uses string/UUID identifiers, provide an adapter implementing `CartReadRepository`.

### Order Lifecycle, Cancellation & Payment Module
- **Orders written by Checkout:** `status = 'confirmed'` (compatible with `ENUM('pending','confirmed','shipped','delivered','cancelled')`).
- **Payment hook:** `com.shop.dao.PaymentRecordWriter` (default `com.shop.dao.PaymentDAO`). Initial COD payment row saved with `payment_status = 'pending'` and `transaction_reference = 'COD-ORD-<id>'`.
- **Latest status visibility:** `OrderHistoryPanel` and `OrderDetailsPanel` always read fresh status and latest payment row (`MAX(payments.id)`) directly from MySQL.

### Inventory Management Module
- Stock is decremented atomically via `stock_quantity = stock_quantity - ?` guarded by `stock_quantity >= ?` and `CHECK (stock_quantity >= 0)`.
- Every sale inserts an audit entry in `inventory_transactions` with `transaction_type = 'sale'` and negative `quantity_change` (`note = 'Order #<id>'`).

### Invoice PDF Generation Module
- Read complete, ownership-checked order data via:
  ```java
  Order order = orderService.getOrderDetails(loggedInUser, orderId);
  ```
- Available snapshot fields: `id`, `createdAt`, `customerName`, `customerEmail`, `contactPhone`, `shippingAddress`, `status`, `paymentMethod`, `paymentStatus`, `transactionReference`, `totalAmount`, `getItemsSubtotal()`, and immutable `items` (`productId`, `productName`, `unitPrice`, `quantity`, `lineTotal`).
- **Tax note:** Tax currently defaults to `₹0.00` because `schema.sql` has no tax column. Update `OrderService` once a tax policy is finalized.
