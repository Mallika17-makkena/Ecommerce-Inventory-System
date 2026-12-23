package com.shop.dao;

import com.shop.model.CartItemView;
import com.shop.util.DBConnection;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC implementation that strictly reads and clears `cart` and `cart_items`
 * in `ecommerce_db` using PreparedStatements.
 */
public class JdbcCartReadDAO implements CartReadRepository {

    private static final String SELECT_CART_ITEMS_SQL = """
            SELECT ci.id AS cart_item_id,
                   ci.product_id,
                   p.sku,
                   p.name AS product_name,
                   p.price AS unit_price,
                   ci.quantity,
                   p.stock_quantity,
                   p.is_active,
                   (p.id IS NOT NULL) AS product_found
            FROM cart c
            INNER JOIN cart_items ci ON ci.cart_id = c.id
            LEFT JOIN products p ON p.id = ci.product_id
            WHERE c.user_id = ?
            ORDER BY ci.product_id ASC
            """;

    private static final String CLEAR_CART_ITEMS_SQL = """
            DELETE ci
            FROM cart_items ci
            INNER JOIN cart c ON ci.cart_id = c.id
            WHERE c.user_id = ?
            """;

    private final ConnectionProvider connectionProvider;

    public JdbcCartReadDAO() {
        this(DBConnection::getConnection);
    }

    public JdbcCartReadDAO(ConnectionProvider connectionProvider) {
        this.connectionProvider = connectionProvider;
    }

    @Override
    public List<CartItemView> findCartItemsByUserId(int userId) throws SQLException {
        try (Connection conn = connectionProvider.getConnection()) {
            return findCartItemsByUserId(conn, userId);
        }
    }

    @Override
    public List<CartItemView> findCartItemsByUserId(Connection conn, int userId) throws SQLException {
        List<CartItemView> items = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(SELECT_CART_ITEMS_SQL)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    boolean productFound = rs.getBoolean("product_found");
                    int productId = rs.getInt("product_id");
                    String name = productFound ? rs.getString("product_name") : "Unavailable Product (#" + productId + ")";
                    String sku = productFound ? rs.getString("sku") : null;
                    BigDecimal price = productFound && rs.getBigDecimal("unit_price") != null
                            ? rs.getBigDecimal("unit_price")
                            : BigDecimal.ZERO;
                    int stock = productFound ? rs.getInt("stock_quantity") : 0;
                    boolean active = productFound && rs.getBoolean("is_active");

                    items.add(new CartItemView(
                            rs.getInt("cart_item_id"),
                            productId,
                            sku,
                            name,
                            price,
                            rs.getInt("quantity"),
                            stock,
                            productFound,
                            active
                    ));
                }
            }
        }
        return items;
    }

    @Override
    public int clearCartByUserId(Connection conn, int userId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(CLEAR_CART_ITEMS_SQL)) {
            ps.setInt(1, userId);
            return ps.executeUpdate();
        }
    }
}
