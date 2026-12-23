package com.shop.ui;

import com.shop.model.User;

import javax.swing.*;
import java.awt.*;

public class DashboardPanel extends JPanel {

    private final JLabel welcome = new JLabel("", SwingConstants.CENTER);
    private final JLabel role = new JLabel("", SwingConstants.CENTER);

    private final JButton manageProducts = new JButton("Manage Products");
    private final JButton manageCategories = new JButton("Manage Categories");
    private final JButton manageOrders = new JButton("Manage Orders");
    private final JButton browseCatalogue = new JButton("Browse Product Catalogue");
    private final JButton checkoutButton = new JButton("Checkout");
    private final JButton orderHistoryButton = new JButton("My Order History");

    private User user;

    public DashboardPanel(MainFrame frame) {

        setLayout(new GridBagLayout());

        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(10, 10, 10, 10);
        g.gridx = 0;
        g.fill = GridBagConstraints.HORIZONTAL;

        welcome.setFont(new Font("Arial", Font.BOLD, 22));

        g.gridy = 0;
        add(welcome, g);

        g.gridy = 1;
        add(role, g);

        g.gridy = 2;
        add(manageProducts, g);

        g.gridy = 3;
        add(manageCategories, g);

        g.gridy = 4;
        add(manageOrders, g);

        g.gridy = 5;
        add(browseCatalogue, g);

        g.gridy = 6;
        add(checkoutButton, g);

        g.gridy = 7;
        add(orderHistoryButton, g);

        JButton logout = new JButton("Logout");

        g.gridy = 8;
        add(logout, g);

        manageProducts.addActionListener(e -> frame.showProducts(user));

        manageCategories.addActionListener(e -> frame.showCategories(user));

        manageOrders.addActionListener(e -> frame.showAdminOrders(user));

        browseCatalogue.addActionListener(e -> frame.showCatalogue(user));

        checkoutButton.addActionListener(e -> frame.showCheckout(user));

        orderHistoryButton.addActionListener(e -> frame.showOrderHistory(user));

        logout.addActionListener(e -> {
            user = null;
            frame.show("login");
        });
    }

    public void setUser(User user) {

        this.user = user;

        welcome.setText("Welcome, " + user.getFullName() + "!");
        role.setText("Role: " + user.getRole());

        manageProducts.setVisible(user.isAdmin());
        manageCategories.setVisible(user.isAdmin());
        manageOrders.setVisible(user.isAdmin());

        browseCatalogue.setVisible(!user.isAdmin());
        checkoutButton.setVisible(!user.isAdmin());
        orderHistoryButton.setVisible(!user.isAdmin());

        revalidate();
        repaint();
    }
}
