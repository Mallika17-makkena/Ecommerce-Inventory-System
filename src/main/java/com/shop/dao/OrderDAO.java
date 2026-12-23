package com.shop.dao;

import com.shop.model.Order;
import com.shop.model.OrderItem;
import com.shop.util.DBConnection;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * JDBC implementation of OrderRepository targeting `ecommerce_db` (MySQL 8.0+).
 * Supports Member 1 checkout/history and Member 2 cancellation, stock restoration,
 * and admin order workflow.
 */
public class OrderDAO implements OrderRepository {

    private static final String SELECT_BY_IDEMPOTENCY_SQL =
            "SELECT id, user_id FROM orders WHERE idempotency_key = ?";

    private static final String LOCK_PRODUCT_SQL = """
            SELECT id, name, price, stock_quantity, is_active
            FROM products
            WHERE id = ?
            FOR UPDATE
            """;

    private static final String DEDUCT_STOCK_SQL = """
            UPDATE products
            SET stock_quantity = stock_quantity - ?
            WHERE id = ? AND is_active = TRUE AND stock_quantity >= ?
            """;

    private static final String RESTORE_STOCK_SQL = """
            UPDATE products
            SET stock_quantity = stock_quantity + ?
            WHERE id = ?
            """;

    private static final String INSERT_INVENTORY_SALE_TX_SQL = """
            INSERT INTO inventory_transactions (product_id, quantity_change, transaction_type, note)
            VALUES (?, ?, 'sale', ?)
            """;

    private static final String INSERT_INVENTORY_RETURN_TX_SQL = """
            INSERT INTO inventory_transactions (product_id, quantity_change, transaction_type, note)
            VALUES (?, ?, 'return', ?)
            """;

    private static final String INSERT_ORDER_SQL = """
            INSERT INTO orders (user_id, total_amount, status, shipping_address, contact_phone, idempotency_key)
            VALUES (?, ?, ?, ?, ?, ?)
            """;

    private static final String INSERT_ORDER_ITEM_SQL = """
            INSERT INTO order_items (order_id, product_id, product_name, unit_price, quantity, line_total)
            VALUES (?, ?, ?, ?, ?, ?)
            """;

    private static final String BASE_ORDER_SELECT = """
            SELECT o.id, o.user_id, u.full_name AS customer_name, u.email AS customer_email,
                   o.total_amount, o.status, o.shipping_address, o.contact_phone,
                   o.idempotency_key, o.created_at,
                   p.payment_method, p.payment_status, p.transaction_reference
            FROM orders o
            INNER JOIN users u ON u.id = o.user_id
            LEFT JOIN payments p ON p.id = (
                SELECT MAX(p2.id) FROM payments p2 WHERE p2.order_id = o.id
            )
            """;

    private static final String SELECT_ORDERS_BY_USER_SQL =
            BASE_ORDER_SELECT + " WHERE o.user_id = ? ORDER BY o.created_at DESC, o.id DESC";

    private static final String SELECT_ALL_ORDERS_SQL =
            BASE_ORDER_SELECT + " ORDER BY o.created_at DESC, o.id DESC";

    private static final String SELECT_ALL_ORDERS_BY_STATUS_SQL =
            BASE_ORDER_SELECT + " WHERE o.status = ? ORDER BY o.created_at DESC, o.id DESC";

    private static final String SELECT_ORDER_BY_ID_AND_USER_SQL =
            BASE_ORDER_SELECT + " WHERE o.id = ? AND o.user_id = ?";

    private static final String SELECT_ORDER_BY_ID_SQL =
            BASE_ORDER_SELECT + " WHERE o.id = ?";

    private static final String LOCK_ORDER_FOR_UPDATE_SQL = """
            SELECT id
            FROM orders
            WHERE id = ?
            FOR UPDATE
            """;

    private static final String UPDATE_ORDER_STATUS_SQL = """
            UPDATE orders
            SET status = ?
            WHERE id = ?
            """;

    private static final String SELECT_ORDER_ITEMS_SQL = """
            SELECT id, order_id, product_id, product_name, unit_price, quantity, line_total
            FROM order_items
            WHERE order_id = ?
            ORDER BY id ASC
            """;

    private final ConnectionProvider connectionProvider;

    public OrderDAO() {
        this(DBConnection::getConnection);
    }

    public OrderDAO(ConnectionProvider connectionProvider) {
        this.connectionProvider = connectionProvider;
    }

    @Override
    public Optional<IdempotencyMatch> findByIdempotencyKey(Connection conn, String idempotencyKey) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SELECT_BY_IDEMPOTENCY_SQL)) {
            ps.setString(1, idempotencyKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(new IdempotencyMatch(rs.getInt("id"), rs.getInt("user_id")));
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<LockedProduct> lockProductForOrder(Connection conn, int productId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(LOCK_PRODUCT_SQL)) {
            ps.setInt(1, productId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(new LockedProduct(
                            rs.getInt("id"),
                            rs.getString("name"),
                            rs.getBigDecimal("price"),
                            rs.getInt("stock_quantity"),
                            rs.getBoolean("is_active")
                    ));
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public boolean deductProductStock(Connection conn, int productId, int quantity) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(DEDUCT_STOCK_SQL)) {
            ps.setInt(1, quantity);
            ps.setInt(2, productId);
            ps.setInt(3, quantity);
            return ps.executeUpdate() == 1;
        }
    }

    @Override
    public boolean restoreProductStock(Connection conn, int productId, int quantity) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(RESTORE_STOCK_SQL)) {
            ps.setInt(1, quantity);
            ps.setInt(2, productId);
            return ps.executeUpdate() == 1;
        }
    }

    @Override
    public void insertInventorySaleTransaction(Connection conn, int productId, int quantity, int orderId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(INSERT_INVENTORY_SALE_TX_SQL)) {
            ps.setInt(1, productId);
            ps.setInt(2, -quantity);
            ps.setString(3, "Order #" + orderId);
            ps.executeUpdate();
        }
    }

    @Override
    public void insertInventoryReturnTransaction(Connection conn, int productId, int quantity, int orderId, String reason) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(INSERT_INVENTORY_RETURN_TX_SQL)) {
            ps.setInt(1, productId);
            ps.setInt(2, quantity);
            String note = (reason == null || reason.isBlank())
                    ? "Cancelled Order #" + orderId
                    : "Cancelled Order #" + orderId + " (" + reason.trim() + ")";
            ps.setString(3, note.length() > 255 ? note.substring(0, 255) : note);
            ps.executeUpdate();
        }
    }

    @Override
    public int insertOrder(Connection conn,
                           int userId,
                           BigDecimal totalAmount,
                           String status,
                           String shippingAddress,
                           String contactPhone,
                           String idempotencyKey) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(INSERT_ORDER_SQL, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, userId);
            ps.setBigDecimal(2, totalAmount);
            ps.setString(3, status);
            ps.setString(4, shippingAddress);
            if (contactPhone == null || contactPhone.isBlank()) {
                ps.setNull(5, Types.VARCHAR);
            } else {
                ps.setString(5, contactPhone);
            }
            if (idempotencyKey == null || idempotencyKey.isBlank()) {
                ps.setNull(6, Types.VARCHAR);
            } else {
                ps.setString(6, idempotencyKey);
            }
            int affected = ps.executeUpdate();
            if (affected != 1) {
                throw new SQLException("Failed to insert order record.");
            }
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getInt(1);
                }
            }
            throw new SQLException("Order inserted but no generated ID was returned.");
        }
    }

    @Override
    public void insertOrderItem(Connection conn,
                                int orderId,
                                int productId,
                                String productName,
                                BigDecimal unitPrice,
                                int quantity,
                                BigDecimal lineTotal) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(INSERT_ORDER_ITEM_SQL)) {
            ps.setInt(1, orderId);
            ps.setInt(2, productId);
            ps.setString(3, productName);
            ps.setBigDecimal(4, unitPrice);
            ps.setInt(5, quantity);
            ps.setBigDecimal(6, lineTotal);
            int affected = ps.executeUpdate();
            if (affected != 1) {
                throw new SQLException("Failed to insert order item for product ID " + productId);
            }
        }
    }

    @Override
    public List<Order> findOrdersByUserId(int userId) throws SQLException {
        List<Order> orders = new ArrayList<>();
        try (Connection conn = connectionProvider.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_ORDERS_BY_USER_SQL)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    orders.add(mapOrder(rs, List.of()));
                }
            }
        }
        return orders;
    }

    @Override
    public List<Order> findAllOrders(String statusFilter) throws SQLException {
        List<Order> orders = new ArrayList<>();
        boolean filterApplied = statusFilter != null && !statusFilter.isBlank()
                && !"ALL".equalsIgnoreCase(statusFilter.trim());
        String sql = filterApplied ? SELECT_ALL_ORDERS_BY_STATUS_SQL : SELECT_ALL_ORDERS_SQL;

        try (Connection conn = connectionProvider.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (filterApplied) {
                ps.setString(1, statusFilter.trim().toLowerCase());
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    orders.add(mapOrder(rs, List.of()));
                }
            }
        }
        return orders;
    }

    @Override
    public Optional<Order> findOrderDetailsByIdAndUser(int orderId, int userId) throws SQLException {
        try (Connection conn = connectionProvider.getConnection()) {
            return findOrderDetailsByIdAndUser(conn, orderId, userId);
        }
    }

    @Override
    public Optional<Order> findOrderDetailsByIdAndUser(Connection conn, int orderId, int userId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SELECT_ORDER_BY_ID_AND_USER_SQL)) {
            ps.setInt(1, orderId);
            ps.setInt(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                List<OrderItem> items = findOrderItems(conn, orderId);
                return Optional.of(mapOrder(rs, items));
            }
        }
    }

    @Override
    public Optional<Order> findOrderDetailsById(int orderId) throws SQLException {
        try (Connection conn = connectionProvider.getConnection()) {
            return loadOrderWithItems(conn, orderId);
        }
    }

    @Override
    public Optional<Order> lockOrderForUpdate(Connection conn, int orderId) throws SQLException {
        try (PreparedStatement lockPs = conn.prepareStatement(LOCK_ORDER_FOR_UPDATE_SQL)) {
            lockPs.setInt(1, orderId);
            try (ResultSet lockRs = lockPs.executeQuery()) {
                if (!lockRs.next()) {
                    return Optional.empty();
                }
            }
        }
        return loadOrderWithItems(conn, orderId);
    }

    @Override
    public boolean updateOrderStatus(Connection conn, int orderId, String newStatus) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(UPDATE_ORDER_STATUS_SQL)) {
            ps.setString(1, newStatus);
            ps.setInt(2, orderId);
            return ps.executeUpdate() == 1;
        }
    }

    private Optional<Order> loadOrderWithItems(Connection conn, int orderId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SELECT_ORDER_BY_ID_SQL)) {
            ps.setInt(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                List<OrderItem> items = findOrderItems(conn, orderId);
                return Optional.of(mapOrder(rs, items));
            }
        }
    }

    private List<OrderItem> findOrderItems(Connection conn, int orderId) throws SQLException {
        List<OrderItem> items = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(SELECT_ORDER_ITEMS_SQL)) {
            ps.setInt(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int pid = rs.getInt("product_id");
                    Integer productId = rs.wasNull() ? null : pid;
                    items.add(new OrderItem(
                            rs.getInt("id"),
                            rs.getInt("order_id"),
                            productId,
                            rs.getString("product_name"),
                            rs.getBigDecimal("unit_price"),
                            rs.getInt("quantity"),
                            rs.getBigDecimal("line_total")
                    ));
                }
            }
        }
        return items;
    }

    private Order mapOrder(ResultSet rs, List<OrderItem> items) throws SQLException {
        return new Order(
                rs.getInt("id"),
                rs.getInt("user_id"),
                rs.getString("customer_name"),
                rs.getString("customer_email"),
                rs.getBigDecimal("total_amount"),
                rs.getString("status"),
                rs.getString("shipping_address"),
                rs.getString("contact_phone"),
                rs.getString("idempotency_key"),
                rs.getString("payment_method"),
                rs.getString("payment_status"),
                rs.getString("transaction_reference"),
                rs.getTimestamp("created_at"),
                items
        );
    }
}
