package com.shop.ui;

import com.shop.model.Order;
import com.shop.model.OrderItem;
import com.shop.model.User;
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
import java.text.SimpleDateFormat;

public class OrderDetailsPanel extends JPanel {

    private static final Color PRIMARY = new Color(14, 116, 144);
    private static final Color DANGER = new Color(185, 28, 28);
    private static final Color TEXT_DARK = new Color(15, 23, 42);
    private static final Color TEXT_MUTED = new Color(100, 116, 139);
    private static final Color CANVAS = new Color(244, 246, 250);
    private static final Color SURFACE = Color.WHITE;
    private static final Color BORDER_COLOR = new Color(203, 213, 225);

    private final MainFrame frame;
    private final OrderService orderService;

    private User currentUser;
    private int currentOrderId;
    private Order loadedOrder;

    private final JLabel headingLabel = new JLabel("Order Details");
    private final JLabel statusBadgeLabel = new JLabel(" ");

    private final JLabel orderIdValue = new JLabel("-");
    private final JLabel orderDateValue = new JLabel("-");
    private final JLabel customerNameValue = new JLabel("-");
    private final JLabel customerEmailValue = new JLabel("-");
    private final JLabel orderStatusValue = new JLabel("-");
    private final JLabel paymentMethodValue = new JLabel("-");
    private final JLabel paymentStatusValue = new JLabel("-");
    private final JLabel txRefValue = new JLabel("-");
    private final JLabel phoneValue = new JLabel("-");
    private final JTextArea addressValue = new JTextArea(2, 30);

    private final DefaultTableModel itemsModel = new DefaultTableModel(
            new String[]{"Product ID", "Product Name", "Unit Price", "Quantity", "Line Total"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable itemsTable = new JTable(itemsModel);

    private final JLabel subtotalValue = new JLabel("₹0.00", SwingConstants.RIGHT);
    private final JLabel taxValue = new JLabel("₹0.00", SwingConstants.RIGHT);
    private final JLabel totalValue = new JLabel("₹0.00", SwingConstants.RIGHT);

    private final JButton backToHistoryBtn = new JButton("Back to Order History");
    private final JButton refreshBtn = new JButton("Refresh");
    private final JButton cancelOrderBtn = new JButton("Cancel Order");
    private final JButton dashboardBtn = new JButton("Dashboard");

    public OrderDetailsPanel(MainFrame frame) {
        this(frame, new OrderService());
    }

    public OrderDetailsPanel(MainFrame frame, OrderService orderService) {
        this.frame = frame;
        this.orderService = orderService;

        setLayout(new BorderLayout(12, 12));
        setBackground(CANVAS);
        setBorder(new EmptyBorder(16, 18, 16, 18));

        add(buildHeader(), BorderLayout.NORTH);
        add(buildCenter(), BorderLayout.CENTER);
        add(buildFooter(), BorderLayout.SOUTH);

        backToHistoryBtn.addActionListener(e -> frame.showOrderHistory(currentUser));
        dashboardBtn.addActionListener(e -> frame.showDashboard(currentUser));
        refreshBtn.addActionListener(e -> loadOrderDetails());
        cancelOrderBtn.addActionListener(e -> handleCancelOrder());
    }

    private JPanel buildHeader() {
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setOpaque(false);

        headingLabel.setFont(new Font("SansSerif", Font.BOLD, 22));
        headingLabel.setForeground(TEXT_DARK);

        statusBadgeLabel.setFont(new Font("SansSerif", Font.BOLD, 13));
        statusBadgeLabel.setForeground(PRIMARY);
        statusBadgeLabel.setBorder(new EmptyBorder(0, 0, 0, 10));

        header.add(headingLabel, BorderLayout.CENTER);
        header.add(statusBadgeLabel, BorderLayout.EAST);
        return header;
    }

    private JComponent buildCenter() {
        JPanel center = new JPanel(new BorderLayout(0, 12));
        center.setOpaque(false);

        JPanel infoCard = createCardPanel("Order & Customer Information");
        infoCard.setLayout(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 6, 4, 14);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;

        addGridPair(infoCard, g, 0, 0, "Order ID:", orderIdValue);
        addGridPair(infoCard, g, 2, 0, "Order Date & Time:", orderDateValue);
        addGridPair(infoCard, g, 0, 1, "Customer Name:", customerNameValue);
        addGridPair(infoCard, g, 2, 1, "Customer Email:", customerEmailValue);
        addGridPair(infoCard, g, 0, 2, "Order Status:", orderStatusValue);
        addGridPair(infoCard, g, 2, 2, "Payment Method:", paymentMethodValue);
        addGridPair(infoCard, g, 0, 3, "Payment Status:", paymentStatusValue);
        addGridPair(infoCard, g, 2, 3, "Payment Reference:", txRefValue);
        addGridPair(infoCard, g, 0, 4, "Contact Phone:", phoneValue);

        JLabel addrKey = new JLabel("Shipping Address:");
        addrKey.setFont(new Font("SansSerif", Font.BOLD, 12));
        addrKey.setForeground(TEXT_MUTED);
        g.gridx = 2; g.gridy = 4; g.weightx = 0.0; g.gridwidth = 1;
        infoCard.add(addrKey, g);

        addressValue.setLineWrap(true);
        addressValue.setWrapStyleWord(true);
        addressValue.setEditable(false);
        addressValue.setOpaque(false);
        addressValue.setFocusable(false);
        addressValue.setFont(new Font("SansSerif", Font.PLAIN, 12));
        addressValue.setForeground(TEXT_DARK);
        addressValue.setBorder(null);
        g.gridx = 3; g.gridy = 4; g.weightx = 1.0; g.gridwidth = 1;
        infoCard.add(addressValue, g);

        JPanel tableCard = createCardPanel("Ordered Products");
        tableCard.setLayout(new BorderLayout());
        itemsTable.setRowHeight(26);
        itemsTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        itemsTable.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 12));
        itemsTable.getColumnModel().getColumn(0).setPreferredWidth(85);
        itemsTable.getColumnModel().getColumn(1).setPreferredWidth(280);
        itemsTable.getColumnModel().getColumn(2).setPreferredWidth(115);
        itemsTable.getColumnModel().getColumn(3).setPreferredWidth(80);
        itemsTable.getColumnModel().getColumn(4).setPreferredWidth(120);

        DefaultTableCellRenderer leftRenderer = paddedRenderer(SwingConstants.LEFT, 10, 8);
        DefaultTableCellRenderer rightRenderer = paddedRenderer(SwingConstants.RIGHT, 6, 14);
        DefaultTableCellRenderer centerRenderer = paddedRenderer(SwingConstants.CENTER, 4, 4);

        itemsTable.getColumnModel().getColumn(0).setCellRenderer(centerRenderer);
        itemsTable.getColumnModel().getColumn(1).setCellRenderer(leftRenderer);
        itemsTable.getColumnModel().getColumn(2).setCellRenderer(rightRenderer);
        itemsTable.getColumnModel().getColumn(3).setCellRenderer(centerRenderer);
        itemsTable.getColumnModel().getColumn(4).setCellRenderer(rightRenderer);

        JScrollPane scroll = new JScrollPane(itemsTable);
        scroll.setBorder(new LineBorder(BORDER_COLOR, 1));
        tableCard.add(scroll, BorderLayout.CENTER);

        JPanel summaryWrap = new JPanel(new BorderLayout());
        summaryWrap.setOpaque(false);

        JLabel invoiceHint = new JLabel("Invoice data ready for PDF invoice generation (order_items snapshot preserved).");
        invoiceHint.setFont(new Font("SansSerif", Font.ITALIC, 11));
        invoiceHint.setForeground(TEXT_MUTED);

        JPanel summaryCard = createCardPanel("Order Summary");
        summaryCard.setLayout(new GridLayout(3, 2, 12, 8));
        summaryCard.setPreferredSize(new Dimension(380, 114));

        JLabel subLbl = new JLabel("Product Subtotal:");
        JLabel taxLbl = new JLabel("Applicable Tax:");
        JLabel totLbl = new JLabel("Final Order Amount:");
        subLbl.setFont(new Font("SansSerif", Font.PLAIN, 13));
        taxLbl.setFont(new Font("SansSerif", Font.PLAIN, 13));
        totLbl.setFont(new Font("SansSerif", Font.BOLD, 14));
        subtotalValue.setFont(new Font("SansSerif", Font.PLAIN, 13));
        taxValue.setFont(new Font("SansSerif", Font.PLAIN, 13));
        totalValue.setFont(new Font("SansSerif", Font.BOLD, 15));
        totalValue.setForeground(PRIMARY);
        subtotalValue.setBorder(new EmptyBorder(0, 0, 0, 12));
        taxValue.setBorder(new EmptyBorder(0, 0, 0, 12));
        totalValue.setBorder(new EmptyBorder(0, 0, 0, 12));

        summaryCard.add(subLbl);
        summaryCard.add(subtotalValue);
        summaryCard.add(taxLbl);
        summaryCard.add(taxValue);
        summaryCard.add(totLbl);
        summaryCard.add(totalValue);

        summaryWrap.add(invoiceHint, BorderLayout.WEST);
        summaryWrap.add(summaryCard, BorderLayout.EAST);

        center.add(infoCard, BorderLayout.NORTH);
        center.add(tableCard, BorderLayout.CENTER);
        center.add(summaryWrap, BorderLayout.SOUTH);
        return center;
    }

    private JPanel buildFooter() {
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);

        backToHistoryBtn.setFocusPainted(false);
        refreshBtn.setFocusPainted(false);
        dashboardBtn.setFocusPainted(false);

        cancelOrderBtn.setFocusPainted(false);
        cancelOrderBtn.setBackground(DANGER);
        cancelOrderBtn.setForeground(Color.WHITE);
        cancelOrderBtn.setOpaque(true);
        cancelOrderBtn.setBorderPainted(false);
        cancelOrderBtn.setFont(new Font("SansSerif", Font.BOLD, 12));
        cancelOrderBtn.setEnabled(false);

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        left.add(backToHistoryBtn);
        left.add(refreshBtn);
        left.add(cancelOrderBtn);

        footer.add(left, BorderLayout.WEST);
        footer.add(dashboardBtn, BorderLayout.EAST);
        return footer;
    }

    public void loadOrder(User user, int orderId) {
        this.currentUser = user;
        this.currentOrderId = orderId;
        loadOrderDetails();
    }

    private void loadOrderDetails() {
        if (currentUser == null || currentOrderId <= 0) {
            return;
        }
        headingLabel.setText("Order Details - #" + currentOrderId);
        statusBadgeLabel.setText("Loading...");
        refreshBtn.setEnabled(false);
        cancelOrderBtn.setEnabled(false);

        final User userSnapshot = currentUser;
        final int orderIdSnapshot = currentOrderId;

        new SwingWorker<Order, Void>() {
            @Override
            protected Order doInBackground() throws Exception {
                return orderService.getOrderDetails(userSnapshot, orderIdSnapshot);
            }

            @Override
            protected void done() {
                refreshBtn.setEnabled(true);
                try {
                    renderOrder(get());
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    statusBadgeLabel.setText("Unavailable");
                    itemsModel.setRowCount(0);
                    JOptionPane.showMessageDialog(
                            OrderDetailsPanel.this,
                            cause.getMessage(),
                            "Unable to Load Order",
                            JOptionPane.ERROR_MESSAGE
                    );
                    frame.showOrderHistory(userSnapshot);
                }
            }
        }.execute();
    }

    private void handleCancelOrder() {
        if (currentUser == null || loadedOrder == null || !orderService.canCancelOrder(loadedOrder)) {
            return;
        }
        String reason = JOptionPane.showInputDialog(
                this,
                "Are you sure you want to cancel Order #" + loadedOrder.getId()
                        + "?\nProduct stock will be restored automatically.\n\nOptional cancellation reason:",
                "Confirm Order Cancellation",
                JOptionPane.WARNING_MESSAGE
        );
        if (reason == null) {
            return;
        }

        cancelOrderBtn.setEnabled(false);
        refreshBtn.setEnabled(false);
        statusBadgeLabel.setText("Cancelling...");

        final User userSnapshot = currentUser;
        final int orderIdSnapshot = loadedOrder.getId();

        new SwingWorker<Order, Void>() {
            @Override
            protected Order doInBackground() throws Exception {
                return orderService.cancelOrder(userSnapshot, orderIdSnapshot, reason);
            }

            @Override
            protected void done() {
                refreshBtn.setEnabled(true);
                try {
                    Order cancelled = get();
                    renderOrder(cancelled);
                    JOptionPane.showMessageDialog(
                            OrderDetailsPanel.this,
                            "Order #" + cancelled.getId() + " has been cancelled and product stock has been restored.",
                            "Order Cancelled",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(
                            OrderDetailsPanel.this,
                            cause.getMessage(),
                            "Cancellation Failed",
                            JOptionPane.ERROR_MESSAGE
                    );
                    loadOrderDetails();
                }
            }
        }.execute();
    }

    private void renderOrder(Order order) {
        this.loadedOrder = order;
        SimpleDateFormat sdf = new SimpleDateFormat("dd MMM yyyy, hh:mm a");
        String statusText = capitalize(order.getStatus());

        headingLabel.setText("Order Details - #" + order.getId());
        statusBadgeLabel.setText("Status: " + statusText + " ");
        statusBadgeLabel.setForeground("cancelled".equalsIgnoreCase(order.getStatus()) ? DANGER : PRIMARY);

        boolean cancellable = orderService.canCancelOrder(order);
        cancelOrderBtn.setEnabled(cancellable);

        orderIdValue.setText("#" + order.getId() + " ");
        orderDateValue.setText((order.getCreatedAt() == null ? "-" : sdf.format(order.getCreatedAt())) + " ");
        customerNameValue.setText(nonEmpty(order.getCustomerName()) + " ");
        customerEmailValue.setText(nonEmpty(order.getCustomerEmail()) + " ");
        orderStatusValue.setText(statusText + " ");
        paymentMethodValue.setText(nonEmpty(order.getPaymentMethod()) + " ");
        paymentStatusValue.setText(capitalize(order.getPaymentStatus()) + " ");
        txRefValue.setText(nonEmpty(order.getTransactionReference()) + " ");
        phoneValue.setText(nonEmpty(order.getContactPhone()) + " ");
        addressValue.setText(nonEmpty(order.getShippingAddress()));

        itemsModel.setRowCount(0);
        for (OrderItem item : order.getItems()) {
            itemsModel.addRow(new Object[]{
                    item.getProductId() == null ? "-" : item.getProductId(),
                    item.getProductName(),
                    CurrencyUtil.format(item.getUnitPrice()),
                    item.getQuantity(),
                    CurrencyUtil.format(item.getLineTotal())
            });
        }

        BigDecimal subtotal = order.getItemsSubtotal();
        BigDecimal tax = CurrencyUtil.scale(order.getTotalAmount().subtract(subtotal));
        if (tax.signum() < 0) {
            tax = CurrencyUtil.scale(BigDecimal.ZERO);
        }

        subtotalValue.setText(CurrencyUtil.format(subtotal) + " ");
        taxValue.setText(CurrencyUtil.format(tax) + " ");
        totalValue.setText(CurrencyUtil.format(order.getTotalAmount()) + " ");
    }

    private void addGridPair(JPanel panel, GridBagConstraints g, int col, int row,
                             String labelText, JLabel valueLabel) {
        JLabel key = new JLabel(labelText);
        key.setFont(new Font("SansSerif", Font.BOLD, 12));
        key.setForeground(TEXT_MUTED);
        valueLabel.setFont(new Font("SansSerif", Font.PLAIN, 12));
        valueLabel.setForeground(TEXT_DARK);
        valueLabel.setBorder(new EmptyBorder(0, 0, 0, 12));

        g.gridx = col;
        g.gridy = row;
        g.weightx = 0.0;
        g.gridwidth = 1;
        panel.add(key, g);

        g.gridx = col + 1;
        g.weightx = 1.0;
        panel.add(valueLabel, g);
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

    private String nonEmpty(String s) {
        return (s == null || s.isBlank()) ? "-" : s;
    }

    private String capitalize(String value) {
        if (value == null || value.isBlank()) return "-";
        return value.substring(0, 1).toUpperCase() + value.substring(1).toLowerCase();
    }
}

