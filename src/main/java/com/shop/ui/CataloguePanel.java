package com.shop.ui;

import com.shop.model.Category;
import com.shop.model.Product;
import com.shop.model.User;
import com.shop.service.CatalogService;
import com.shop.util.DBConnection;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

public class CataloguePanel extends JPanel {

    private final MainFrame frame;
    private final CatalogService service = new CatalogService();

    private final JTextField searchField = new JTextField(14);
    private final JTextField minPriceField = new JTextField(7);
    private final JTextField maxPriceField = new JTextField(7);
    private final JComboBox<Category> categoryBox = new JComboBox<>();
    private final JLabel statusLabel = new JLabel(" ");

    private final SpinnerNumberModel qtyModel = new SpinnerNumberModel(1, 1, 999, 1);
    private final JSpinner quantitySpinner = new JSpinner(qtyModel);
    private final JButton addToCartButton = new JButton("Add to Cart");
    private final JButton goToCheckoutButton = new JButton("Go to Checkout");

    private final DefaultTableModel model = new DefaultTableModel(
            new String[]{"ID", "SKU", "Product Name", "Category", "Price", "Stock", "Availability"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };

    private final JTable table = new JTable(model);

    private List<Product> current = List.of();
    private User user;

    public CataloguePanel(MainFrame frame) {
        this.frame = frame;

        setLayout(new BorderLayout(10, 10));
        setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));

        // Header
        JPanel headerPanel = new JPanel(new BorderLayout());
        JLabel title = new JLabel("Product Catalogue");
        title.setFont(new Font("Arial", Font.BOLD, 22));
        statusLabel.setForeground(new Color(80, 80, 80));
        headerPanel.add(title, BorderLayout.WEST);
        headerPanel.add(statusLabel, BorderLayout.EAST);
        add(headerPanel, BorderLayout.NORTH);

        // Search and filter bar
        JPanel filterPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 5));
        filterPanel.add(new JLabel("Search:"));
        filterPanel.add(searchField);
        filterPanel.add(new JLabel("Category:"));
        filterPanel.add(categoryBox);
        filterPanel.add(new JLabel("Min Price:"));
        filterPanel.add(minPriceField);
        filterPanel.add(new JLabel("Max Price:"));
        filterPanel.add(maxPriceField);

        JButton searchButton = new JButton("Search / Filter");
        JButton resetButton = new JButton("Reset");
        filterPanel.add(searchButton);
        filterPanel.add(resetButton);

        // Table setup with sorting & double-click details
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(25);
        table.setAutoCreateRowSorter(true);
        table.getColumnModel().getColumn(0).setPreferredWidth(45);
        table.getColumnModel().getColumn(1).setPreferredWidth(80);
        table.getColumnModel().getColumn(2).setPreferredWidth(190);

        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && table.getSelectedRow() >= 0) {
                    viewDetails();
                }
            }
        });

        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                syncQuantitySpinnerWithSelection();
            }
        });

        JPanel centerPanel = new JPanel(new BorderLayout(5, 10));
        centerPanel.add(filterPanel, BorderLayout.NORTH);
        centerPanel.add(new JScrollPane(table), BorderLayout.CENTER);
        add(centerPanel, BorderLayout.CENTER);

        // Bottom action bar with Quantity selector & Add to Cart
        JPanel bottomBar = new JPanel(new BorderLayout(10, 0));

        JPanel leftActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        JButton detailsButton = new JButton("View Details");
        JButton backButton = new JButton("Back to Dashboard");
        leftActions.add(detailsButton);
        leftActions.add(backButton);

        JPanel cartActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        quantitySpinner.setPreferredSize(new Dimension(64, 28));
        addToCartButton.setBackground(new Color(14, 116, 144));
        addToCartButton.setForeground(Color.WHITE);
        addToCartButton.setOpaque(true);
        addToCartButton.setBorderPainted(false);
        addToCartButton.setFont(new Font("SansSerif", Font.BOLD, 12));
        addToCartButton.setFocusPainted(false);

        goToCheckoutButton.setFocusPainted(false);

        cartActions.add(new JLabel("Quantity:"));
        cartActions.add(quantitySpinner);
        cartActions.add(addToCartButton);
        cartActions.add(goToCheckoutButton);

        bottomBar.add(leftActions, BorderLayout.WEST);
        bottomBar.add(cartActions, BorderLayout.EAST);
        add(bottomBar, BorderLayout.SOUTH);

        // Event listeners
        searchButton.addActionListener(e -> searchProducts());
        searchField.addActionListener(e -> searchProducts());
        minPriceField.addActionListener(e -> searchProducts());
        maxPriceField.addActionListener(e -> searchProducts());
        categoryBox.addActionListener(e -> {
            if (categoryBox.isFocusOwner()) {
                searchProducts();
            }
        });

        resetButton.addActionListener(e -> {
            searchField.setText("");
            minPriceField.setText("");
            maxPriceField.setText("");
            if (categoryBox.getItemCount() > 0) {
                categoryBox.setSelectedIndex(0);
            }
            searchProducts();
        });

        detailsButton.addActionListener(e -> viewDetails());
        backButton.addActionListener(e -> frame.showDashboard(user));
        addToCartButton.addActionListener(e -> handleAddToCart());
        goToCheckoutButton.addActionListener(e -> frame.showCheckout(user));
    }

    public void setUser(User user) {
        this.user = user;
        loadCategories();
        searchProducts();
    }

    private void syncQuantitySpinnerWithSelection() {
        int viewRow = table.getSelectedRow();
        if (viewRow < 0) {
            qtyModel.setMaximum(999);
            qtyModel.setValue(1);
            addToCartButton.setEnabled(false);
            return;
        }
        int modelRow = table.convertRowIndexToModel(viewRow);
        Product selected = current.get(modelRow);
        int stock = selected.getStockQuantity();
        if (stock <= 0) {
            qtyModel.setMaximum(1);
            qtyModel.setValue(1);
            addToCartButton.setEnabled(false);
        } else {
            qtyModel.setMaximum(stock);
            int currentVal = ((Number) qtyModel.getValue()).intValue();
            if (currentVal > stock || currentVal < 1) {
                qtyModel.setValue(1);
            }
            addToCartButton.setEnabled(true);
        }
    }

    private void handleAddToCart() {
        if (user == null) {
            JOptionPane.showMessageDialog(this, "Please log in first.", "Authentication Required", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int viewRow = table.getSelectedRow();
        if (viewRow < 0) {
            JOptionPane.showMessageDialog(this, "Please select a product from the table first.", "No Product Selected", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int modelRow = table.convertRowIndexToModel(viewRow);
        Product selected = current.get(modelRow);
        int requestedQty = ((Number) quantitySpinner.getValue()).intValue();

        try {
            Product latest = service.getProductById(selected.getId()).orElse(selected);
            if (latest.getStockQuantity() <= 0) {
                JOptionPane.showMessageDialog(this, latest.getName() + " is currently out of stock.", "Out of Stock", JOptionPane.WARNING_MESSAGE);
                searchProducts();
                return;
            }
            if (requestedQty <= 0 || requestedQty > latest.getStockQuantity()) {
                JOptionPane.showMessageDialog(this,
                        "Please select a quantity between 1 and " + latest.getStockQuantity() + ".",
                        "Invalid Quantity", JOptionPane.WARNING_MESSAGE);
                return;
            }

            int finalCartQty = upsertCartItem(user.getId(), latest.getId(), requestedQty, latest.getStockQuantity());
            JOptionPane.showMessageDialog(
                    this,
                    "Added " + requestedQty + " x " + latest.getName() + " to your cart.\n"
                            + "Total quantity in cart for this item: " + finalCartQty,
                    "Added to Cart",
                    JOptionPane.INFORMATION_MESSAGE
            );
            qtyModel.setValue(1);
        } catch (IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Stock Limit Reached", JOptionPane.WARNING_MESSAGE);
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Database error while updating cart: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private int upsertCartItem(int userId, int productId, int addQty, int maxStock) throws SQLException {
        String findCartSql = "SELECT id FROM cart WHERE user_id = ? LIMIT 1";
        String createCartSql = "INSERT INTO cart (user_id) VALUES (?)";
        String selectItemSql = "SELECT id, quantity FROM cart_items WHERE cart_id = ? AND product_id = ?";
        String updateItemSql = "UPDATE cart_items SET quantity = ? WHERE id = ?";
        String insertItemSql = "INSERT INTO cart_items (cart_id, product_id, quantity) VALUES (?, ?, ?)";

        try (Connection conn = DBConnection.getConnection()) {
            Integer cartId = null;
            try (PreparedStatement ps = conn.prepareStatement(findCartSql)) {
                ps.setInt(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        cartId = rs.getInt("id");
                    }
                }
            }
            if (cartId == null) {
                try (PreparedStatement ps = conn.prepareStatement(createCartSql, PreparedStatement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, userId);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (keys.next()) {
                            cartId = keys.getInt(1);
                        }
                    }
                }
            }

            Integer existingRowId = null;
            int existingQty = 0;
            try (PreparedStatement ps = conn.prepareStatement(selectItemSql)) {
                ps.setInt(1, cartId);
                ps.setInt(2, productId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        existingRowId = rs.getInt("id");
                        existingQty = rs.getInt("quantity");
                    }
                }
            }

            int newQty = existingQty + addQty;
            if (newQty > maxStock) {
                throw new IllegalArgumentException(
                        "Cannot add " + addQty + " more unit(s). You already have " + existingQty
                                + " in your cart and only " + maxStock + " unit(s) are available in stock.");
            }

            if (existingRowId != null) {
                try (PreparedStatement ps = conn.prepareStatement(updateItemSql)) {
                    ps.setInt(1, newQty);
                    ps.setInt(2, existingRowId);
                    ps.executeUpdate();
                }
            } else {
                try (PreparedStatement ps = conn.prepareStatement(insertItemSql)) {
                    ps.setInt(1, cartId);
                    ps.setInt(2, productId);
                    ps.setInt(3, addQty);
                    ps.executeUpdate();
                }
            }
            return newQty;
        }
    }

    private void loadCategories() {
        categoryBox.removeAllItems();
        categoryBox.addItem(null);

        try {
            List<Category> categories = service.categories();
            for (Category category : categories) {
                categoryBox.addItem(category);
            }
        } catch (SQLException e) {
            JOptionPane.showMessageDialog(
                    this,
                    "Unable to load categories: " + e.getMessage(),
                    "Database Error",
                    JOptionPane.ERROR_MESSAGE
            );
        }

        categoryBox.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    JList<?> list, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                setText(value == null ? "All Categories" : value.toString());
                return this;
            }
        });
    }

    private void searchProducts() {
        try {
            String keyword = searchField.getText().trim();
            Category selectedCategory = (Category) categoryBox.getSelectedItem();
            Integer categoryId = selectedCategory == null ? null : selectedCategory.getId();

            BigDecimal minPrice = minPriceField.getText().trim().isEmpty()
                    ? null : new BigDecimal(minPriceField.getText().trim());
            BigDecimal maxPrice = maxPriceField.getText().trim().isEmpty()
                    ? null : new BigDecimal(maxPriceField.getText().trim());

            current = service.searchProducts(keyword, categoryId, minPrice, maxPrice);
            model.setRowCount(0);

            for (Product p : current) {
                String availability = p.getStockQuantity() <= 0
                        ? "Out of Stock"
                        : (p.isLowStock() ? "Low Stock" : "In Stock");

                model.addRow(new Object[]{
                        p.getId(),
                        p.getSku() == null ? "-" : p.getSku(),
                        p.getName(),
                        p.getCategoryName() == null ? "-" : p.getCategoryName(),
                        "₹" + p.getPrice(),
                        p.getStockQuantity(),
                        availability
                });
            }

            statusLabel.setText(current.isEmpty()
                    ? "No matching products found."
                    : "Showing " + current.size() + " product(s)");

            if (!current.isEmpty()) {
                table.setRowSelectionInterval(0, 0);
            } else {
                syncQuantitySpinnerWithSelection();
            }

        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(
                    this,
                    "Please enter valid numbers for price.",
                    "Invalid Input",
                    JOptionPane.ERROR_MESSAGE
            );
        } catch (IllegalArgumentException e) {
            JOptionPane.showMessageDialog(
                    this,
                    e.getMessage(),
                    "Invalid Filter",
                    JOptionPane.ERROR_MESSAGE
            );
        } catch (SQLException e) {
            JOptionPane.showMessageDialog(
                    this,
                    "Database error: " + e.getMessage(),
                    "Error",
                    JOptionPane.ERROR_MESSAGE
            );
        }
    }

    private void viewDetails() {
        int viewRow = table.getSelectedRow();
        if (viewRow < 0) {
            JOptionPane.showMessageDialog(this, "Please select a product first.");
            return;
        }

        int modelRow = table.convertRowIndexToModel(viewRow);
        Product selected = current.get(modelRow);

        Product p = selected;
        try {
            p = service.getProductById(selected.getId()).orElse(selected);
        } catch (SQLException ignored) {
        }

        String status = p.getStockQuantity() <= 0
                ? "Out of Stock"
                : (p.isLowStock() ? "Low Stock (" + p.getStockQuantity() + " left)" : "In Stock");

        String details = """
                Product Name: %s
                SKU: %s
                Category: %s
                Price: ₹%s
                Availability: %s (%d units)

                Description:
                %s
                """.formatted(
                p.getName(),
                p.getSku() == null || p.getSku().isBlank() ? "-" : p.getSku(),
                p.getCategoryName() == null ? "-" : p.getCategoryName(),
                p.getPrice(),
                status,
                p.getStockQuantity(),
                (p.getDescription() == null || p.getDescription().isBlank())
                        ? "No description available." : p.getDescription()
        );

        JOptionPane.showMessageDialog(
                this,
                details,
                "Product Details - " + p.getName(),
                JOptionPane.INFORMATION_MESSAGE
        );
    }
}
