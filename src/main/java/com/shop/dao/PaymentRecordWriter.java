package com.shop.dao;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;

public interface PaymentRecordWriter {

    void recordPayment(Connection conn,
                       int orderId,
                       String paymentMethod,
                       String paymentStatus,
                       BigDecimal amount,
                       String transactionReference) throws SQLException;

    default boolean updatePaymentStatus(Connection conn,
                                        int orderId,
                                        String paymentStatus,
                                        String transactionReference) throws SQLException {
        throw new UnsupportedOperationException("updatePaymentStatus not implemented");
    }
}
