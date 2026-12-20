package com.shop.dao;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * Integration boundary allowing the Payment & Order Lifecycle module to own
 * payment persistence rules while Checkout & Order Management records the
 * initial COD payment state inside the order-placement transaction.
 */
public interface PaymentRecordWriter {

    void recordPayment(Connection conn,
                       int orderId,
                       String paymentMethod,
                       String paymentStatus,
                       BigDecimal amount,
                       String transactionReference) throws SQLException;
}
