package com.shop.ui;

import com.shop.model.User;

import javax.swing.*;
import java.awt.*;

public class MainFrame extends JFrame {

    private final CardLayout cards = new CardLayout();
    private final JPanel root = new JPanel(cards);

    private final DashboardPanel dashboard = new DashboardPanel(this);
    private final ProductPanel productPanel = new ProductPanel(this);
    private final CategoryPanel categoryPanel = new CategoryPanel(this);
    private final CataloguePanel cataloguePanel = new CataloguePanel(this);
    private final CheckoutPanel checkoutPanel = new CheckoutPanel(this);
    private final OrderHistoryPanel orderHistoryPanel = new OrderHistoryPanel(this);
    private final OrderDetailsPanel orderDetailsPanel = new OrderDetailsPanel(this);
    private final AdminOrderManagementPanel adminOrderPanel = new AdminOrderManagementPanel(this);

    public MainFrame() {

        setTitle("E-Commerce & Inventory Management");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1040, 680);
        setMinimumSize(new Dimension(900, 580));
        setLocationRelativeTo(null);

        root.add(new LoginPanel(this), "login");
        root.add(new RegisterPanel(this), "register");
        root.add(dashboard, "dashboard");
        root.add(productPanel, "products");
        root.add(categoryPanel, "categories");
        root.add(cataloguePanel, "catalogue");
        root.add(checkoutPanel, "checkout");
        root.add(orderHistoryPanel, "orderHistory");
        root.add(orderDetailsPanel, "orderDetails");
        root.add(adminOrderPanel, "adminOrders");

        add(root);
        show("login");
    }

    public void show(String name) {
        cards.show(root, name);
    }

    public void showDashboard(User user) {
        dashboard.setUser(user);
        show("dashboard");
    }

    public void showProducts(User user) {
        productPanel.setUser(user);
        show("products");
    }

    public void showCategories(User user) {
        categoryPanel.setUser(user);
        show("categories");
    }

    public void showCatalogue(User user) {
        cataloguePanel.setUser(user);
        show("catalogue");
    }

    public void showCheckout(User user) {
        checkoutPanel.setUser(user);
        show("checkout");
    }

    public void showOrderHistory(User user) {
        orderHistoryPanel.setUser(user);
        show("orderHistory");
    }

    public void showOrderDetails(User user, int orderId) {
        orderDetailsPanel.loadOrder(user, orderId);
        show("orderDetails");
    }

    public void showAdminOrders(User user) {
        adminOrderPanel.setUser(user);
        show("adminOrders");
    }
}
