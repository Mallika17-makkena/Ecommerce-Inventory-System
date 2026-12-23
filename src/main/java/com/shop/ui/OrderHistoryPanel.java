package com.shop.ui;

import com.shop.model.Order;
import com.shop.model.User;
import com.shop.service.OrderService;
import com.shop.util.CurrencyUtil;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.SimpleDateFormat;
import java.util.List;

/**
 * Order History Screen.
 * Displays orders belonging strictly to the currently logged-in customer,
 * sorted newest first, with Refresh, View Details, empty state, and error handling.
 */
public class OrderHistoryPanel extends JPanel {

    private static final Color PRIMARY = new Color(14, 116, 144);
    private static final Color TEXT_DARK = new Color(15, 23, 42);
    private static final Color TEXT_MUTED = new Color(100, 116, 139);
    private static final Color CANVAS = new Color(244, 246, 250);
    private static final Color SURFACE = Color.WHITE;
    private static final Color BORDER_COLOR = new Color(203, 213, 225);

    private final MainFrame frame;
    private final OrderService orderService;

    private User currentUser;
    private List<Order> currentOrders = List.of();

    private final JLabel statusLabel = new JLabel(" ");
    private final CardLayout centerCards = new CardLayout();
    private final JPanel centerPanel = new JPanel(centerCards);

    private final DefaultTableModel model = new DefaultTableModel(
            new String[]{"Order ID", "Order Date", "Total Amount", "Payment Method", "Payment Status", "Order Status"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return columnIndex == 0 ? Integer.class : String.class;
        }
    };
    private final JTable table = new JTable(model);

    private final JButton viewDetailsBtn = new JButton("View Details");
    private final JButton refreshBtn = new JButton("Refresh");
    private final JButton backBtn = new JButton("Back to Dashboard");

    public OrderHistoryPanel(MainFrame frame) {
        this(frame, new OrderService());
    }

    public OrderHistoryPanel(MainFrame frame, OrderService orderService) {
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

        JLabel title = new JLabel("My Order History");
        title.setFont(new Font("SansSerif", Font.BOLD, 22));
        title.setForeground(TEXT_DARK);

        JLabel subtitle = new JLabel("View all orders placed by your account (newest first). ");
        subtitle.setFont(new Font("SansSerif", Font.PLAIN, 12));
        subtitle.setForeground(TEXT_MUTED);
        subtitle.setBorder(new EmptyBorder(0, 0, 0, 14));

        left.add(title);
        left.add(Box.createVerticalStrut(2));
        left.add(subtitle);

        statusLabel.setFont(new Font("SansSerif", Font.BOLD, 12));
        statusLabel.setForeground(PRIMARY);
        statusLabel.setBorder(new EmptyBorder(0, 0, 0, 8));

        header.add(left, BorderLayout.CENTER);
        header.add(statusLabel, BorderLayout.EAST);
        return header;
    }

    private JComponent buildCenter() {
        // Table card
        JPanel tableCard = new JPanel(new BorderLayout());
        tableCard.setBackground(SURFACE);
        tableCard.setBorder(new LineBorder(BORDER_COLOR, 1));

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(28);
        table.setAutoCreateRowSorter(true);
        table.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 12));
        table.getColumnModel().getColumn(0).setPreferredWidth(85);
        table.getColumnModel().getColumn(1).setPreferredWidth(165);
        table.getColumnModel().getColumn(2).setPreferredWidth(120);
        table.getColumnModel().getColumn(3).setPreferredWidth(115);
        table.getColumnModel().getColumn(4).setPreferredWidth(115);
        table.getColumnModel().getColumn(5).setPreferredWidth(115);

        DefaultTableCellRenderer rightRenderer = paddedRenderer(SwingConstants.RIGHT, 6, 14);
        DefaultTableCellRenderer leftRenderer = paddedRenderer(SwingConstants.LEFT, 10, 8);
        DefaultTableCellRenderer centerRenderer = paddedRenderer(SwingConstants.CENTER, 4, 4);

        table.getColumnModel().getColumn(1).setCellRenderer(leftRenderer);
        table.getColumnModel().getColumn(2).setCellRenderer(rightRenderer);

        DefaultTableCellRenderer orderIdRenderer = new DefaultTableCellRenderer() {
            @Override
            protected void setValue(Object value) {
                setText(value == null ? "-" : "#" + value);
            }
        };
        orderIdRenderer.setHorizontalAlignment(SwingConstants.CENTER);
        orderIdRenderer.setBorder(new EmptyBorder(0, 4, 0, 4));
        table.getColumnModel().getColumn(0).setCellRenderer(orderIdRenderer);
        table.getColumnModel().getColumn(3).setCellRenderer(centerRenderer);
        table.getColumnModel().getColumn(4).setCellRenderer(centerRenderer);
        table.getColumnModel().getColumn(5).setCellRenderer(centerRenderer);

        tableCard.add(new JScrollPane(table), BorderLayout.CENTER);

        // Empty state card
        JPanel emptyCard = new JPanel(new GridBagLayout());
        emptyCard.setBackground(SURFACE);
        emptyCard.setBorder(new LineBorder(BORDER_COLOR, 1));

        JPanel emptyInner = new JPanel();
        emptyInner.setLayout(new BoxLayout(emptyInner, BoxLayout.Y_AXIS));
        emptyInner.setOpaque(false);

        JLabel emptyTitle = new JLabel("No Orders Found", SwingConstants.CENTER);
        emptyTitle.setFont(new Font("SansSerif", Font.BOLD, 18));
        emptyTitle.setForeground(TEXT_DARK);
        emptyTitle.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel emptyMsg = new JLabel("You have not placed any orders yet. Complete checkout to see orders here.", SwingConstants.CENTER);
        emptyMsg.setFont(new Font("SansSerif", Font.PLAIN, 13));
        emptyMsg.setForeground(TEXT_MUTED);
        emptyMsg.setAlignmentX(Component.CENTER_ALIGNMENT);

        emptyInner.add(emptyTitle);
        emptyInner.add(Box.createVerticalStrut(6));
        emptyInner.add(emptyMsg);
        emptyCard.add(emptyInner);

        // Loading card
        JPanel loadingCard = new JPanel(new GridBagLayout());
        loadingCard.setBackground(SURFACE);
        loadingCard.setBorder(new LineBorder(BORDER_COLOR, 1));
        JLabel loadingLabel = new JLabel("Loading your order history...");
        loadingLabel.setFont(new Font("SansSerif", Font.PLAIN, 13));
        loadingLabel.setForeground(TEXT_MUTED);
        loadingCard.add(loadingLabel);

        centerPanel.add(tableCard, "table");
        centerPanel.add(emptyCard, "empty");
        centerPanel.add(loadingCard, "loading");
        return centerPanel;
    }

    private JPanel buildFooter() {
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);

        backBtn.setFocusPainted(false);
        refreshBtn.setFocusPainted(false);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        left.add(backBtn);
        left.add(refreshBtn);

        viewDetailsBtn.setBackground(PRIMARY);
        viewDetailsBtn.setForeground(Color.WHITE);
        viewDetailsBtn.setOpaque(true);
        viewDetailsBtn.setBorderPainted(false);
        viewDetailsBtn.setFont(new Font("SansSerif", Font.BOLD, 13));
        viewDetailsBtn.setFocusPainted(false);
        viewDetailsBtn.setPreferredSize(new Dimension(145, 34));
        viewDetailsBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        footer.add(left, BorderLayout.WEST);
        footer.add(viewDetailsBtn, BorderLayout.EAST);
        return footer;
    }

    private void configureListeners() {
        backBtn.addActionListener(e -> frame.showDashboard(currentUser));
        refreshBtn.addActionListener(e -> loadOrders());
        viewDetailsBtn.addActionListener(e -> openSelectedOrder());
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && table.getSelectedRow() >= 0) {
                    openSelectedOrder();
                }
            }
        });
    }

    public void setUser(User user) {
        this.currentUser = user;
        loadOrders();
    }

    private void loadOrders() {
        if (currentUser == null) {
            statusLabel.setText("Not logged in");
            centerCards.show(centerPanel, "empty");
            viewDetailsBtn.setEnabled(false);
            return;
        }

        refreshBtn.setEnabled(false);
        viewDetailsBtn.setEnabled(false);
        statusLabel.setText("Refreshing...");
        centerCards.show(centerPanel, "loading");

        final User userSnapshot = currentUser;
        new SwingWorker<List<Order>, Void>() {
            @Override
            protected List<Order> doInBackground() throws Exception {
                return orderService.getOrderHistory(userSnapshot);
            }

            @Override
            protected void done() {
                refreshBtn.setEnabled(true);
                try {
                    currentOrders = get();
                    populateTable(currentOrders);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    currentOrders = List.of();
                    model.setRowCount(0);
                    statusLabel.setText("Database error");
                    centerCards.show(centerPanel, "empty");
                    JOptionPane.showMessageDialog(
                            OrderHistoryPanel.this,
                            "Unable to load order history: " + cause.getMessage(),
                            "Database Error",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        }.execute();
    }

    private void populateTable(List<Order> orders) {
        model.setRowCount(0);
        if (orders.isEmpty()) {
            statusLabel.setText("0 orders");
            viewDetailsBtn.setEnabled(false);
            centerCards.show(centerPanel, "empty");
            return;
        }

        SimpleDateFormat sdf = new SimpleDateFormat("dd MMM yyyy, hh:mm a");
        for (Order o : orders) {
            String dateStr = o.getCreatedAt() == null ? "-" : sdf.format(o.getCreatedAt());
            model.addRow(new Object[]{
                    o.getId(),
                    dateStr,
                    CurrencyUtil.format(o.getTotalAmount()),
                    o.getPaymentMethod() == null ? "-" : o.getPaymentMethod(),
                    o.getPaymentStatus() == null ? "-" : capitalize(o.getPaymentStatus()),
                    o.getStatus() == null ? "-" : capitalize(o.getStatus())
            });
        }
        statusLabel.setText(orders.size() + " order(s)");
        viewDetailsBtn.setEnabled(true);
        centerCards.show(centerPanel, "table");
    }

    private void openSelectedOrder() {
        int viewRow = table.getSelectedRow();
        if (viewRow < 0) {
            JOptionPane.showMessageDialog(this, "Please select an order from the table first.",
                    "Selection Required", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int modelRow = table.convertRowIndexToModel(viewRow);
        Order selected = currentOrders.get(modelRow);
        frame.showOrderDetails(currentUser, selected.getId());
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
