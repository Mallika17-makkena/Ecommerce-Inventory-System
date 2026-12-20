package com.shop.model;

import com.shop.util.CurrencyUtil;

import java.math.BigDecimal;

/**
 * Read-only view of a cart line item sourced from ecommerce_db's `cart` and
 * `cart_items` tables joined with `products`.
 * Integration DTO passed from the Shopping Cart reader into Checkout & Order Management.
 */
public class CartItemView {
    private final int cartItemId;
    private final int productId;
    private final String sku;
    private final String productName;
    private final BigDecimal unitPrice;
    private final int quantity;
    private final int availableStock;
    private final boolean productFound;
    private final boolean active;

    public CartItemView(int cartItemId, int productId, String sku, String productName,
                        BigDecimal unitPrice, int quantity, int availableStock,
                        boolean productFound, boolean active) {
        this.cartItemId = cartItemId;
        this.productId = productId;
        this.sku = sku;
        this.productName = productName;
        this.unitPrice = CurrencyUtil.scale(unitPrice);
        this.quantity = quantity;
        this.availableStock = availableStock;
        this.productFound = productFound;
        this.active = active;
    }

    public int getCartItemId() { return cartItemId; }
    public int getProductId() { return productId; }
    public String getSku() { return sku; }
    public String getProductName() { return productName; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public int getQuantity() { return quantity; }
    public int getAvailableStock() { return availableStock; }
    public boolean isProductFound() { return productFound; }
    public boolean isActive() { return active; }

    public BigDecimal getLineTotal() {
        if (!productFound || quantity <= 0) {
            return CurrencyUtil.scale(BigDecimal.ZERO);
        }
        return CurrencyUtil.scale(unitPrice.multiply(BigDecimal.valueOf(quantity)));
    }

    public boolean hasStockIssue() {
        return !productFound || !active || quantity <= 0 || availableStock < quantity;
    }

    public String getAvailabilityStatus() {
        if (!productFound) {
            return "Product Unavailable";
        }
        if (!active) {
            return "Discontinued";
        }
        if (quantity <= 0) {
            return "Invalid Quantity";
        }
        if (availableStock <= 0) {
            return "Out of Stock";
        }
        if (availableStock < quantity) {
            return "Only " + availableStock + " left";
        }
        return "In Stock (" + availableStock + ")";
    }
}
