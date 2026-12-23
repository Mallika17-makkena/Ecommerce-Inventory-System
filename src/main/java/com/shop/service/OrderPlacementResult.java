package com.shop.service;

import com.shop.model.Order;

/**
 * Result of OrderService.placeOrder indicating whether the returned order was
 * newly created or returned from an idempotent duplicate submission.
 */
public record OrderPlacementResult(Order order, boolean duplicate) {}
