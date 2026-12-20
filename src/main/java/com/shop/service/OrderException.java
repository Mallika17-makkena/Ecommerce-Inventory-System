package com.shop.service;

/**
 * Typed domain exception for Checkout, Order Placement, Order History,
 * and Order Details operations.
 */
public class OrderException extends Exception {

    public enum ErrorCode {
        AUTH_REQUIRED,
        FORBIDDEN,
        VALIDATION_ERROR,
        EMPTY_CART,
        INSUFFICIENT_STOCK,
        NOT_FOUND,
        DATABASE_ERROR
    }

    private final ErrorCode code;

    public OrderException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public OrderException(ErrorCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public ErrorCode getCode() {
        return code;
    }
}
