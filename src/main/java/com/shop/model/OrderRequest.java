package com.shop.model;

/**
 * Validated input DTO submitted by the Checkout Form (Task 1) into OrderService.placeOrder (Task 2).
 */
public class OrderRequest {
    private final int userId;
    private final String shippingAddress;
    private final String contactPhone;
    private final String paymentMethod;
    private final String idempotencyKey;

    public OrderRequest(int userId, String shippingAddress, String contactPhone,
                        String paymentMethod, String idempotencyKey) {
        this.userId = userId;
        this.shippingAddress = shippingAddress;
        this.contactPhone = contactPhone;
        this.paymentMethod = paymentMethod;
        this.idempotencyKey = idempotencyKey;
    }

    public int getUserId() { return userId; }
    public String getShippingAddress() { return shippingAddress; }
    public String getContactPhone() { return contactPhone; }
    public String getPaymentMethod() { return paymentMethod; }
    public String getIdempotencyKey() { return idempotencyKey; }
}
