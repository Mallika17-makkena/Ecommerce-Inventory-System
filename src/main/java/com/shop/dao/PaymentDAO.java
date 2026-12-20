package com.shop.dao;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/**
 * JDBC implementation inserting payment records into `payments` inside the
 * active order-placement transaction.
 */
public class PaymentDAO implements PaymentRecordWriter {

    private static final String INSERT_PAYMENT_SQL = """
            INSERT INTO payments (order_id, payment_method, payment_status, amount, transaction_reference)
            VALUES (?, ?, ?, ?, ?)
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
}
