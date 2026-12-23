package com.shop.dao;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/**
 * JDBC implementation managing `payments` records for order placement,
 * COD delivery settlement, test-mode payments, and cancellation/refund states.
 */
public class PaymentDAO implements PaymentRecordWriter {

    private static final String INSERT_PAYMENT_SQL = """
            INSERT INTO payments (order_id, payment_method, payment_status, amount, transaction_reference)
            VALUES (?, ?, ?, ?, ?)
            """;

    private static final String UPDATE_LATEST_PAYMENT_STATUS_SQL = """
            UPDATE payments
            SET payment_status = ?,
                transaction_reference = COALESCE(?, transaction_reference)
            WHERE order_id = ?
            ORDER BY id DESC
            LIMIT 1
            """;

    @Override
    public void recordPayment(Connection conn,
                              int orderId,
                              String paymentMethod,
                              String paymentStatus,
                              BigDecimal amount,
                              String transactionReference) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(INSERT_PAYMENT_SQL)) {
            ps.setInt(1, orderId);
            ps.setString(2, paymentMethod);
            ps.setString(3, paymentStatus);
            ps.setBigDecimal(4, amount);
            ps.setString(5, transactionReference);
            ps.executeUpdate();
        }
    }

    @Override
    public boolean updatePaymentStatus(Connection conn,
                                       int orderId,
                                       String paymentStatus,
                                       String transactionReference) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(UPDATE_LATEST_PAYMENT_STATUS_SQL)) {
            ps.setString(1, paymentStatus);
            if (transactionReference == null || transactionReference.isBlank()) {
                ps.setNull(2, java.sql.Types.VARCHAR);
            } else {
                ps.setString(2, transactionReference.trim());
            }
            ps.setInt(3, orderId);
            return ps.executeUpdate() >= 1;
        }
    }
}
