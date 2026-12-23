package com.shop.dao;

import com.shop.model.Order;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * Persistence contract for order placement, order history, order details,
 * and Member 2 lifecycle management (cancellation, stock restoration, admin status flow).
 */
public interface OrderRepository {

    record LockedProduct(int id, String name, BigDecimal price, int stockQuantity, boolean active) {}

    record IdempotencyMatch(int orderId, int userId) {}

    Optional<IdempotencyMatch> findByIdempotencyKey(Connection conn, String idempotencyKey) throws SQLException;

    Optional<LockedProduct> lockProductForOrder(Connection conn, int productId) throws SQLException;

    boolean deductProductStock(Connection conn, int productId, int quantity) throws SQLException;

    void insertInventorySaleTransaction(Connection conn, int productId, int quantity, int orderId) throws SQLException;

    int insertOrder(Connection conn,
                    int userId,
                    BigDecimal totalAmount,
                    String status,
                    String shippingAddress,
                    String contactPhone,
                    String idempotencyKey) throws SQLException;

    void insertOrderItem(Connection conn,
                         int orderId,
                         int productId,
                         String productName,
                         BigDecimal unitPrice,
                         int quantity,
                         BigDecimal lineTotal) throws SQLException;

    List<Order> findOrdersByUserId(int userId) throws SQLException;

    Optional<Order> findOrderDetailsByIdAndUser(int orderId, int userId) throws SQLException;

    Optional<Order> findOrderDetailsByIdAndUser(Connection conn, int orderId, int userId) throws SQLException;

    // -------------------------------------------------------------------------
    // Member 2: Order Lifecycle, Cancellation & Stock Restoration
    // -------------------------------------------------------------------------

    default List<Order> findAllOrders(String statusFilter) throws SQLException {
        throw new UnsupportedOperationException("findAllOrders not implemented");
    }

    default Optional<Order> findOrderDetailsById(int orderId) throws SQLException {
        throw new UnsupportedOperationException("findOrderDetailsById not implemented");
    }

    default Optional<Order> lockOrderForUpdate(Connection conn, int orderId) throws SQLException {
        throw new UnsupportedOperationException("lockOrderForUpdate not implemented");
    }

    default boolean updateOrderStatus(Connection conn, int orderId, String newStatus) throws SQLException {
        throw new UnsupportedOperationException("updateOrderStatus not implemented");
    }

    default boolean restoreProductStock(Connection conn, int productId, int quantity) throws SQLException {
        throw new UnsupportedOperationException("restoreProductStock not implemented");
    }

    default void insertInventoryReturnTransaction(Connection conn, int productId, int quantity, int orderId, String reason) throws SQLException {
        throw new UnsupportedOperationException("insertInventoryReturnTransaction not implemented");
    }
}
