package com.shop.model;

import com.shop.util.CurrencyUtil;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;

/**
 * Immutable representation of an order (`orders` joined with `users`, `payments`,
 * and optionally `order_items`).
 * Compatible with Order Lifecycle/Cancellation and Invoice Generation modules.
 */
public class Order {
    private final int id;
    private final int userId;
    private final String customerName;
    private final String customerEmail;
    private final BigDecimal totalAmount;
    private final String status;
    private final String shippingAddress;
    private final String contactPhone;
    private final String idempotencyKey;
    private final String paymentMethod;
    private final String paymentStatus;
    private final String transactionReference;
    private final Timestamp createdAt;
    private final List<OrderItem> items;

    public Order(int id, int userId, String customerName, String customerEmail,
                 BigDecimal totalAmount, String status, String shippingAddress,
                 String contactPhone, String idempotencyKey, String paymentMethod,
                 String paymentStatus, String transactionReference,
                 Timestamp createdAt, List<OrderItem> items) {
        this.id = id;
        this.userId = userId;
        this.customerName = customerName;
        this.customerEmail = customerEmail;
        this.totalAmount = CurrencyUtil.scale(totalAmount);
        this.status = status;
        this.shippingAddress = shippingAddress;
        this.contactPhone = contactPhone;
        this.idempotencyKey = idempotencyKey;
        this.paymentMethod = paymentMethod;
        this.paymentStatus = paymentStatus;
        this.transactionReference = transactionReference;
        this.createdAt = createdAt == null ? null : new Timestamp(createdAt.getTime());
        this.items = items == null ? List.of() : List.copyOf(items);
    }

    public int getId() { return id; }
    public int getUserId() { return userId; }
    public String getCustomerName() { return customerName; }
    public String getCustomerEmail() { return customerEmail; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public String getStatus() { return status; }
    public String getShippingAddress() { return shippingAddress; }
    public String getContactPhone() { return contactPhone; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getPaymentMethod() { return paymentMethod; }
    public String getPaymentStatus() { return paymentStatus; }
    public String getTransactionReference() { return transactionReference; }
    public Timestamp getCreatedAt() { return createdAt == null ? null : new Timestamp(createdAt.getTime()); }
    public List<OrderItem> getItems() { return items; }

    public BigDecimal getItemsSubtotal() {
        BigDecimal sum = BigDecimal.ZERO;
        for (OrderItem item : items) {
            sum = sum.add(item.getLineTotal());
        }
        return CurrencyUtil.scale(sum);
    }

    public int getTotalQuantity() {
        int total = 0;
        for (OrderItem item : items) {
            total += item.getQuantity();
        }
        return total;
    }
}
