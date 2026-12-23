# E-Commerce & Inventory Management System — Checkout & Order Management

**Technology Stack:** Java 17, Java Swing, MySQL 8.0+, JDBC, Maven, JUnit 5  
**Git Branch:** `feature/checkout-order-management`  
**Commit Message:** `Implement checkout and order management functionality.`  

## Implemented Features
1. **Checkout Form** (`CheckoutPanel.java`)
2. **Transactional Order Placement** (`OrderService.java`, `OrderDAO.java`, `PaymentDAO.java`, `JdbcCartReadDAO.java`)
3. **Order History Screen** (`OrderHistoryPanel.java`)
4. **Order Details Screen** (`OrderDetailsPanel.java`)

---

## Prerequisites
- **Java JDK 17** (`C:\Program Files\Java\jdk-17` or equivalent)
- **Apache Maven 3.8+**
- **MySQL Server 8.0+** (required for live runtime; unit and UI verification tests run without MySQL)

---

## 1. Database Setup (MySQL)

1. Execute the base schema:
   ```sql
   SOURCE database/schema.sql;
   ```
   Or via CLI:
   ```powershell
   mysql -u root -p < database/schema.sql
   ```

2. Execute the additive, idempotent checkout & order management migration (adds `orders.contact_phone` and `orders.idempotency_key UNIQUE`):
   ```powershell
   mysql -u root -p < database/migrations/001_checkout_order_management.sql
   ```

3. Copy `src/main/resources/config.properties.example` to `src/main/resources/config.properties` and set your local MySQL credentials (**never commit `config.properties`** — it is gitignored).

---

## 2. Build, Test, and Run

```powershell
# Compile and run all JUnit 5 tests
mvn test

# Launch the Swing desktop application
mvn exec:java
```

---

## 3. Module Integration Overview

See [CHECKOUT_ORDER_INTEGRATION_GUIDE.md](CHECKOUT_ORDER_INTEGRATION_GUIDE.md) for complete contracts and handoff details covering:
- **Shopping Cart Integration:** `CartReadRepository` / `JdbcCartReadDAO` strictly reads and clears `cart` / `cart_items`.
- **Order Lifecycle & Payment Integration:** `orders.status = 'confirmed'`, initial `payments` row created with `COD` / `pending` / `COD-ORD-<id>` via `PaymentRecordWriter`.
- **Inventory Management Integration:** Atomic conditional deduction on `products.stock_quantity` plus `'sale'` audit entry written to `inventory_transactions`.
- **Invoice Generation Integration:** `Order` / `OrderItem` snapshot fields preserved (`product_name`, `unit_price`, `quantity`, `line_total`, `total_amount`, `payment_method`, `payment_status`, `transaction_reference`, `shipping_address`, `contact_phone`).
