package com.shop;

import com.shop.model.CartItemView;
import com.shop.model.Order;
import com.shop.model.OrderItem;
import com.shop.model.User;
import com.shop.service.OrderException;
import com.shop.service.OrderService;
import com.shop.ui.CheckoutPanel;
import com.shop.ui.MainFrame;
import com.shop.ui.OrderDetailsPanel;
import com.shop.ui.OrderHistoryPanel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies Swing layout rendering of Checkout, Order History, and Order Details
 * screens without requiring a running MySQL server, and captures screenshots
 * for visual review.
 */
@DisplayName("Checkout & Order Management - Swing UI Rendering Verification")
public class CheckoutOrderUIVerificationTest {

    @Test
    @DisplayName("Render CheckoutPanel, OrderHistoryPanel, and OrderDetailsPanel cleanly")
    void testRenderCheckoutAndOrderPanels() throws Exception {
        System.setProperty("java.awt.headless", "false");

        File outDir = new File("screenshots");
        if (!outDir.exists()) {
            outDir.mkdirs();
        }

        User demoCustomer = new User(101, "Ananya Sharma", "ananya.sharma@example.com", "hash", "customer");

        List<CartItemView> sampleCart = List.of(
                new CartItemView(1, 1, "MOB001", "Samsung Mobile", new BigDecimal("25000.00"), 1, 15, true, true),
                new CartItemView(2, 3, "ELE001", "Headphones", new BigDecimal("1500.00"), 2, 20, true, true),
                new CartItemView(3, 4, "ACC001", "Mobile Charger", new BigDecimal("800.00"), 1, 3, true, true)
        );

        Order order1 = new Order(
                1024, demoCustomer.getId(), demoCustomer.getFullName(), demoCustomer.getEmail(),
                new BigDecimal("28800.00"), "confirmed",
                "Flat 402, Green Valley Residency, 12th Main Road, Indiranagar, Bengaluru 560038",
                "+91 98765 43210", "idem-1024", "COD", "pending", "COD-ORD-1024",
                Timestamp.from(Instant.parse("2026-12-20T10:15:00Z")),
                List.of(
                        new OrderItem(1, 1024, 1, "Samsung Mobile", new BigDecimal("25000.00"), 1, new BigDecimal("25000.00")),
                        new OrderItem(2, 1024, 3, "Headphones", new BigDecimal("1500.00"), 2, new BigDecimal("3000.00")),
                        new OrderItem(3, 1024, 4, "Mobile Charger", new BigDecimal("800.00"), 1, new BigDecimal("800.00"))
                )
        );

        Order order2 = new Order(
                1019, demoCustomer.getId(), demoCustomer.getFullName(), demoCustomer.getEmail(),
                new BigDecimal("60000.00"), "delivered",
                "Flat 402, Green Valley Residency, 12th Main Road, Indiranagar, Bengaluru 560038",
                "+91 98765 43210", "idem-1019", "COD", "paid", "COD-ORD-1019",
                Timestamp.from(Instant.parse("2026-12-12T16:40:00Z")),
                List.of()
        );

        OrderService stubService = new OrderService(null, null, null, null) {
            @Override
            public CheckoutSummary getCheckoutSummary(User actor) {
                return new CheckoutSummary(sampleCart, new BigDecimal("28800.00"),
                        new BigDecimal("0.00"), new BigDecimal("28800.00"), List.of());
            }

            @Override
            public List<Order> getOrderHistory(User actor) {
                return List.of(order1, order2);
            }

            @Override
            public Order getOrderDetails(User actor, int orderId) throws OrderException {
                return order1;
            }
        };

        MainFrame dummyFrame = new MainFrame();
        dummyFrame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);

        CheckoutPanel checkoutPanel = new CheckoutPanel(dummyFrame, stubService);
        File sc1 = new File(outDir, "01_checkout_form.png");
        renderAndSave(checkoutPanel, () -> checkoutPanel.setUser(demoCustomer), 1040, 660, sc1);
        assertTrue(sc1.exists() && sc1.length() > 0);

        OrderHistoryPanel historyPanel = new OrderHistoryPanel(dummyFrame, stubService);
        File sc2 = new File(outDir, "02_order_history.png");
        renderAndSave(historyPanel, () -> historyPanel.setUser(demoCustomer), 1040, 620, sc2);
        assertTrue(sc2.exists() && sc2.length() > 0);

        OrderDetailsPanel detailsPanel = new OrderDetailsPanel(dummyFrame, stubService);
        File sc3 = new File(outDir, "03_order_details.png");
        renderAndSave(detailsPanel, () -> detailsPanel.loadOrder(demoCustomer, 1024), 1040, 660, sc3);
        assertTrue(sc3.exists() && sc3.length() > 0);

        SwingUtilities.invokeAndWait(dummyFrame::dispose);
    }

    private void renderAndSave(JPanel panel, Runnable loadAction, int width, int height, File outFile) throws Exception {
        JFrame holder = new JFrame("Checkout & Order Management Preview");
        holder.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        holder.setContentPane(panel);
        holder.setSize(width, height);

        SwingUtilities.invokeAndWait(() -> {
            holder.setVisible(true);
            loadAction.run();
        });

        Thread.sleep(600);
        SwingUtilities.invokeAndWait(() -> {
            holder.revalidate();
            holder.repaint();
        });
        Thread.sleep(200);

        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = img.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        holder.paintAll(g2);
        g2.dispose();

        SwingUtilities.invokeAndWait(() -> {
            holder.setVisible(false);
            holder.dispose();
        });

        ImageIO.write(img, "PNG", outFile);
    }
}
