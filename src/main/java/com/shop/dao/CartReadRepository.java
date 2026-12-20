package com.shop.dao;

import com.shop.model.CartItemView;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

/**
 * Integration boundary between the Shopping Cart module and Checkout & Order Management.
 *
 * Strictly scoped to reading cart items for checkout review/validation and clearing
 * the customer's cart items inside an active order-placement transaction.
 * Cart creation, add, update, and remove operations remain in the Shopping Cart module.
 */
public interface CartReadRepository {

    List<CartItemView> findCartItemsByUserId(int userId) throws SQLException;

    List<CartItemView> findCartItemsByUserId(Connection conn, int userId) throws SQLException;

    /**
     * Deletes all cart_items belonging to userId using the caller's open transaction connection.
     * Leaves the parent `cart` row intact so the Shopping Cart module does not have to recreate it.
     */
    int clearCartByUserId(Connection conn, int userId) throws SQLException;
}
