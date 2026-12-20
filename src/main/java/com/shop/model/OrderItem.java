package com.shop.model;

import com.shop.util.CurrencyUtil;

import java.math.BigDecimal;

/**
 * Immutable line item belonging to a persisted order (`order_items` table).
 */
public class OrderItem {
    private final int id;
    private final int orderId;
    private final Integer productId;
    private final String productName;
    private final BigDecimal unitPrice;
    private final int quantity;
    private final BigDecimal lineTotal;

    public OrderItem(int id, int orderId, Integer productId, String productName,
                     BigDecimal unitPrice, int quantity, BigDecimal lineTotal) {
        this.id = id;
        this.orderId = orderId;
        this.productId = productId;
        this.productName = productName;
        this.unitPrice = CurrencyUtil.scale(unitPrice);
        this.quantity = quantity;
        this.lineTotal = CurrencyUtil.scale(lineTotal);
    }

    public int getId() { return id; }
    public int getOrderId() { return orderId; }
    public Integer getProductId() { return productId; }
    public String getProductName() { return productName; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public int getQuantity() { return quantity; }
    public BigDecimal getLineTotal() { return lineTotal; }
}
