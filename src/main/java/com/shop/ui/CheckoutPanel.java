package com.shop.ui;

import com.shop.model.CartItemView;
import com.shop.model.OrderRequest;
import com.shop.model.User;
import com.shop.service.OrderException;
import com.shop.service.OrderPlacementResult;
import com.shop.service.OrderService;
import com.shop.util.CurrencyUtil;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.math.BigDecimal;
import java.util.List;

/**
 * Checkout Form panel (triggers transactional order placement in OrderService).
 * Reads real cart items via OrderService -> CartReadRepository
 * without duplicating or modifying the Shopping Cart module.
 */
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
    private final JComboBox<String> paymentMethodBox = new JComboBox<>(new String[]{"Cash on Delivery (COD)"});

    private final JLabel subtotalValue = new JLabel("₹0.00", SwingConstants.RIGHT);
    private final JLabel taxValue = new JLabel("₹0.00", SwingConstants.RIGHT);
    private final JLabel grandTotalValue = new JLabel("₹0.00", SwingConstants.RIGHT);
    private final JLabel itemCountLabel = new JLabel("0 item(s)");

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

        JLabel subtitle = new JLabel("Review your shopping cart, enter delivery details, and confirm Cash on Delivery. ");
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

        // Left: Cart Items Table
        JPanel itemsCard = createCardPanel("Selected Cart Items");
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

        JPanel countBar = new JPanel(new BorderLayout());
        countBar.setOpaque(false);
        itemCountLabel.setFont(new Font("SansSerif", Font.PLAIN, 12));
        itemCountLabel.setForeground(TEXT_MUTED);
        itemCountLabel.setBorder(new EmptyBorder(2, 2, 0, 14));
        countBar.add(itemCountLabel, BorderLayout.CENTER);
        itemsCard.add(countBar, BorderLayout.SOUTH);

        // Right: Delivery, Payment, Order Summary
        JPanel rightCol = new JPanel();
        rightCol.setLayout(new BoxLayout(rightCol, BoxLayout.Y_AXIS));
        rightCol.setOpaque(false);
        rightCol.setPreferredSize(new Dimension(340, 420));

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

        JTextArea paymentNote = new JTextArea(
                "Payment status is saved as pending for payment tracking and settlement.");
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

        JPanel summaryCard = createCardPanel("Order Summary");
        summaryCard.setLayout(new GridLayout(3, 2, 8, 8));

        JLabel subLbl = new JLabel("Cart Subtotal:");
        JLabel taxLbl = new JLabel("Applicable Tax:");
        JLabel totalLbl = new JLabel("Grand Total:");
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

        summaryCard.add(subLbl);
        summaryCard.add(subtotalValue);
        summaryCard.add(taxLbl);
        summaryCard.add(taxValue);
        summaryCard.add(totalLbl);
        summaryCard.add(grandTotalValue);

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
        placeOrderBtn.setPreferredSize(new Dimension(170, 36));
        placeOrderBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        footer.add(leftBtns, BorderLayout.WEST);
        footer.add(placeOrderBtn, BorderLayout.EAST);
        return footer;
    }

    private void configureListeners() {
        backBtn.addActionListener(e -> frame.showDashboard(currentUser));
        refreshBtn.addActionListener(e -> loadCheckoutData(true));
        placeOrderBtn.addActionListener(e -> handlePlaceOrder());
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
                    subtotalValue.setText(CurrencyUtil.format(BigDecimal.ZERO));
                    taxValue.setText(CurrencyUtil.format(BigDecimal.ZERO));
                    grandTotalValue.setText(CurrencyUtil.format(BigDecimal.ZERO));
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

        subtotalValue.setText(CurrencyUtil.format(summary.subtotal()) + " ");
        taxValue.setText(CurrencyUtil.format(summary.taxAmount()) + " ");
        grandTotalValue.setText(CurrencyUtil.format(summary.grandTotal()) + " ");

        if (summary.isEmpty()) {
            itemCountLabel.setText("0 item(s) - Cart is empty ");
            showBanner("Your shopping cart is empty. Add products through the Shopping Cart module before checking out.", true);
            placeOrderBtn.setEnabled(false);
        } else if (summary.hasStockIssues()) {
            itemCountLabel.setText(items.size() + " product(s) - Stock validation issues found ");
            showBanner("Stock issue(s): " + String.join(" | ", summary.stockIssues()), true);
            placeOrderBtn.setEnabled(false);
        } else {
            int totalQty = items.stream().mapToInt(CartItemView::getQuantity).sum();
            itemCountLabel.setText(items.size() + " product(s), " + totalQty + " total unit(s) ready for checkout ");
            hideBanner();
            placeOrderBtn.setEnabled(true);
        }
    }

    private void handlePlaceOrder() {
        if (submitting || currentUser == null || currentSummary == null || currentSummary.isEmpty()) {
            return;
        }

        String address = shippingAddressArea.getText().trim();
        String phone = contactPhoneField.getText().trim();
        String paymentMethod = "COD";

        OrderRequest request = new OrderRequest(
                currentUser.getId(), address, phone, paymentMethod, currentIdempotencyKey);

        try {
            orderService.validateAndNormalizeRequest(currentUser, request);
        } catch (OrderException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(),
                    "Validation Error", JOptionPane.WARNING_MESSAGE);
            return;
        }

        // Pre-submission order confirmation summary
        String confirmMessage = """
                Please confirm your order details:

                Customer: %s (%s)
                Shipping Address: %s
                Contact Phone: %s
                Payment Method: Cash on Delivery (COD)
                Products: %d line item(s)
                Final Payable Amount: %s

                Click Yes to place this order now.
                """.formatted(
                currentUser.getFullName(),
                currentUser.getEmail(),
                address,
                phone,
                currentSummary.items().size(),
                CurrencyUtil.format(currentSummary.grandTotal())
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
        new SwingWorker<OrderPlacementResult, Void>() {
            @Override
            protected OrderPlacementResult doInBackground() throws Exception {
                return orderService.placeOrder(userSnapshot, request);
            }

            @Override
            protected void done() {
                submitting = false;
                placeOrderBtn.setText("Place Order");
                backBtn.setEnabled(true);
                refreshBtn.setEnabled(true);

                try {
                    OrderPlacementResult result = get();
                    // Rotate key for the next future checkout session
                    currentIdempotencyKey = orderService.generateIdempotencyKey();
                    shippingAddressArea.setText("");
                    contactPhoneField.setText("");

                    String heading = result.duplicate()
                            ? "Order Already Submitted"
                            : "Order Placed Successfully";
                    String msg = (result.duplicate()
                            ? "This order submission was already processed.\n\n"
                            : "Your order has been placed and stock updated atomically.\n\n")
                            + "Order ID: #" + result.order().getId()
                            + "\nStatus: " + result.order().getStatus()
                            + "\nPayment: " + result.order().getPaymentMethod()
                            + " (" + result.order().getPaymentStatus() + ")"
                            + "\nTotal Amount: " + CurrencyUtil.format(result.order().getTotalAmount());

                    showBanner("Order #" + result.order().getId() + " confirmed.", false);
                    JOptionPane.showMessageDialog(CheckoutPanel.this, msg, heading, JOptionPane.INFORMATION_MESSAGE);
                    frame.showOrderDetails(userSnapshot, result.order().getId());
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
