package com.shop.ui;

import com.shop.model.CartItemView;
import com.shop.model.Order;
import com.shop.model.OrderRequest;
import com.shop.model.User;
import com.shop.service.OrderException;
import com.shop.service.OrderService;
import com.shop.util.CurrencyUtil;
import com.shop.util.DBConnection;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

public class CheckoutPanel extends JPanel {

    private static final Color PRIMARY = new Color(14, 116, 144);
    private static final Color TEXT_DARK = new Color(15, 23, 42);
    private static final Color TEXT_MUTED = new Color(100, 116, 139);
    private static final Color SURFACE = Color.WHITE;
    private static final Color CANVAS = new Color(244, 246, 250);
    private static final Color BORDER_COLOR = new Color(203, 213, 225);
    private static final Color DANGER_BG = new Color(254, 242, 242);
    private static final Color DANGER_TEXT = new Color(185, 28, 28);
    private static final Color SUCCESS_TEXT = new Color(5, 150, 105);

    private static final String OPTION_COD = "Cash on Delivery (COD)";
    private static final String OPTION_ONLINE_TEST = "Online Payment (Test-Mode)";

    private final MainFrame frame;
    private final OrderService orderService;

    private User currentUser;
    private OrderService.CheckoutSummary currentSummary;
    private String currentIdempotencyKey;
    private boolean submitting = false;

    private final JLabel customerBadge = new JLabel(" ");
    private final JLabel statusBanner = new JLabel(" ");
    private final JPanel bannerWrapper = new JPanel(new BorderLayout());

    private final DefaultTableModel itemsModel = new DefaultTableModel(
            new String[]{"ID", "SKU", "Product Name", "Unit Price", "Qty", "Subtotal", "Availability"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable itemsTable = new JTable(itemsModel);

    private final JTextArea shippingAddressArea = new JTextArea(4, 26);
    private final JTextField contactPhoneField = new JTextField(22);
    private final JComboBox<String> paymentMethodBox = new JComboBox<>(new String[]{OPTION_COD, OPTION_ONLINE_TEST});
    private final JTextArea paymentNote = new JTextArea(
            "COD orders start as 'pending' and settle to 'paid' upon delivery.");

    private final JLabel selectedItemLabel = new JLabel("Selected Item: None");
    private final JLabel subtotalValue = new JLabel("₹0.00", SwingConstants.RIGHT);
    private final JLabel taxValue = new JLabel("₹0.00", SwingConstants.RIGHT);
    private final JLabel grandTotalValue = new JLabel("₹0.00", SwingConstants.RIGHT);
    private final JLabel itemCountLabel = new JLabel("0 item(s)");

    private final SpinnerNumberModel editQtyModel = new SpinnerNumberModel(1, 1, 999, 1);
    private final JSpinner editQtySpinner = new JSpinner(editQtyModel);
    private final JButton updateQtyBtn = new JButton("Update Qty");
    private final JButton removeItemBtn = new JButton("Remove Item");

    private final JButton placeOrderBtn = new JButton("Place Order");
    private final JButton refreshBtn = new JButton("Refresh Cart");
    private final JButton backBtn = new JButton("Back to Dashboard");

    public CheckoutPanel(MainFrame frame) {
        this(frame, new OrderService());
    }

    public CheckoutPanel(MainFrame frame, OrderService orderService) {
        this.frame = frame;
        this.orderService = orderService;

        setLayout(new BorderLayout(12, 12));
        setBackground(CANVAS);
        setBorder(new EmptyBorder(16, 18, 16, 18));

        add(buildHeader(), BorderLayout.NORTH);
        add(buildCenter(), BorderLayout.CENTER);
        add(buildFooter(), BorderLayout.SOUTH);

        configureListeners();
    }

    private JPanel buildHeader() {
        JPanel top = new JPanel(new BorderLayout(0, 8));
        top.setOpaque(false);

        JPanel titleRow = new JPanel(new BorderLayout(12, 0));
        titleRow.setOpaque(false);

        JPanel left = new JPanel();
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        left.setOpaque(false);

        JLabel title = new JLabel("Checkout");
        title.setFont(new Font("SansSerif", Font.BOLD, 22));
        title.setForeground(TEXT_DARK);

        JLabel subtitle = new JLabel("Select the item you want to purchase, enter delivery details, and choose COD or Online Test-Mode payment. ");
        subtitle.setFont(new Font("SansSerif", Font.PLAIN, 12));
        subtitle.setForeground(TEXT_MUTED);
        subtitle.setBorder(new EmptyBorder(0, 0, 0, 14));

        left.add(title);
        left.add(Box.createVerticalStrut(2));
        left.add(subtitle);

        customerBadge.setFont(new Font("SansSerif", Font.BOLD, 12));
        customerBadge.setForeground(PRIMARY);
        customerBadge.setBorder(new EmptyBorder(4, 10, 4, 18));

        titleRow.add(left, BorderLayout.CENTER);
        titleRow.add(customerBadge, BorderLayout.EAST);

        bannerWrapper.setOpaque(true);
        bannerWrapper.setBackground(DANGER_BG);
        bannerWrapper.setBorder(new CompoundBorder(
                new LineBorder(new Color(254, 202, 202), 1),
                new EmptyBorder(8, 12, 8, 12)));
        statusBanner.setFont(new Font("SansSerif", Font.PLAIN, 12));
        statusBanner.setForeground(DANGER_TEXT);
        bannerWrapper.add(statusBanner, BorderLayout.CENTER);
        bannerWrapper.setVisible(false);

        top.add(titleRow, BorderLayout.NORTH);
        top.add(bannerWrapper, BorderLayout.SOUTH);
        return top;
    }

    private JComponent buildCenter() {
        JPanel split = new JPanel(new BorderLayout(14, 0));
        split.setOpaque(false);

        JPanel itemsCard = createCardPanel("Selected Cart Items (Click Row to Order)");
        itemsCard.setLayout(new BorderLayout(0, 8));

        itemsTable.setRowHeight(26);
        itemsTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        itemsTable.setAutoCreateRowSorter(false);
        itemsTable.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 12));
        itemsTable.getColumnModel().getColumn(0).setPreferredWidth(38);
        itemsTable.getColumnModel().getColumn(1).setPreferredWidth(72);
        itemsTable.getColumnModel().getColumn(2).setPreferredWidth(160);
        itemsTable.getColumnModel().getColumn(3).setPreferredWidth(96);
        itemsTable.getColumnModel().getColumn(4).setPreferredWidth(40);
        itemsTable.getColumnModel().getColumn(5).setPreferredWidth(100);
        itemsTable.getColumnModel().getColumn(6).setPreferredWidth(116);

        DefaultTableCellRenderer leftRenderer = paddedRenderer(SwingConstants.LEFT, 8, 8);
        DefaultTableCellRenderer rightRenderer = paddedRenderer(SwingConstants.RIGHT, 6, 12);
        DefaultTableCellRenderer centerRenderer = paddedRenderer(SwingConstants.CENTER, 4, 4);

        itemsTable.getColumnModel().getColumn(0).setCellRenderer(centerRenderer);
        itemsTable.getColumnModel().getColumn(1).setCellRenderer(leftRenderer);
        itemsTable.getColumnModel().getColumn(2).setCellRenderer(leftRenderer);
        itemsTable.getColumnModel().getColumn(3).setCellRenderer(rightRenderer);
        itemsTable.getColumnModel().getColumn(4).setCellRenderer(centerRenderer);
        itemsTable.getColumnModel().getColumn(5).setCellRenderer(rightRenderer);
        itemsTable.getColumnModel().getColumn(6).setCellRenderer(leftRenderer);

        JScrollPane tableScroll = new JScrollPane(itemsTable);
        tableScroll.setBorder(new LineBorder(BORDER_COLOR, 1));
        itemsCard.add(tableScroll, BorderLayout.CENTER);

        JPanel countBar = new JPanel(new BorderLayout(8, 0));
        countBar.setOpaque(false);
        itemCountLabel.setFont(new Font("SansSerif", Font.PLAIN, 12));
        itemCountLabel.setForeground(TEXT_MUTED);
        itemCountLabel.setBorder(new EmptyBorder(2, 2, 0, 8));

        JPanel itemControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        itemControls.setOpaque(false);
        editQtySpinner.setPreferredSize(new Dimension(58, 25));
        updateQtyBtn.setFocusPainted(false);
        removeItemBtn.setFocusPainted(false);
        updateQtyBtn.setEnabled(false);
        removeItemBtn.setEnabled(false);
        itemControls.add(new JLabel("Qty:"));
        itemControls.add(editQtySpinner);
        itemControls.add(updateQtyBtn);
        itemControls.add(removeItemBtn);

        countBar.add(itemCountLabel, BorderLayout.WEST);
        countBar.add(itemControls, BorderLayout.EAST);
        itemsCard.add(countBar, BorderLayout.SOUTH);

        JPanel rightCol = new JPanel();
        rightCol.setLayout(new BoxLayout(rightCol, BoxLayout.Y_AXIS));
        rightCol.setOpaque(false);
        rightCol.setPreferredSize(new Dimension(340, 440));

        JPanel deliveryCard = createCardPanel("Delivery & Payment Details");
        deliveryCard.setLayout(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.weightx = 1.0;

        g.gridx = 0; g.gridy = 0;
        deliveryCard.add(makeFieldLabel("Shipping Address *"), g);

        shippingAddressArea.setLineWrap(true);
        shippingAddressArea.setWrapStyleWord(true);
        shippingAddressArea.setFont(new Font("SansSerif", Font.PLAIN, 12));
        JScrollPane addrScroll = new JScrollPane(shippingAddressArea);
        addrScroll.setBorder(new LineBorder(BORDER_COLOR, 1));
        g.gridy = 1;
        g.ipady = 28;
        deliveryCard.add(addrScroll, g);
        g.ipady = 0;

        g.gridy = 2;
        deliveryCard.add(makeFieldLabel("Contact Phone (7-15 digits) *"), g);

        contactPhoneField.setFont(new Font("SansSerif", Font.PLAIN, 12));
        g.gridy = 3;
        deliveryCard.add(contactPhoneField, g);

        g.gridy = 4;
        deliveryCard.add(makeFieldLabel("Payment Method *"), g);

        paymentMethodBox.setFont(new Font("SansSerif", Font.PLAIN, 12));
        g.gridy = 5;
        deliveryCard.add(paymentMethodBox, g);

        paymentNote.setLineWrap(true);
        paymentNote.setWrapStyleWord(true);
        paymentNote.setEditable(false);
        paymentNote.setOpaque(false);
        paymentNote.setFocusable(false);
        paymentNote.setBorder(new EmptyBorder(2, 0, 0, 0));
        paymentNote.setFont(new Font("SansSerif", Font.PLAIN, 11));
        paymentNote.setForeground(TEXT_MUTED);
        g.gridy = 6;
        deliveryCard.add(paymentNote, g);

        JPanel summaryCard = createCardPanel("Selected Item Summary");
        summaryCard.setLayout(new BorderLayout(0, 6));

        selectedItemLabel.setFont(new Font("SansSerif", Font.BOLD, 12));
        selectedItemLabel.setForeground(PRIMARY);
        summaryCard.add(selectedItemLabel, BorderLayout.NORTH);

        JPanel totalsGrid = new JPanel(new GridLayout(3, 2, 8, 6));
        totalsGrid.setOpaque(false);

        JLabel subLbl = new JLabel("Item Subtotal:");
        JLabel taxLbl = new JLabel("Applicable Tax:");
        JLabel totalLbl = new JLabel("Payable Total:");
        subLbl.setFont(new Font("SansSerif", Font.PLAIN, 13));
        taxLbl.setFont(new Font("SansSerif", Font.PLAIN, 13));
        totalLbl.setFont(new Font("SansSerif", Font.BOLD, 15));
        totalLbl.setForeground(TEXT_DARK);

        subtotalValue.setFont(new Font("SansSerif", Font.PLAIN, 13));
        taxValue.setFont(new Font("SansSerif", Font.PLAIN, 13));
        grandTotalValue.setFont(new Font("SansSerif", Font.BOLD, 16));
        grandTotalValue.setForeground(PRIMARY);
        subtotalValue.setBorder(new EmptyBorder(0, 0, 0, 8));
        taxValue.setBorder(new EmptyBorder(0, 0, 0, 8));
        grandTotalValue.setBorder(new EmptyBorder(0, 0, 0, 8));

        totalsGrid.add(subLbl);
        totalsGrid.add(subtotalValue);
        totalsGrid.add(taxLbl);
        totalsGrid.add(taxValue);
        totalsGrid.add(totalLbl);
        totalsGrid.add(grandTotalValue);
        summaryCard.add(totalsGrid, BorderLayout.CENTER);

        rightCol.add(deliveryCard);
        rightCol.add(Box.createVerticalStrut(12));
        rightCol.add(summaryCard);

        split.add(itemsCard, BorderLayout.CENTER);
        split.add(rightCol, BorderLayout.EAST);
        return split;
    }

    private JPanel buildFooter() {
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        footer.setBorder(new EmptyBorder(6, 0, 0, 0));

        backBtn.setFocusPainted(false);
        refreshBtn.setFocusPainted(false);
        JPanel leftBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        leftBtns.setOpaque(false);
        leftBtns.add(backBtn);
        leftBtns.add(refreshBtn);

        placeOrderBtn.setBackground(PRIMARY);
        placeOrderBtn.setForeground(Color.WHITE);
        placeOrderBtn.setOpaque(true);
        placeOrderBtn.setBorderPainted(false);
        placeOrderBtn.setFont(new Font("SansSerif", Font.BOLD, 13));
        placeOrderBtn.setFocusPainted(false);
        placeOrderBtn.setPreferredSize(new Dimension(190, 36));
        placeOrderBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        footer.add(leftBtns, BorderLayout.WEST);
        footer.add(placeOrderBtn, BorderLayout.EAST);
        return footer;
    }

    private void configureListeners() {
        backBtn.addActionListener(e -> frame.showDashboard(currentUser));
        refreshBtn.addActionListener(e -> loadCheckoutData(true));
        placeOrderBtn.addActionListener(e -> handlePlaceOrder());
        paymentMethodBox.addActionListener(e -> {
            boolean online = OPTION_ONLINE_TEST.equals(paymentMethodBox.getSelectedItem());
            paymentNote.setText(online
                    ? "Online Test-Mode simulates instant payment capture ('paid') with reference TEST-ONL-<id>."
                    : "COD orders start as 'pending' and settle to 'paid' upon delivery.");
        });

        itemsTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                syncSelectedItemSummary();
            }
        });
        updateQtyBtn.addActionListener(e -> modifySelectedCartItem(false));
        removeItemBtn.addActionListener(e -> modifySelectedCartItem(true));
    }

    private CartItemView getSelectedCartItem() {
        int row = itemsTable.getSelectedRow();
        if (row < 0 || currentSummary == null || row >= currentSummary.items().size()) {
            return null;
        }
        return currentSummary.items().get(row);
    }

    private BigDecimal computeSelectedTax(BigDecimal itemSubtotal) {
        if (currentSummary == null || currentSummary.subtotal().compareTo(BigDecimal.ZERO) <= 0
                || currentSummary.taxAmount().compareTo(BigDecimal.ZERO) <= 0) {
            return CurrencyUtil.scale(BigDecimal.ZERO);
        }
        BigDecimal ratio = currentSummary.taxAmount().divide(currentSummary.subtotal(), 6, RoundingMode.HALF_UP);
        return CurrencyUtil.scale(itemSubtotal.multiply(ratio));
    }

    private void syncSelectedItemSummary() {
        CartItemView sel = getSelectedCartItem();
        if (sel == null) {
            updateQtyBtn.setEnabled(false);
            removeItemBtn.setEnabled(false);
            placeOrderBtn.setEnabled(false);
            editQtyModel.setMaximum(999);
            editQtyModel.setValue(1);
            selectedItemLabel.setText("Selected Item: None");
            subtotalValue.setText(CurrencyUtil.format(BigDecimal.ZERO) + " ");
            taxValue.setText(CurrencyUtil.format(BigDecimal.ZERO) + " ");
            grandTotalValue.setText(CurrencyUtil.format(BigDecimal.ZERO) + " ");
            return;
        }

        int maxAllowed = Math.max(1, sel.getAvailableStock());
        editQtyModel.setMaximum(maxAllowed);
        editQtyModel.setValue(Math.min(sel.getQuantity(), maxAllowed));
        updateQtyBtn.setEnabled(sel.getAvailableStock() > 0);
        removeItemBtn.setEnabled(true);

        BigDecimal itemSubtotal = CurrencyUtil.scale(sel.getLineTotal());
        BigDecimal itemTax = computeSelectedTax(itemSubtotal);
        BigDecimal itemGrandTotal = CurrencyUtil.scale(itemSubtotal.add(itemTax));

        selectedItemLabel.setText(sel.getProductName() + " (Qty: " + sel.getQuantity() + ")");
        subtotalValue.setText(CurrencyUtil.format(itemSubtotal) + " ");
        taxValue.setText(CurrencyUtil.format(itemTax) + " ");
        grandTotalValue.setText(CurrencyUtil.format(itemGrandTotal) + " ");

        boolean hasStockIssue = sel.getAvailableStock() <= 0 || sel.getQuantity() > sel.getAvailableStock();
        if (hasStockIssue) {
            showBanner("Selected item '" + sel.getProductName() + "' exceeds available stock (" + sel.getAvailableStock() + ").", true);
            placeOrderBtn.setEnabled(false);
        } else {
            hideBanner();
            placeOrderBtn.setEnabled(true);
        }
    }

    private void modifySelectedCartItem(boolean remove) {
        CartItemView item = getSelectedCartItem();
        if (item == null || currentUser == null) {
            JOptionPane.showMessageDialog(this, "Please select a cart item in the table first.");
            return;
        }

        int newQty = ((Number) editQtySpinner.getValue()).intValue();
        if (!remove && (newQty < 1 || newQty > item.getAvailableStock())) {
            JOptionPane.showMessageDialog(this,
                    "Please enter a quantity between 1 and " + item.getAvailableStock() + ".",
                    "Invalid Quantity", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String sql = remove
                ? "DELETE ci FROM cart_items ci JOIN cart c ON ci.cart_id = c.id WHERE c.user_id = ? AND ci.product_id = ?"
                : "UPDATE cart_items ci JOIN cart c ON ci.cart_id = c.id SET ci.quantity = ? WHERE c.user_id = ? AND ci.product_id = ?";

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (remove) {
                ps.setInt(1, currentUser.getId());
                ps.setInt(2, item.getProductId());
            } else {
                ps.setInt(1, newQty);
                ps.setInt(2, currentUser.getId());
                ps.setInt(3, item.getProductId());
            }
            ps.executeUpdate();
            loadCheckoutData(true);
        } catch (Exception ex) {
            showBanner("Failed to update cart item: " + ex.getMessage(), true);
        }
    }

    private String getSelectedPaymentCode() {
        return OPTION_ONLINE_TEST.equals(paymentMethodBox.getSelectedItem())
                ? OrderService.PAYMENT_ONLINE_TEST
                : OrderService.PAYMENT_COD;
    }

    public void setUser(User user) {
        this.currentUser = user;
        this.currentIdempotencyKey = orderService.generateIdempotencyKey();
        if (user != null) {
            customerBadge.setText("Customer: " + user.getFullName() + " (" + user.getEmail() + ") ");
        } else {
            customerBadge.setText("Not logged in ");
        }
        loadCheckoutData(false);
    }

    private void loadCheckoutData(boolean resetIdempotencyKey) {
        if (currentUser == null) {
            showBanner("Please log in with a customer account to view checkout.", true);
            placeOrderBtn.setEnabled(false);
            return;
        }
        if (resetIdempotencyKey) {
            currentIdempotencyKey = orderService.generateIdempotencyKey();
        }

        itemsModel.setRowCount(0);
        placeOrderBtn.setEnabled(false);
        refreshBtn.setEnabled(false);
        updateQtyBtn.setEnabled(false);
        removeItemBtn.setEnabled(false);
        hideBanner();
        itemCountLabel.setText("Loading cart from database...");

        final User userSnapshot = currentUser;
        new SwingWorker<OrderService.CheckoutSummary, Void>() {
            @Override
            protected OrderService.CheckoutSummary doInBackground() throws Exception {
                return orderService.getCheckoutSummary(userSnapshot);
            }

            @Override
            protected void done() {
                refreshBtn.setEnabled(true);
                try {
                    currentSummary = get();
                    renderSummary(currentSummary);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    currentSummary = null;
                    itemCountLabel.setText("Failed to load cart.");
                    syncSelectedItemSummary();
                    showBanner(cause.getMessage(), true);
                }
            }
        }.execute();
    }

    private void renderSummary(OrderService.CheckoutSummary summary) {
        itemsModel.setRowCount(0);
        List<CartItemView> items = summary.items();
        for (CartItemView item : items) {
            itemsModel.addRow(new Object[]{
                    item.getProductId(),
                    item.getSku() == null || item.getSku().isBlank() ? "-" : item.getSku(),
                    item.getProductName(),
                    CurrencyUtil.format(item.getUnitPrice()),
                    item.getQuantity(),
                    CurrencyUtil.format(item.getLineTotal()),
                    item.getAvailabilityStatus()
            });
        }

        if (summary.isEmpty()) {
            itemCountLabel.setText("0 item(s) in cart");
            showBanner("Your shopping cart is empty. Add products through the Product Catalogue before checking out.", true);
            syncSelectedItemSummary();
        } else {
            int totalQty = items.stream().mapToInt(CartItemView::getQuantity).sum();
            itemCountLabel.setText(items.size() + " item(s) in cart (" + totalQty + " units)");
            itemsTable.setRowSelectionInterval(0, 0);
            syncSelectedItemSummary();
        }
    }

    private void handlePlaceOrder() {
        CartItemView selectedItem = getSelectedCartItem();
        if (submitting || currentUser == null || selectedItem == null) {
            return;
        }

        String address = shippingAddressArea.getText().trim();
        String phone = contactPhoneField.getText().trim();
        String paymentMethod = getSelectedPaymentCode();
        String paymentLabel = String.valueOf(paymentMethodBox.getSelectedItem());

        OrderRequest request = new OrderRequest(
                currentUser.getId(), address, phone, paymentMethod, currentIdempotencyKey);

        try {
            orderService.validateAndNormalizeRequest(currentUser, request);
        } catch (OrderException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(),
                    "Validation Error", JOptionPane.WARNING_MESSAGE);
            return;
        }

        BigDecimal itemSubtotal = CurrencyUtil.scale(selectedItem.getLineTotal());
        BigDecimal itemTax = computeSelectedTax(itemSubtotal);
        BigDecimal payableAmount = CurrencyUtil.scale(itemSubtotal.add(itemTax));

        String confirmMessage = """
                Please confirm your selected item order:

                Customer: %s (%s)
                Item: %s (Qty: %d)
                Unit Price: %s
                Final Payable Amount: %s
                Shipping Address: %s
                Contact Phone: %s
                Payment Method: %s

                Click Yes to place this order now.
                """.formatted(
                currentUser.getFullName(),
                currentUser.getEmail(),
                selectedItem.getProductName(),
                selectedItem.getQuantity(),
                CurrencyUtil.format(selectedItem.getUnitPrice()),
                CurrencyUtil.format(payableAmount),
                address,
                phone,
                paymentLabel
        );

        int choice = JOptionPane.showConfirmDialog(
                this,
                confirmMessage,
                "Confirm Order Placement",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE
        );
        if (choice != JOptionPane.YES_OPTION) {
            return;
        }

        submitting = true;
        placeOrderBtn.setEnabled(false);
        placeOrderBtn.setText("Placing Order...");
        backBtn.setEnabled(false);
        refreshBtn.setEnabled(false);
        hideBanner();

        final User userSnapshot = currentUser;
        new SwingWorker<Order, Void>() {
            @Override
            protected Order doInBackground() throws Exception {
                return placeSingleSelectedItemOrder(userSnapshot, selectedItem, request, payableAmount);
            }

            @Override
            protected void done() {
                submitting = false;
                placeOrderBtn.setText("Place Order");
                backBtn.setEnabled(true);
                refreshBtn.setEnabled(true);

                try {
                    Order placed = get();
                    currentIdempotencyKey = orderService.generateIdempotencyKey();
                    shippingAddressArea.setText("");
                    contactPhoneField.setText("");

                    String msg = "Your order for " + selectedItem.getProductName() + " has been placed!\n\n"
                            + "Order ID: #" + placed.getId()
                            + "\nStatus: " + placed.getStatus()
                            + "\nPayment: " + placed.getPaymentMethod()
                            + " (" + placed.getPaymentStatus() + ")"
                            + "\nTotal Amount: " + CurrencyUtil.format(placed.getTotalAmount());

                    showBanner("Order #" + placed.getId() + " placed.", false);
                    JOptionPane.showMessageDialog(CheckoutPanel.this, msg, "Order Placed Successfully", JOptionPane.INFORMATION_MESSAGE);
                    frame.showOrderDetails(userSnapshot, placed.getId());
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    showBanner(cause.getMessage(), true);
                    JOptionPane.showMessageDialog(CheckoutPanel.this,
                            cause.getMessage(),
                            "Order Placement Failed",
                            JOptionPane.ERROR_MESSAGE);
                    loadCheckoutData(false);
                }
            }
        }.execute();
    }

    private Order placeSingleSelectedItemOrder(User user, CartItemView item, OrderRequest request, BigDecimal payableAmount) throws Exception {
        boolean isOnline = OrderService.PAYMENT_ONLINE_TEST.equalsIgnoreCase(request.getPaymentMethod());
        String orderStatus = isOnline ? "confirmed" : "pending";
        String paymentStatus = isOnline ? "paid" : "pending";

        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // 1. Lock product row & verify live stock
                int currentStock;
                BigDecimal unitPrice;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT stock_quantity, price FROM products WHERE id = ? FOR UPDATE")) {
                    ps.setInt(1, item.getProductId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new IllegalStateException("Selected product no longer exists.");

                        }
                        currentStock = rs.getInt("stock_quantity");
                        unitPrice = rs.getBigDecimal("price");
                    }
                }
                if (currentStock < item.getQuantity()) {
                    throw new IllegalStateException("Insufficient stock for " + item.getProductName()
                            + ". Available: " + currentStock + ", Requested: " + item.getQuantity());

                }

                // 2. Insert into `orders`
                int orderId;
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO orders (user_id, status, total_amount, shipping_address, contact_phone) VALUES (?, ?, ?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, user.getId());
                    ps.setString(2, orderStatus);
                    ps.setBigDecimal(3, payableAmount);
                    ps.setString(4, request.getShippingAddress());
                    ps.setString(5, request.getContactPhone());
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new SQLException("Failed to retrieve generated order ID.");
                        }
                        orderId = keys.getInt(1);
                    }
                }

                // 3. Insert only the selected item into `order_items`
                BigDecimal lineTotal = CurrencyUtil.scale(unitPrice.multiply(BigDecimal.valueOf(item.getQuantity())));
                String insertOrderItemSql =
                        "INSERT INTO order_items (order_id, product_id, product_name, quantity, unit_price, line_total) VALUES (?, ?, ?, ?, ?, ?)";

                try (PreparedStatement ps = conn.prepareStatement(insertOrderItemSql)) {
                    ps.setInt(1, orderId);
                    ps.setInt(2, item.getProductId());
                    ps.setString(3, item.getProductName());
                    ps.setInt(4, item.getQuantity());
                    ps.setBigDecimal(5, unitPrice);
                    ps.setBigDecimal(6, lineTotal);
                    ps.executeUpdate();
                }



                // 4. Deduct stock from `products`
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE products SET stock_quantity = stock_quantity - ? WHERE id = ?")) {
                    ps.setInt(1, item.getQuantity());
                    ps.setInt(2, item.getProductId());
                    ps.executeUpdate();
                }

                // 5. Log inventory sale transaction (best-effort if table exists)
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO inventory_transactions (product_id, transaction_type, quantity_change, reference_id, notes) VALUES (?, 'sale', ?, ?, ?)")) {
                    ps.setInt(1, item.getProductId());
                    ps.setInt(2, -item.getQuantity());
                    ps.setInt(3, orderId);
                    ps.setString(4, "Order #" + orderId + " placement");
                    ps.executeUpdate();
                } catch (SQLException ignored) {
                }

                // 6. Insert payment record into `payments`
                String txRef = (isOnline ? "TEST-ONL-" : "COD-ORD-") + orderId;
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO payments (order_id, payment_method, payment_status, amount, transaction_reference) VALUES (?, ?, ?, ?, ?)")) {
                    ps.setInt(1, orderId);
                    ps.setString(2, isOnline ? "ONLINE" : "COD");
                    ps.setString(3, paymentStatus);
                    ps.setBigDecimal(4, payableAmount);
                    ps.setString(5, txRef);
                    ps.executeUpdate();
                }

                // 7. Remove ONLY this purchased item from `cart_items` (keep remaining items in cart)
                try (PreparedStatement ps = conn.prepareStatement(
                        "DELETE ci FROM cart_items ci JOIN cart c ON ci.cart_id = c.id WHERE c.user_id = ? AND ci.product_id = ?")) {
                    ps.setInt(1, user.getId());
                    ps.setInt(2, item.getProductId());
                    ps.executeUpdate();
                }

                conn.commit();
                return orderService.getOrderDetails(user, orderId);

            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    private void showBanner(String message, boolean error) {
        statusBanner.setText("<html>" + escapeHtml(message) + "</html>");
        if (error) {
            bannerWrapper.setBackground(DANGER_BG);
            bannerWrapper.setBorder(new CompoundBorder(
                    new LineBorder(new Color(254, 202, 202), 1),
                    new EmptyBorder(8, 12, 8, 12)));
            statusBanner.setForeground(DANGER_TEXT);
        } else {
            bannerWrapper.setBackground(new Color(236, 253, 245));
            bannerWrapper.setBorder(new CompoundBorder(
                    new LineBorder(new Color(167, 243, 208), 1),
                    new EmptyBorder(8, 12, 8, 12)));
            statusBanner.setForeground(SUCCESS_TEXT);
        }
        bannerWrapper.setVisible(true);
        revalidate();
        repaint();
    }

    private void hideBanner() {
        bannerWrapper.setVisible(false);
        revalidate();
        repaint();
    }

    private JPanel createCardPanel(String title) {
        JPanel card = new JPanel();
        card.setBackground(SURFACE);
        TitledBorder tb = BorderFactory.createTitledBorder(
                new LineBorder(BORDER_COLOR, 1),
                " " + title + " ",
                TitledBorder.LEFT,
                TitledBorder.TOP,
                new Font("SansSerif", Font.BOLD, 12),
                TEXT_DARK
        );
        card.setBorder(new CompoundBorder(tb, new EmptyBorder(8, 10, 10, 10)));
        return card;
    }

    private JLabel makeFieldLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(new Font("SansSerif", Font.BOLD, 12));
        label.setForeground(TEXT_DARK);
        return label;
    }

    private DefaultTableCellRenderer paddedRenderer(int alignment, int leftPad, int rightPad) {
        return new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value,
                                                           boolean isSelected, boolean hasFocus,
                                                           int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                setHorizontalAlignment(alignment);
                setBorder(new EmptyBorder(0, leftPad, 0, rightPad));
                return this;
            }
        };
    }

    private String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\n", "<br>");
    }
}
