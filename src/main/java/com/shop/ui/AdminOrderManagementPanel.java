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
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * Member 2 Admin Order Status & Payment Management Screen.
 * Supports:
 *  - Filtering and inspecting all customer orders
 *  - Sequential status advancement: pending -> confirmed -> shipped -> delivered
 *  - Admin order cancellation with atomic stock restoration
 *  - COD / Test-Mode payment state tracking (pending, paid, failed, refunded)
 */
public class AdminOrderManagementPanel extends JPanel {

    private static final Color PRIMARY = new Color(14, 116, 144);
    private static final Color DANGER = new Color(185, 28, 28);
    private static final Color SUCCESS = new Color(5, 150, 105);
    private static final Color TEXT_DARK = new Color(15, 23, 42);
    private static final Color TEXT_MUTED = new Color(100, 116, 139);
    private static final Color CANVAS = new Color(244, 246, 250);
    private static final Color SURFACE = Color.WHITE;
    private static final Color BORDER_COLOR = new Color(203, 213, 225);

    private final MainFrame frame;
    private final OrderService orderService;

    private User adminUser;
    private List<Order> loadedOrders = new ArrayList<>();
    private Order selectedOrderDetails;

    private final JComboBox<String> statusFilterBox = new JComboBox<>(
            new String[]{"ALL", "pending", "confirmed", "shipped", "delivered", "cancelled"});
    private final JLabel statusSummaryLabel = new JLabel(" ");

    private final DefaultTableModel ordersModel = new DefaultTableModel(
            new String[]{"Order #", "Customer", "Date", "Total", "Order Status", "Payment", "Pay Status", "Ref"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable ordersTable = new JTable(ordersModel);

    private final DefaultTableModel itemsModel = new DefaultTableModel(
            new String[]{"Prod ID", "Product Name", "Unit Price", "Qty", "Line Total"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable itemsTable = new JTable(itemsModel);

    private final JLabel detailHeaderLabel = new JLabel("Select an order above to manage status or payment");
    private final JLabel detailAddressLabel = new JLabel("Address: -");
    private final JButton advanceStatusBtn = new JButton("Advance Status");
    private final JButton cancelOrderBtn = new JButton("Cancel Order & Restore Stock");
    private final JComboBox<String> paymentStatusBox = new JComboBox<>(
            new String[]{"pending", "paid", "failed", "refunded"});
    private final JButton updatePaymentBtn = new JButton("Update Payment State");

    private final JButton refreshBtn = new JButton("Refresh");
    private final JButton backBtn = new JButton("Back to Dashboard");

    public AdminOrderManagementPanel(MainFrame frame) {
        this(frame, new OrderService());
    }

    public AdminOrderManagementPanel(MainFrame frame, OrderService orderService) {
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
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setOpaque(false);

        JPanel left = new JPanel();
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        left.setOpaque(false);

        JLabel title = new JLabel("Admin Order & Payment Management");
        title.setFont(new Font("SansSerif", Font.BOLD, 22));
        title.setForeground(TEXT_DARK);

        JLabel subtitle = new JLabel("Manage order workflow (Pending -> Confirmed -> Shipped -> Delivered), cancellations, and COD / Test-Mode payments.");
        subtitle.setFont(new Font("SansSerif", Font.PLAIN, 12));
        subtitle.setForeground(TEXT_MUTED);

        left.add(title);
        left.add(Box.createVerticalStrut(2));
        left.add(subtitle);

        JPanel filterPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        filterPanel.setOpaque(false);
        JLabel filterLbl = new JLabel("Filter Status:");
        filterLbl.setFont(new Font("SansSerif", Font.BOLD, 12));
        filterPanel.add(filterLbl);
        filterPanel.add(statusFilterBox);

        header.add(left, BorderLayout.CENTER);
        header.add(filterPanel, BorderLayout.EAST);
        return header;
    }

    private JComponent buildCenter() {
        JPanel main = new JPanel(new BorderLayout(0, 12));
        main.setOpaque(false);

        JPanel ordersCard = createCardPanel("All Customer Orders");
        ordersCard.setLayout(new BorderLayout(0, 6));

        ordersTable.setRowHeight(26);
        ordersTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        ordersTable.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 12));
        ordersTable.getColumnModel().getColumn(0).setPreferredWidth(65);
        ordersTable.getColumnModel().getColumn(1).setPreferredWidth(150);
        ordersTable.getColumnModel().getColumn(2).setPreferredWidth(135);
        ordersTable.getColumnModel().getColumn(3).setPreferredWidth(95);
        ordersTable.getColumnModel().getColumn(4).setPreferredWidth(95);
        ordersTable.getColumnModel().getColumn(5).setPreferredWidth(75);
        ordersTable.getColumnModel().getColumn(6).setPreferredWidth(85);
        ordersTable.getColumnModel().getColumn(7).setPreferredWidth(140);

        DefaultTableCellRenderer centerR = paddedRenderer(SwingConstants.CENTER, 4, 4);
        DefaultTableCellRenderer leftR = paddedRenderer(SwingConstants.LEFT, 8, 8);
        DefaultTableCellRenderer rightR = paddedRenderer(SwingConstants.RIGHT, 6, 10);

        ordersTable.getColumnModel().getColumn(0).setCellRenderer(centerR);
        ordersTable.getColumnModel().getColumn(1).setCellRenderer(leftR);
        ordersTable.getColumnModel().getColumn(2).setCellRenderer(centerR);
        ordersTable.getColumnModel().getColumn(3).setCellRenderer(rightR);
        ordersTable.getColumnModel().getColumn(4).setCellRenderer(centerR);
        ordersTable.getColumnModel().getColumn(5).setCellRenderer(centerR);
        ordersTable.getColumnModel().getColumn(6).setCellRenderer(centerR);
        ordersTable.getColumnModel().getColumn(7).setCellRenderer(leftR);

        JScrollPane orderScroll = new JScrollPane(ordersTable);
        orderScroll.setBorder(new LineBorder(BORDER_COLOR, 1));
        ordersCard.add(orderScroll, BorderLayout.CENTER);

        statusSummaryLabel.setFont(new Font("SansSerif", Font.PLAIN, 12));
        statusSummaryLabel.setForeground(TEXT_MUTED);
        ordersCard.add(statusSummaryLabel, BorderLayout.SOUTH);

        JPanel bottomSplit = new JPanel(new BorderLayout(12, 0));
        bottomSplit.setOpaque(false);
        bottomSplit.setPreferredSize(new Dimension(960, 225));

        JPanel itemsCard = createCardPanel("Selected Order Line Items");
        itemsCard.setLayout(new BorderLayout(0, 4));
        itemsTable.setRowHeight(24);
        itemsTable.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 11));
        JScrollPane itemsScroll = new JScrollPane(itemsTable);
        itemsScroll.setBorder(new LineBorder(BORDER_COLOR, 1));
        itemsCard.add(itemsScroll, BorderLayout.CENTER);

        detailAddressLabel.setFont(new Font("SansSerif", Font.PLAIN, 11));
        detailAddressLabel.setForeground(TEXT_MUTED);
        itemsCard.add(detailAddressLabel, BorderLayout.SOUTH);

        JPanel actionsCard = createCardPanel("Order Lifecycle & Payment Actions");
        actionsCard.setLayout(new GridBagLayout());
        actionsCard.setPreferredSize(new Dimension(370, 225));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 6, 5, 6);
        g.gridx = 0;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.weightx = 1.0;

        detailHeaderLabel.setFont(new Font("SansSerif", Font.BOLD, 12));
        detailHeaderLabel.setForeground(TEXT_DARK);
        g.gridy = 0;
        actionsCard.add(detailHeaderLabel, g);

        advanceStatusBtn.setBackground(PRIMARY);
        advanceStatusBtn.setForeground(Color.WHITE);
        advanceStatusBtn.setOpaque(true);
        advanceStatusBtn.setBorderPainted(false);
        advanceStatusBtn.setFont(new Font("SansSerif", Font.BOLD, 12));
        advanceStatusBtn.setFocusPainted(false);
        advanceStatusBtn.setEnabled(false);
        g.gridy = 1;
        actionsCard.add(advanceStatusBtn, g);

        cancelOrderBtn.setBackground(DANGER);
        cancelOrderBtn.setForeground(Color.WHITE);
        cancelOrderBtn.setOpaque(true);
        cancelOrderBtn.setBorderPainted(false);
        cancelOrderBtn.setFont(new Font("SansSerif", Font.BOLD, 12));
        cancelOrderBtn.setFocusPainted(false);
        cancelOrderBtn.setEnabled(false);
        g.gridy = 2;
        actionsCard.add(cancelOrderBtn, g);

        JPanel payRow = new JPanel(new BorderLayout(8, 0));
        payRow.setOpaque(false);
        JLabel payLbl = new JLabel("Payment State:");
        payLbl.setFont(new Font("SansSerif", Font.BOLD, 12));
        payRow.add(payLbl, BorderLayout.WEST);
        payRow.add(paymentStatusBox, BorderLayout.CENTER);
        g.gridy = 3;
        actionsCard.add(payRow, g);

        updatePaymentBtn.setBackground(SUCCESS);
        updatePaymentBtn.setForeground(Color.WHITE);
        updatePaymentBtn.setOpaque(true);
        updatePaymentBtn.setBorderPainted(false);
        updatePaymentBtn.setFont(new Font("SansSerif", Font.BOLD, 12));
        updatePaymentBtn.setFocusPainted(false);
        updatePaymentBtn.setEnabled(false);
        g.gridy = 4;
        actionsCard.add(updatePaymentBtn, g);

        bottomSplit.add(itemsCard, BorderLayout.CENTER);
        bottomSplit.add(actionsCard, BorderLayout.EAST);

        main.add(ordersCard, BorderLayout.CENTER);
        main.add(bottomSplit, BorderLayout.SOUTH);
        return main;
    }

    private JPanel buildFooter() {
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        refreshBtn.setFocusPainted(false);
        backBtn.setFocusPainted(false);
        footer.add(refreshBtn, BorderLayout.WEST);
        footer.add(backBtn, BorderLayout.EAST);
        return footer;
    }

    private void configureListeners() {
        backBtn.addActionListener(e -> frame.showDashboard(adminUser));
        refreshBtn.addActionListener(e -> loadAllOrders());
        statusFilterBox.addActionListener(e -> loadAllOrders());

        ordersTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                int row = ordersTable.getSelectedRow();
                if (row >= 0 && row < loadedOrders.size()) {
                    loadSelectedOrderDetails(loadedOrders.get(row).getId());
                }
            }
        });

        advanceStatusBtn.addActionListener(e -> handleAdvanceStatus());
        cancelOrderBtn.addActionListener(e -> handleAdminCancelOrder());
        updatePaymentBtn.addActionListener(e -> handleUpdatePaymentState());
    }

    public void setUser(User user) {
        this.adminUser = user;
        clearSelectionState();
        loadAllOrders();
    }

    private void clearSelectionState() {
        selectedOrderDetails = null;
        itemsModel.setRowCount(0);
        detailHeaderLabel.setText("Select an order above to manage status or payment");
        detailAddressLabel.setText("Address: -");
        advanceStatusBtn.setText("Advance Status");
        advanceStatusBtn.setEnabled(false);
        cancelOrderBtn.setEnabled(false);
        updatePaymentBtn.setEnabled(false);
    }

    private void loadAllOrders() {
        if (adminUser == null) {
            return;
        }
        refreshBtn.setEnabled(false);
        statusSummaryLabel.setText("Loading orders...");
        final User actorSnapshot = adminUser;
        final String filter = String.valueOf(statusFilterBox.getSelectedItem());

        new SwingWorker<List<Order>, Void>() {
            @Override
            protected List<Order> doInBackground() throws Exception {
                return orderService.getAllOrdersForAdmin(actorSnapshot, filter);
            }

            @Override
            protected void done() {
                refreshBtn.setEnabled(true);
                try {
                    loadedOrders = get();
                    renderOrdersTable(loadedOrders);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    statusSummaryLabel.setText("Failed to load orders.");
                    JOptionPane.showMessageDialog(AdminOrderManagementPanel.this,
                            cause.getMessage(), "Admin Orders Error", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void renderOrdersTable(List<Order> orders) {
        SimpleDateFormat sdf = new SimpleDateFormat("dd MMM yyyy, hh:mm a");
        ordersModel.setRowCount(0);
        for (Order o : orders) {
            ordersModel.addRow(new Object[]{
                    "#" + o.getId(),
                    o.getCustomerName() + " (#" + o.getUserId() + ")",
                    o.getCreatedAt() == null ? "-" : sdf.format(o.getCreatedAt()),
                    CurrencyUtil.format(o.getTotalAmount()),
                    capitalize(o.getStatus()),
                    o.getPaymentMethod() == null ? "-" : o.getPaymentMethod(),
                    capitalize(o.getPaymentStatus()),
                    o.getTransactionReference() == null ? "-" : o.getTransactionReference()
            });
        }
        statusSummaryLabel.setText("Showing " + orders.size() + " order(s).");
        if (!orders.isEmpty()) {
            ordersTable.setRowSelectionInterval(0, 0);
        } else {
            clearSelectionState();
        }
    }

    private void loadSelectedOrderDetails(int orderId) {
        if (adminUser == null) return;
        final User actorSnapshot = adminUser;

        new SwingWorker<Order, Void>() {
            @Override
            protected Order doInBackground() throws Exception {
                return orderService.getOrderDetails(actorSnapshot, orderId);
            }

            @Override
            protected void done() {
                try {
                    renderSelectedOrderDetails(get());
                } catch (Exception ex) {
                    clearSelectionState();
                }
            }
        }.execute();
    }

    private void renderSelectedOrderDetails(Order order) {
        this.selectedOrderDetails = order;
        detailHeaderLabel.setText("Order #" + order.getId()
                + " | Status: " + capitalize(order.getStatus())
                + " | Pay: " + order.getPaymentMethod() + " (" + capitalize(order.getPaymentStatus()) + ")");
        detailAddressLabel.setText("Phone: " + (order.getContactPhone() == null ? "-" : order.getContactPhone())
                + " | Shipping: " + order.getShippingAddress());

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

        String nextStatus = orderService.getNextAllowedStatus(order.getStatus());
        if (nextStatus != null) {
            advanceStatusBtn.setText("Mark as " + capitalize(nextStatus));
            advanceStatusBtn.setEnabled(true);
        } else {
            advanceStatusBtn.setText("Terminal Status (" + capitalize(order.getStatus()) + ")");
            advanceStatusBtn.setEnabled(false);
        }

        cancelOrderBtn.setEnabled(orderService.canCancelOrder(order));

        if (order.getPaymentStatus() != null) {
            paymentStatusBox.setSelectedItem(order.getPaymentStatus().toLowerCase());
        }
        updatePaymentBtn.setEnabled(true);
    }

    private void handleAdvanceStatus() {
        if (adminUser == null || selectedOrderDetails == null) return;
        String nextStatus = orderService.getNextAllowedStatus(selectedOrderDetails.getStatus());
        if (nextStatus == null) return;

        final User actorSnapshot = adminUser;
        final int orderId = selectedOrderDetails.getId();
        advanceStatusBtn.setEnabled(false);

        new SwingWorker<Order, Void>() {
            @Override
            protected Order doInBackground() throws Exception {
                return orderService.advanceOrderStatus(actorSnapshot, orderId, nextStatus);
            }

            @Override
            protected void done() {
                try {
                    Order updated = get();
                    JOptionPane.showMessageDialog(AdminOrderManagementPanel.this,
                            "Order #" + updated.getId() + " moved to '" + updated.getStatus()
                                    + "' (Payment: " + updated.getPaymentStatus() + ").",
                            "Order Status Updated", JOptionPane.INFORMATION_MESSAGE);
                    loadAllOrders();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(AdminOrderManagementPanel.this,
                            cause.getMessage(), "Status Update Failed", JOptionPane.ERROR_MESSAGE);
                    loadAllOrders();
                }
            }
        }.execute();
    }

    private void handleAdminCancelOrder() {
        if (adminUser == null || selectedOrderDetails == null) return;
        String reason = JOptionPane.showInputDialog(this,
                "Cancel Order #" + selectedOrderDetails.getId() + " and restore stock?\nEnter reason:",
                "Admin Cancel Order", JOptionPane.WARNING_MESSAGE);
        if (reason == null) return;

        final User actorSnapshot = adminUser;
        final int orderId = selectedOrderDetails.getId();
        cancelOrderBtn.setEnabled(false);

        new SwingWorker<Order, Void>() {
            @Override
            protected Order doInBackground() throws Exception {
                return orderService.cancelOrder(actorSnapshot, orderId, reason);
            }

            @Override
            protected void done() {
                try {
                    Order updated = get();
                    JOptionPane.showMessageDialog(AdminOrderManagementPanel.this,
                            "Order #" + updated.getId() + " cancelled and stock restored.",
                            "Order Cancelled", JOptionPane.INFORMATION_MESSAGE);
                    loadAllOrders();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(AdminOrderManagementPanel.this,
                            cause.getMessage(), "Cancellation Failed", JOptionPane.ERROR_MESSAGE);
                    loadAllOrders();
                }
            }
        }.execute();
    }

    private void handleUpdatePaymentState() {
        if (adminUser == null || selectedOrderDetails == null) return;
        String newPayStatus = String.valueOf(paymentStatusBox.getSelectedItem());
        final User actorSnapshot = adminUser;
        final int orderId = selectedOrderDetails.getId();
        updatePaymentBtn.setEnabled(false);

        new SwingWorker<Order, Void>() {
            @Override
            protected Order doInBackground() throws Exception {
                return orderService.updatePaymentState(actorSnapshot, orderId, newPayStatus, null);
            }

            @Override
            protected void done() {
                try {
                    Order updated = get();
                    JOptionPane.showMessageDialog(AdminOrderManagementPanel.this,
                            "Payment status for Order #" + updated.getId()
                                    + " updated to '" + updated.getPaymentStatus() + "'.",
                            "Payment State Updated", JOptionPane.INFORMATION_MESSAGE);
                    loadAllOrders();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(AdminOrderManagementPanel.this,
                            cause.getMessage(), "Payment Update Failed", JOptionPane.ERROR_MESSAGE);
                    loadAllOrders();
                }
            }
        }.execute();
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
        card.setBorder(new CompoundBorder(tb, new EmptyBorder(6, 8, 8, 8)));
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

    private String capitalize(String value) {
        if (value == null || value.isBlank()) return "-";
        return value.substring(0, 1).toUpperCase() + value.substring(1).toLowerCase();
    }
}
