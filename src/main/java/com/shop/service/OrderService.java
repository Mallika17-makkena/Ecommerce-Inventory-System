package com.shop.service;

import com.shop.dao.CartReadRepository;
import com.shop.dao.ConnectionProvider;
import com.shop.dao.JdbcCartReadDAO;
import com.shop.dao.OrderDAO;
import com.shop.dao.OrderRepository;
import com.shop.dao.PaymentDAO;
import com.shop.dao.PaymentRecordWriter;
import com.shop.model.CartItemView;
import com.shop.model.Order;
import com.shop.model.OrderRequest;
import com.shop.model.User;
import com.shop.util.CurrencyUtil;
import com.shop.util.DBConnection;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Checkout & Order Management Service Layer handling:
 *  - Checkout review loading & input validation
 *  - Atomic single-transaction order placement with stock locking,
 *    conditional non-negative stock updates, COD payment record,
 *    inventory sale audit entry, idempotency protection, and rollback
 *  - Customer-scoped order history (newest first)
 *  - Customer-scoped order details retrieval
 *
 * Uses BigDecimal exclusively for monetary calculations.
 */
public class OrderService {

    private static final Logger LOGGER = Logger.getLogger(OrderService.class.getName());

    public static final String PAYMENT_COD = "COD";
    public static final String PAYMENT_STATUS_PENDING = "pending";
    public static final String ORDER_STATUS_CONFIRMED = "confirmed";
    public static final Set<String> SUPPORTED_PAYMENT_METHODS = Set.of(PAYMENT_COD);

    private static final int MIN_ADDRESS_LENGTH = 10;
    private static final int MAX_ADDRESS_LENGTH = 500;
    private static final int MIN_PHONE_DIGITS = 7;
    private static final int MAX_PHONE_DIGITS = 15;
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 80;

    private final ConnectionProvider connectionProvider;
    private final CartReadRepository cartReadRepository;
    private final OrderRepository orderRepository;
    private final PaymentRecordWriter paymentWriter;

    public OrderService() {
        this(DBConnection::getConnection, new JdbcCartReadDAO(), new OrderDAO(), new PaymentDAO());
    }

    public OrderService(ConnectionProvider connectionProvider,
                        CartReadRepository cartReadRepository,
                        OrderRepository orderRepository,
                        PaymentRecordWriter paymentWriter) {
        this.connectionProvider = connectionProvider;
        this.cartReadRepository = cartReadRepository;
        this.orderRepository = orderRepository;
        this.paymentWriter = paymentWriter;
    }

    public String generateIdempotencyKey() {
        return UUID.randomUUID().toString();
    }

    // -------------------------------------------------------------------------
    // Task 1: Checkout summary & validation
    // -------------------------------------------------------------------------

    public record CheckoutSummary(List<CartItemView> items, BigDecimal subtotal,
                                  BigDecimal taxAmount, BigDecimal grandTotal,
                                  List<String> stockIssues) {
        public boolean isEmpty() { return items.isEmpty(); }
        public boolean hasStockIssues() { return !stockIssues.isEmpty(); }
    }

    public CheckoutSummary getCheckoutSummary(User actor) throws OrderException {
        validateSession(actor);
        try {
            List<CartItemView> items = cartReadRepository.findCartItemsByUserId(actor.getId());
            List<String> issues = new ArrayList<>();
            for (CartItemView item : items) {
                if (item.hasStockIssue()) {
                    issues.add(item.getProductName() + ": " + item.getAvailabilityStatus()
                            + " (requested " + item.getQuantity() + ")");
                }
            }
            BigDecimal subtotal = calculateSubtotal(items);
            BigDecimal taxAmount = CurrencyUtil.scale(BigDecimal.ZERO);
            BigDecimal grandTotal = CurrencyUtil.scale(subtotal.add(taxAmount));
            return new CheckoutSummary(List.copyOf(items), subtotal, taxAmount, grandTotal, List.copyOf(issues));
        } catch (SQLException e) {
            throw translateDatabaseException("Unable to load shopping cart for checkout.", e);
        }
    }

    public BigDecimal calculateSubtotal(List<CartItemView> items) {
        BigDecimal total = BigDecimal.ZERO;
        if (items != null) {
            for (CartItemView item : items) {
                total = total.add(item.getLineTotal());
            }
        }
        return CurrencyUtil.scale(total);
    }

    public void validateSession(User actor) throws OrderException {
        if (actor == null || actor.getId() <= 0) {
            throw new OrderException(OrderException.ErrorCode.AUTH_REQUIRED,
                    "Please log in with a valid customer account to continue.");
        }
    }

    public OrderRequest validateAndNormalizeRequest(User actor, OrderRequest request) throws OrderException {
        validateSession(actor);
        if (request == null) {
            throw new OrderException(OrderException.ErrorCode.VALIDATION_ERROR,
                    "Checkout details are required.");
        }
        if (request.getUserId() != actor.getId()) {
            throw new OrderException(OrderException.ErrorCode.FORBIDDEN,
                    "You are not authorized to place an order for another customer.");
        }

        String address = request.getShippingAddress() == null ? "" : request.getShippingAddress().trim();
        if (address.length() < MIN_ADDRESS_LENGTH) {
            throw new OrderException(OrderException.ErrorCode.VALIDATION_ERROR,
                    "Please enter a complete shipping address (at least " + MIN_ADDRESS_LENGTH + " characters).");
        }
        if (address.length() > MAX_ADDRESS_LENGTH) {
            throw new OrderException(OrderException.ErrorCode.VALIDATION_ERROR,
                    "Shipping address must not exceed " + MAX_ADDRESS_LENGTH + " characters.");
        }

        String phone = request.getContactPhone() == null ? "" : request.getContactPhone().trim();
        long digitCount = phone.chars().filter(Character::isDigit).count();
        if (phone.isEmpty() || digitCount < MIN_PHONE_DIGITS || digitCount > MAX_PHONE_DIGITS || phone.length() > 30) {
            throw new OrderException(OrderException.ErrorCode.VALIDATION_ERROR,
                    "Please enter a valid contact phone number (7–15 digits).");
        }

        String paymentMethod = request.getPaymentMethod() == null ? "" : request.getPaymentMethod().trim().toUpperCase();
        if (!SUPPORTED_PAYMENT_METHODS.contains(paymentMethod)) {
            throw new OrderException(OrderException.ErrorCode.VALIDATION_ERROR,
                    "Unsupported payment method. Only Cash on Delivery (COD) is currently supported.");
        }

        String idemKey = request.getIdempotencyKey() == null ? null : request.getIdempotencyKey().trim();
        if (idemKey != null && idemKey.isEmpty()) {
            idemKey = null;
        }
        if (idemKey != null && idemKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new OrderException(OrderException.ErrorCode.VALIDATION_ERROR,
                    "Order submission token exceeds maximum length.");
        }

        return new OrderRequest(actor.getId(), address, phone, paymentMethod, idemKey);
    }

    // -------------------------------------------------------------------------
    // Task 2: Place Order in ONE Atomic JDBC Transaction
    // -------------------------------------------------------------------------

    private record ValidatedLine(int productId, String productName, BigDecimal unitPrice,
                                 int quantity, BigDecimal lineTotal) {}

    public OrderPlacementResult placeOrder(User actor, OrderRequest rawRequest) throws OrderException {
        OrderRequest request = validateAndNormalizeRequest(actor, rawRequest);
        Connection conn = null;
        boolean originalAutoCommit = true;
        int originalIsolation = Connection.TRANSACTION_REPEATABLE_READ;
        boolean isolationChanged = false;

        try {
            conn = connectionProvider.getConnection();
            originalAutoCommit = conn.getAutoCommit();
            originalIsolation = conn.getTransactionIsolation();

            if (originalIsolation != Connection.TRANSACTION_READ_COMMITTED) {
                conn.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
                isolationChanged = true;
            }
            conn.setAutoCommit(false);

            // 1. Idempotency check (prevents duplicate orders from repeated clicks / retries)
            if (request.getIdempotencyKey() != null) {
                Optional<OrderRepository.IdempotencyMatch> match =
                        orderRepository.findByIdempotencyKey(conn, request.getIdempotencyKey());
                if (match.isPresent()) {
                    if (match.get().userId() != actor.getId()) {
                        throw new OrderException(OrderException.ErrorCode.FORBIDDEN,
                                "Invalid order submission token.");
                    }
                    Order existing = orderRepository
                            .findOrderDetailsByIdAndUser(conn, match.get().orderId(), actor.getId())
                            .orElseThrow(() -> new OrderException(OrderException.ErrorCode.NOT_FOUND,
                                    "Previously submitted order could not be loaded."));
                    conn.rollback();
                    return new OrderPlacementResult(existing, true);
                }
            }

            // 2. Load customer's cart items inside the transaction
            List<CartItemView> cartItems = new ArrayList<>(
                    cartReadRepository.findCartItemsByUserId(conn, actor.getId()));
            if (cartItems.isEmpty()) {
                throw new OrderException(OrderException.ErrorCode.EMPTY_CART,
                        "Your shopping cart is empty. Add products before placing an order.");
            }
            // Deterministic ascending product_id order prevents row-lock deadlocks
            cartItems.sort(Comparator.comparingInt(CartItemView::getProductId));

            // 3. Lock product rows & validate availability/stock; compute authoritative totals
            List<ValidatedLine> validatedLines = new ArrayList<>();
            List<String> stockErrors = new ArrayList<>();
            BigDecimal computedTotal = BigDecimal.ZERO;

            for (CartItemView ci : cartItems) {
                if (ci.getQuantity() <= 0) {
                    stockErrors.add(ci.getProductName() + ": quantity must be greater than zero.");
                    continue;
                }
                Optional<OrderRepository.LockedProduct> lockedOpt =
                        orderRepository.lockProductForOrder(conn, ci.getProductId());
                if (lockedOpt.isEmpty()) {
                    stockErrors.add("Product ID #" + ci.getProductId() + " no longer exists.");
                    continue;
                }
                OrderRepository.LockedProduct product = lockedOpt.get();
                if (!product.active()) {
                    stockErrors.add(product.name() + " is no longer available for purchase.");
                    continue;
                }
                if (product.price() == null || product.price().signum() < 0) {
                    stockErrors.add(product.name() + " has an invalid price in the database.");
                    continue;
                }
                if (ci.getQuantity() > product.stockQuantity()) {
                    stockErrors.add(product.name() + ": requested " + ci.getQuantity()
                            + ", only " + product.stockQuantity() + " in stock.");
                    continue;
                }

                BigDecimal unitPrice = CurrencyUtil.scale(product.price());
                BigDecimal lineTotal = CurrencyUtil.scale(
                        unitPrice.multiply(BigDecimal.valueOf(ci.getQuantity())));
                computedTotal = computedTotal.add(lineTotal);
                validatedLines.add(new ValidatedLine(
                        product.id(), product.name(), unitPrice, ci.getQuantity(), lineTotal));
            }

            if (!stockErrors.isEmpty()) {
                throw new OrderException(OrderException.ErrorCode.INSUFFICIENT_STOCK,
                        "Unable to place order due to stock/product issues:\n- "
                                + String.join("\n- ", stockErrors));
            }

            BigDecimal grandTotal = CurrencyUtil.scale(computedTotal);

            // 4. Insert order header
            int orderId = orderRepository.insertOrder(
                    conn,
                    actor.getId(),
                    grandTotal,
                    ORDER_STATUS_CONFIRMED,
                    request.getShippingAddress(),
                    request.getContactPhone(),
                    request.getIdempotencyKey()
            );

            // 5. Deduct stock conditionally, insert order_items, and record inventory sale history
            for (ValidatedLine line : validatedLines) {
                boolean deducted = orderRepository.deductProductStock(conn, line.productId(), line.quantity());
                if (!deducted) {
                    throw new OrderException(OrderException.ErrorCode.INSUFFICIENT_STOCK,
                            "Insufficient stock for " + line.productName()
                                    + " due to a concurrent inventory update. No changes were saved.");
                }
                orderRepository.insertOrderItem(
                        conn,
                        orderId,
                        line.productId(),
                        line.productName(),
                        line.unitPrice(),
                        line.quantity(),
                        line.lineTotal()
                );
                orderRepository.insertInventorySaleTransaction(
                        conn,
                        line.productId(),
                        line.quantity(),
                        orderId
                );
            }

            // 6. Save COD payment record (Payment & Order Lifecycle compatible)
            String transactionRef = "COD-ORD-" + orderId;
            paymentWriter.recordPayment(
                    conn,
                    orderId,
                    request.getPaymentMethod(),
                    PAYMENT_STATUS_PENDING,
                    grandTotal,
                    transactionRef
            );

            // 7. Clear cart items ONLY after order, items, stock, audit log, and payment succeed
            cartReadRepository.clearCartByUserId(conn, actor.getId());

            // 8. Load persisted order snapshot before committing
            Order persistedOrder = orderRepository
                    .findOrderDetailsByIdAndUser(conn, orderId, actor.getId())
                    .orElseThrow(() -> new SQLException("Failed to reload placed order #" + orderId));

            // 9. Commit entire transaction atomically
            conn.commit();
            return new OrderPlacementResult(persistedOrder, false);

        } catch (OrderException e) {
            rollbackQuietly(conn);
            throw e;
        } catch (SQLException e) {
            rollbackQuietly(conn);
            if (isDuplicateKeyError(e) && request.getIdempotencyKey() != null && conn != null) {
                OrderPlacementResult recovered = tryRecoverDuplicateOrder(conn, actor.getId(), request.getIdempotencyKey());
                if (recovered != null) {
                    return recovered;
                }
            }
            throw translateDatabaseException("Order placement failed; all changes were rolled back.", e);
        } catch (RuntimeException e) {
            rollbackQuietly(conn);
            throw e;
        } finally {
            if (conn != null) {
                restoreAndClose(conn, originalAutoCommit, originalIsolation, isolationChanged);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Task 3: Order History (Customer-only, newest first)
    // -------------------------------------------------------------------------

    public List<Order> getOrderHistory(User actor) throws OrderException {
        validateSession(actor);
        try {
            return orderRepository.findOrdersByUserId(actor.getId());
        } catch (SQLException e) {
            throw translateDatabaseException("Unable to load your order history.", e);
        }
    }

    // -------------------------------------------------------------------------
    // Task 4: Order Details (Customer ownership strictly enforced)
    // -------------------------------------------------------------------------

    public Order getOrderDetails(User actor, int orderId) throws OrderException {
        validateSession(actor);
        if (orderId <= 0) {
            throw new OrderException(OrderException.ErrorCode.VALIDATION_ERROR,
                    "Please provide a valid order ID.");
        }
        try {
            return orderRepository.findOrderDetailsByIdAndUser(orderId, actor.getId())
                    .orElseThrow(() -> new OrderException(OrderException.ErrorCode.NOT_FOUND,
                            "Order #" + orderId + " was not found or you do not have permission to view it."));
        } catch (SQLException e) {
            throw translateDatabaseException("Unable to load details for order #" + orderId + ".", e);
        }
    }

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    private OrderPlacementResult tryRecoverDuplicateOrder(Connection conn, int userId, String idempotencyKey) {
        try {
            Optional<OrderRepository.IdempotencyMatch> match =
                    orderRepository.findByIdempotencyKey(conn, idempotencyKey);
            if (match.isPresent() && match.get().userId() == userId) {
                Optional<Order> existing =
                        orderRepository.findOrderDetailsByIdAndUser(conn, match.get().orderId(), userId);
                if (existing.isPresent()) {
                    return new OrderPlacementResult(existing.get(), true);
                }
            }
        } catch (SQLException ex) {
            LOGGER.log(Level.WARNING, "Failed duplicate-order recovery lookup", ex);
        }
        return null;
    }

    private boolean isDuplicateKeyError(SQLException e) {
        return e.getErrorCode() == 1062 || "23000".equals(e.getSQLState());
    }

    private OrderException translateDatabaseException(String prefix, SQLException e) {
        if (e.getErrorCode() == 1054) {
            return new OrderException(OrderException.ErrorCode.DATABASE_ERROR,
                    prefix + " Missing column in `orders` table — please run "
                            + "database/migrations/001_checkout_order_management.sql.", e);
        }
        return new OrderException(OrderException.ErrorCode.DATABASE_ERROR,
                prefix + " (" + e.getMessage() + ")", e);
    }

    private void rollbackQuietly(Connection conn) {
        if (conn == null) {
            return;
        }
        try {
            conn.rollback();
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, "Rollback failed", ex);
        }
    }

    private void restoreAndClose(Connection conn, boolean originalAutoCommit,
                                 int originalIsolation, boolean isolationChanged) {
        try {
            conn.setAutoCommit(originalAutoCommit);
        } catch (SQLException ex) {
            LOGGER.log(Level.WARNING, "Failed to restore autoCommit", ex);
        }
        if (isolationChanged) {
            try {
                conn.setTransactionIsolation(originalIsolation);
            } catch (SQLException ex) {
                LOGGER.log(Level.WARNING, "Failed to restore transaction isolation", ex);
            }
        }
        try {
            conn.close();
        } catch (SQLException ex) {
            LOGGER.log(Level.WARNING, "Failed to close JDBC connection", ex);
        }
    }
}
