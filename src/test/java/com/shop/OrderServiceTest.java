package com.shop;

import com.shop.dao.CartReadRepository;
import com.shop.dao.ConnectionProvider;
import com.shop.dao.OrderRepository;
import com.shop.dao.PaymentRecordWriter;
import com.shop.model.CartItemView;
import com.shop.model.Order;
import com.shop.model.OrderItem;
import com.shop.model.OrderRequest;
import com.shop.model.User;
import com.shop.service.OrderException;
import com.shop.service.OrderPlacementResult;
import com.shop.service.OrderService;
import com.shop.util.CurrencyUtil;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("OrderService Unit, Transaction, Security & Concurrency Tests")
public class OrderServiceTest {

    // -------------------------------------------------------------------------
    // Reusable transactional in-memory test harness simulating MySQL InnoDB
    // -------------------------------------------------------------------------

    static class FakeConnectionState {
        boolean autoCommit = true;
        int isolation = Connection.TRANSACTION_REPEATABLE_READ;
        boolean closed = false;
        int commitCount = 0;
        int rollbackCount = 0;
        List<String> operations = new ArrayList<>();

        Connection asProxy(Runnable onCommit, Runnable onRollback) {
            return (Connection) Proxy.newProxyInstance(
                    Connection.class.getClassLoader(),
                    new Class<?>[]{Connection.class},
                    (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "getAutoCommit" -> { return autoCommit; }
                            case "setAutoCommit" -> {
                                autoCommit = (Boolean) args[0];
                                operations.add("setAutoCommit(" + autoCommit + ")");
                                return null;
                            }
                            case "getTransactionIsolation" -> { return isolation; }
                            case "setTransactionIsolation" -> {
                                isolation = (Integer) args[0];
                                return null;
                            }
                            case "commit" -> {
                                commitCount++;
                                operations.add("commit");
                                onCommit.run();
                                return null;
                            }
                            case "rollback" -> {
                                rollbackCount++;
                                operations.add("rollback");
                                onRollback.run();
                                return null;
                            }
                            case "close" -> {
                                closed = true;
                                return null;
                            }
                            case "isClosed" -> { return closed; }
                            case "toString" -> { return "FakeJDBCConnection"; }
                            default -> throw new UnsupportedOperationException("Unexpected call: " + method.getName());
                        }
                    }
            );
        }
    }

    static class InMemoryDb {
        final Map<Integer, OrderRepository.LockedProduct> products = new HashMap<>();
        final Map<Integer, List<CartItemView>> carts = new HashMap<>();
        final Map<Integer, Order> orders = new HashMap<>();
        final Map<Integer, List<OrderItem>> orderItems = new HashMap<>();
        final Map<Integer, String> paymentRefs = new HashMap<>();
        final Map<Integer, String> paymentStatuses = new HashMap<>();
        final Map<Integer, String> paymentMethods = new HashMap<>();
        final List<String> inventoryLogs = new ArrayList<>();
        final Map<String, Integer> idempotencyIndex = new HashMap<>();
        final AtomicInteger orderSeq = new AtomicInteger(100);
        final AtomicInteger itemSeq = new AtomicInteger(1);

        // Optional fault-injection hooks
        boolean failOnInsertOrder = false;
        int failOnInsertOrderItemCall = -1;
        int failOnDeductStockProductId = -1;
        boolean failOnPaymentInsert = false;
        boolean failOnClearCart = false;
        boolean simulateDuplicateKey1062OnInsertOrder = false;
        int orderItemInsertCalls = 0;
        SQLException forceHistorySqlError = null;

        // Per-transaction staging snapshot for real rollback semantics
        private Map<Integer, OrderRepository.LockedProduct> stagedProducts;
        private Map<Integer, List<CartItemView>> stagedCarts;
        private Map<Integer, Order> stagedOrders;
        private Map<Integer, List<OrderItem>> stagedOrderItems;
        private Map<Integer, String> stagedPaymentMethods;
        private Map<Integer, String> stagedPaymentStatuses;
        private Map<Integer, String> stagedPaymentRefs;
        private List<String> stagedLogs;
        private Map<String, Integer> stagedIdem;

        final List<FakeConnectionState> connections = new ArrayList<>();
        final Object txLock = new Object();

        synchronized void seedProduct(int id, String name, String price, int stock, boolean active) {
            products.put(id, new OrderRepository.LockedProduct(id, name, new BigDecimal(price), stock, active));
        }

        synchronized void seedCartItem(int userId, int productId, String name, String price, int qty, int stock) {
            carts.computeIfAbsent(userId, k -> new ArrayList<>())
                    .add(new CartItemView(itemSeq.getAndIncrement(), productId, "SKU-" + productId,
                            name, new BigDecimal(price), qty, stock, true, true));
        }

        synchronized void seedOrder(Order order) {
            orders.put(order.getId(), order);
            orderItems.put(order.getId(), new ArrayList<>(order.getItems()));
            if (order.getIdempotencyKey() != null) {
                idempotencyIndex.put(order.getIdempotencyKey(), order.getId());
            }
        }

        private void beginStage() {
            stagedProducts = new HashMap<>(products);
            stagedCarts = new HashMap<>();
            carts.forEach((k, v) -> stagedCarts.put(k, new ArrayList<>(v)));
            stagedOrders = new HashMap<>(orders);
            stagedOrderItems = new HashMap<>();
            orderItems.forEach((k, v) -> stagedOrderItems.put(k, new ArrayList<>(v)));
            stagedPaymentMethods = new HashMap<>(paymentMethods);
            stagedPaymentStatuses = new HashMap<>(paymentStatuses);
            stagedPaymentRefs = new HashMap<>(paymentRefs);
            stagedLogs = new ArrayList<>(inventoryLogs);
            stagedIdem = new HashMap<>(idempotencyIndex);
            orderItemInsertCalls = 0;
        }

        private synchronized void commitStage() {
            if (stagedProducts == null) return;
            products.clear(); products.putAll(stagedProducts);
            carts.clear(); carts.putAll(stagedCarts);
            orders.clear(); orders.putAll(stagedOrders);
            orderItems.clear(); orderItems.putAll(stagedOrderItems);
            paymentMethods.clear(); paymentMethods.putAll(stagedPaymentMethods);
            paymentStatuses.clear(); paymentStatuses.putAll(stagedPaymentStatuses);
            paymentRefs.clear(); paymentRefs.putAll(stagedPaymentRefs);
            inventoryLogs.clear(); inventoryLogs.addAll(stagedLogs);
            idempotencyIndex.clear(); idempotencyIndex.putAll(stagedIdem);
            clearStage();
        }

        private void rollbackStage() {
            clearStage();
        }

        private void clearStage() {
            stagedProducts = null;
            stagedCarts = null;
            stagedOrders = null;
            stagedOrderItems = null;
            stagedPaymentMethods = null;
            stagedPaymentStatuses = null;
            stagedPaymentRefs = null;
            stagedLogs = null;
            stagedIdem = null;
        }

        OrderService buildService(User... knownUsers) {
            Map<Integer, User> userMap = new HashMap<>();
            for (User u : knownUsers) {
                userMap.put(u.getId(), u);
            }

            ConnectionProvider cp = () -> {
                FakeConnectionState state = new FakeConnectionState();
                synchronized (connections) {
                    connections.add(state);
                }
                synchronized (txLock) {
                    beginStage();
                }
                return state.asProxy(this::commitStage, this::rollbackStage);
            };

            CartReadRepository cartRepo = new CartReadRepository() {
                @Override
                public List<CartItemView> findCartItemsByUserId(int userId) {
                    synchronized (InMemoryDb.this) {
                        return new ArrayList<>(carts.getOrDefault(userId, List.of()));
                    }
                }

                @Override
                public List<CartItemView> findCartItemsByUserId(Connection conn, int userId) {
                    return new ArrayList<>(stagedCarts.getOrDefault(userId, List.of()));
                }

                @Override
                public int clearCartByUserId(Connection conn, int userId) throws SQLException {
                    if (failOnClearCart) {
                        throw new SQLException("Simulated clear cart failure");
                    }
                    List<CartItemView> removed = stagedCarts.remove(userId);
                    return removed == null ? 0 : removed.size();
                }
            };

            OrderRepository orderRepo = new OrderRepository() {
                @Override
                public Optional<IdempotencyMatch> findByIdempotencyKey(Connection conn, String key) {
                    Integer oid = stagedIdem.get(key);
                    if (oid == null) return Optional.empty();
                    Order o = stagedOrders.get(oid);
                    return o == null ? Optional.empty() : Optional.of(new IdempotencyMatch(oid, o.getUserId()));
                }

                @Override
                public Optional<LockedProduct> lockProductForOrder(Connection conn, int productId) {
                    return Optional.ofNullable(stagedProducts.get(productId));
                }

                @Override
                public boolean deductProductStock(Connection conn, int productId, int quantity) {
                    if (productId == failOnDeductStockProductId) {
                        return false;
                    }
                    LockedProduct p = stagedProducts.get(productId);
                    if (p == null || !p.active() || p.stockQuantity() < quantity) {
                        return false;
                    }
                    stagedProducts.put(productId, new LockedProduct(
                            p.id(), p.name(), p.price(), p.stockQuantity() - quantity, p.active()));
                    return true;
                }

                @Override
                public void insertInventorySaleTransaction(Connection conn, int productId, int quantity, int orderId) {
                    stagedLogs.add("product=" + productId + ",change=" + (-quantity) + ",type=sale,order=" + orderId);
                }

                @Override
                public int insertOrder(Connection conn, int userId, BigDecimal totalAmount, String status,
                                       String shippingAddress, String contactPhone, String idempotencyKey) throws SQLException {
                    if (simulateDuplicateKey1062OnInsertOrder) {
                        simulateDuplicateKey1062OnInsertOrder = false;
                        throw new SQLException("Duplicate entry for key 'idempotency_key'", "23000", 1062);
                    }
                    if (failOnInsertOrder) {
                        throw new SQLException("Simulated order header insert failure");
                    }
                    int oid = orderSeq.incrementAndGet();
                    User u = userMap.get(userId);
                    Order order = new Order(
                            oid, userId,
                            u == null ? "Customer #" + userId : u.getFullName(),
                            u == null ? "" : u.getEmail(),
                            totalAmount, status, shippingAddress, contactPhone, idempotencyKey,
                            null, null, null, Timestamp.from(Instant.now()), List.of()
                    );
                    stagedOrders.put(oid, order);
                    stagedOrderItems.put(oid, new ArrayList<>());
                    if (idempotencyKey != null) {
                        stagedIdem.put(idempotencyKey, oid);
                    }
                    return oid;
                }

                @Override
                public void insertOrderItem(Connection conn, int orderId, int productId, String productName,
                                            BigDecimal unitPrice, int quantity, BigDecimal lineTotal) throws SQLException {
                    orderItemInsertCalls++;
                    if (orderItemInsertCalls == failOnInsertOrderItemCall) {
                        throw new SQLException("Simulated order_item insert failure on call " + orderItemInsertCalls);
                    }
                    OrderItem item = new OrderItem(itemSeq.incrementAndGet(), orderId, productId,
                            productName, unitPrice, quantity, lineTotal);
                    stagedOrderItems.get(orderId).add(item);
                }

                @Override
                public List<Order> findOrdersByUserId(int userId) throws SQLException {
                    if (forceHistorySqlError != null) {
                        throw forceHistorySqlError;
                    }
                    synchronized (InMemoryDb.this) {
                        return orders.values().stream()
                                .filter(o -> o.getUserId() == userId)
                                .sorted(Comparator.comparing(Order::getCreatedAt,
                                                Comparator.nullsLast(Comparator.reverseOrder()))
                                        .thenComparing(Order::getId, Comparator.reverseOrder()))
                                .toList();
                    }
                }

                @Override
                public Optional<Order> findOrderDetailsByIdAndUser(int orderId, int userId) {
                    synchronized (InMemoryDb.this) {
                        Order o = orders.get(orderId);
                        if (o == null || o.getUserId() != userId) return Optional.empty();
                        return Optional.of(hydrate(o, orderItems, paymentMethods, paymentStatuses, paymentRefs));
                    }
                }

                @Override
                public Optional<Order> findOrderDetailsByIdAndUser(Connection conn, int orderId, int userId) {
                    Order o = stagedOrders.get(orderId);
                    if (o == null || o.getUserId() != userId) return Optional.empty();
                    return Optional.of(hydrate(o, stagedOrderItems, stagedPaymentMethods, stagedPaymentStatuses, stagedPaymentRefs));
                }
            };

            PaymentRecordWriter paymentWriter = (conn, orderId, method, status, amount, txRef) -> {
                if (failOnPaymentInsert) {
                    throw new SQLException("Simulated payment insert failure");
                }
                stagedPaymentMethods.put(orderId, method);
                stagedPaymentStatuses.put(orderId, status);
                stagedPaymentRefs.put(orderId, txRef);
            };

            return new OrderService(cp, cartRepo, orderRepo, paymentWriter);
        }

        private Order hydrate(Order o, Map<Integer, List<OrderItem>> itemsMap,
                              Map<Integer, String> pm, Map<Integer, String> ps, Map<Integer, String> refs) {
            return new Order(
                    o.getId(), o.getUserId(), o.getCustomerName(), o.getCustomerEmail(),
                    o.getTotalAmount(), o.getStatus(), o.getShippingAddress(), o.getContactPhone(),
                    o.getIdempotencyKey(),
                    pm.getOrDefault(o.getId(), o.getPaymentMethod()),
                    ps.getOrDefault(o.getId(), o.getPaymentStatus()),
                    refs.getOrDefault(o.getId(), o.getTransactionReference()),
                    o.getCreatedAt(),
                    itemsMap.getOrDefault(o.getId(), List.of())
            );
        }
    }

    private final User alice = new User(1, "Alice Rao", "alice@example.com", "hash", "customer");
    private final User bob = new User(2, "Bob Menon", "bob@example.com", "hash", "customer");

    // -------------------------------------------------------------------------
    // TASK 1: CHECKOUT TESTS
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("1. Successful checkout summary calculates exact BigDecimal subtotal")
    void testCheckoutSummarySuccess() throws Exception {
        InMemoryDb db = new InMemoryDb();
        db.seedProduct(1, "Samsung Mobile", "25000.00", 15, true);
        db.seedProduct(2, "Headphones", "1499.99", 20, true);
        db.seedCartItem(alice.getId(), 1, "Samsung Mobile", "25000.00", 1, 15);
        db.seedCartItem(alice.getId(), 2, "Headphones", "1499.99", 2, 20);

        OrderService service = db.buildService(alice);
        OrderService.CheckoutSummary summary = service.getCheckoutSummary(alice);

        assertFalse(summary.isEmpty());
        assertFalse(summary.hasStockIssues());
        assertEquals(new BigDecimal("27999.98"), summary.subtotal());
        assertEquals(new BigDecimal("0.00"), summary.taxAmount());
        assertEquals(new BigDecimal("27999.98"), summary.grandTotal());
    }

    @Test
    @DisplayName("2. Invalid checkout inputs are rejected before touching database")
    void testInvalidCheckoutValidation() {
        InMemoryDb db = new InMemoryDb();
        OrderService service = db.buildService(alice, bob);

        // Null user
        assertEquals(OrderException.ErrorCode.AUTH_REQUIRED,
                assertThrows(OrderException.class,
                        () -> service.placeOrder(null, new OrderRequest(alice.getId(), "12 Long Street, City", "9876543210", "COD", "k1"))).getCode());

        // Cross-customer order attempt
        OrderException crossErr = assertThrows(OrderException.class,
                () -> service.placeOrder(alice, new OrderRequest(bob.getId(), "12 Long Street, City", "9876543210", "COD", "k1")));
        assertEquals(OrderException.ErrorCode.FORBIDDEN, crossErr.getCode());

        // Short address
        OrderException addrErr = assertThrows(OrderException.class,
                () -> service.placeOrder(alice, new OrderRequest(alice.getId(), "short", "9876543210", "COD", "k2")));
        assertEquals(OrderException.ErrorCode.VALIDATION_ERROR, addrErr.getCode());

        // Invalid phone
        OrderException phoneErr = assertThrows(OrderException.class,
                () -> service.placeOrder(alice, new OrderRequest(alice.getId(), "12 MG Road, Bengaluru", "123", "COD", "k3")));
        assertEquals(OrderException.ErrorCode.VALIDATION_ERROR, phoneErr.getCode());

        // Unsupported payment method
        OrderException payErr = assertThrows(OrderException.class,
                () -> service.placeOrder(alice, new OrderRequest(alice.getId(), "12 MG Road, Bengaluru", "9876543210", "ONLINE", "k4")));
        assertEquals(OrderException.ErrorCode.VALIDATION_ERROR, payErr.getCode());

        assertTrue(db.connections.isEmpty(), "No DB connection should be opened when validation fails");
    }

    @Test
    @DisplayName("3. Empty cart is rejected with EMPTY_CART and no order created")
    void testEmptyCartRejected() {
        InMemoryDb db = new InMemoryDb();
        OrderService service = db.buildService(alice);

        OrderException ex = assertThrows(OrderException.class,
                () -> service.placeOrder(alice, new OrderRequest(alice.getId(), "12 MG Road, Bengaluru", "9876543210", "COD", "empty-1")));
        assertEquals(OrderException.ErrorCode.EMPTY_CART, ex.getCode());
        assertTrue(db.orders.isEmpty());
        assertEquals(1, db.connections.get(0).rollbackCount);
        assertTrue(db.connections.get(0).autoCommit);
        assertTrue(db.connections.get(0).closed);
    }

    // -------------------------------------------------------------------------
    // TASK 2: TRANSACTIONAL ORDER PLACEMENT & ROLLBACK TESTS
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("4. Successful order commits atomically, uses locked DB price, saves COD payment & sale log, clears cart")
    void testSuccessfulOrderTransaction() throws Exception {
        InMemoryDb db = new InMemoryDb();
        // Authoritative DB price is 1500.00 (cart holds stale 0.01 to prove backend recalculation)
        db.seedProduct(1, "Headphones", "1500.00", 10, true);
        db.seedProduct(2, "Charger", "800.00", 3, true);
        db.seedCartItem(alice.getId(), 1, "Headphones", "0.01", 2, 10);
        db.seedCartItem(alice.getId(), 2, "Charger", "0.01", 1, 3);

        OrderService service = db.buildService(alice);
        OrderPlacementResult result = service.placeOrder(alice,
                new OrderRequest(alice.getId(), "42 Indiranagar, Bengaluru 560038", "+91 98765 43210", "COD", "idem-ok-1"));

        assertFalse(result.duplicate());
        Order order = result.order();
        assertEquals(alice.getId(), order.getUserId());
        assertEquals("confirmed", order.getStatus());
        assertEquals("COD", order.getPaymentMethod());
        assertEquals("pending", order.getPaymentStatus());
        assertEquals("COD-ORD-" + order.getId(), order.getTransactionReference());
        assertEquals(new BigDecimal("3800.00"), order.getTotalAmount());
        assertEquals(2, order.getItems().size());
        assertEquals(new BigDecimal("1500.00"), order.getItems().get(0).getUnitPrice());

        // Inventory decremented accurately
        assertEquals(8, db.products.get(1).stockQuantity());
        assertEquals(2, db.products.get(2).stockQuantity());

        // Inventory sale transactions logged for Inventory Management compatibility
        assertEquals(2, db.inventoryLogs.size());

        // Cart cleared
        assertFalse(db.carts.containsKey(alice.getId()));

        // Connection transaction discipline verified
        FakeConnectionState conn = db.connections.get(0);
        assertEquals(1, conn.commitCount);
        assertEquals(0, conn.rollbackCount);
        assertTrue(conn.autoCommit, "autoCommit must be restored in finally");
        assertTrue(conn.closed, "connection must be closed in finally");
    }

    @Test
    @DisplayName("5. Insufficient stock & inactive product reject order with rollback and intact cart")
    void testInsufficientStockAndInactiveRollback() {
        InMemoryDb db = new InMemoryDb();
        db.seedProduct(1, "Mobile Charger", "800.00", 2, true);
        db.seedProduct(2, "Old Case", "300.00", 10, false);
        db.seedCartItem(alice.getId(), 1, "Mobile Charger", "800.00", 5, 10);
        db.seedCartItem(alice.getId(), 2, "Old Case", "300.00", 1, 10);

        OrderService service = db.buildService(alice);
        OrderException ex = assertThrows(OrderException.class,
                () -> service.placeOrder(alice, new OrderRequest(alice.getId(), "42 Indiranagar, Bengaluru", "9876543210", "COD", "idem-stock-1")));

        assertEquals(OrderException.ErrorCode.INSUFFICIENT_STOCK, ex.getCode());
        assertTrue(ex.getMessage().contains("Mobile Charger"));
        assertTrue(ex.getMessage().contains("Old Case"));
        assertTrue(db.orders.isEmpty());
        assertEquals(2, db.products.get(1).stockQuantity());
        assertEquals(2, db.carts.get(alice.getId()).size());
        assertEquals(1, db.connections.get(0).rollbackCount);
        assertEquals(0, db.connections.get(0).commitCount);
        assertTrue(db.connections.get(0).autoCommit);
        assertTrue(db.connections.get(0).closed);
    }

    @Test
    @DisplayName("6. Failure during order header insert rolls back completely")
    void testRollbackOnOrderInsertFailure() {
        InMemoryDb db = new InMemoryDb();
        db.seedProduct(1, "Item A", "500.00", 10, true);
        db.seedCartItem(alice.getId(), 1, "Item A", "500.00", 2, 10);
        db.failOnInsertOrder = true;

        OrderService service = db.buildService(alice);
        OrderException ex = assertThrows(OrderException.class,
                () -> service.placeOrder(alice, new OrderRequest(alice.getId(), "42 Indiranagar, Bengaluru", "9876543210", "COD", "idem-fail-1")));
        assertEquals(OrderException.ErrorCode.DATABASE_ERROR, ex.getCode());
        assertTrue(db.orders.isEmpty());
        assertEquals(10, db.products.get(1).stockQuantity());
        assertEquals(1, db.carts.get(alice.getId()).size());
        assertEquals(1, db.connections.get(0).rollbackCount);
    }

    @Test
    @DisplayName("7. Failure on second order_item rolls back order header AND first item's stock deduction")
    void testRollbackOnOrderItemFailure() {
        InMemoryDb db = new InMemoryDb();
        db.seedProduct(1, "Item A", "500.00", 10, true);
        db.seedProduct(2, "Item B", "300.00", 8, true);
        db.seedCartItem(alice.getId(), 1, "Item A", "500.00", 2, 10);
        db.seedCartItem(alice.getId(), 2, "Item B", "300.00", 3, 8);
        db.failOnInsertOrderItemCall = 2;

        OrderService service = db.buildService(alice);
        OrderException ex = assertThrows(OrderException.class,
                () -> service.placeOrder(alice, new OrderRequest(alice.getId(), "42 Indiranagar, Bengaluru", "9876543210", "COD", "idem-fail-2")));

        assertEquals(OrderException.ErrorCode.DATABASE_ERROR, ex.getCode());
        assertTrue(db.orders.isEmpty());
        assertTrue(db.orderItems.isEmpty());
        assertTrue(db.inventoryLogs.isEmpty());
        assertEquals(10, db.products.get(1).stockQuantity());
        assertEquals(8, db.products.get(2).stockQuantity());
        assertEquals(2, db.carts.get(alice.getId()).size());
        assertEquals(1, db.connections.get(0).rollbackCount);
        assertEquals(0, db.connections.get(0).commitCount);
    }

    @Test
    @DisplayName("8. Conditional stock update failure on second item rolls back first item and order")
    void testRollbackOnStockUpdateFailure() {
        InMemoryDb db = new InMemoryDb();
        db.seedProduct(1, "Item A", "500.00", 10, true);
        db.seedProduct(2, "Item B", "300.00", 8, true);
        db.seedCartItem(alice.getId(), 1, "Item A", "500.00", 2, 10);
        db.seedCartItem(alice.getId(), 2, "Item B", "300.00", 3, 8);
        db.failOnDeductStockProductId = 2;

        OrderService service = db.buildService(alice);
        OrderException ex = assertThrows(OrderException.class,
                () -> service.placeOrder(alice, new OrderRequest(alice.getId(), "42 Indiranagar, Bengaluru", "9876543210", "COD", "idem-fail-3")));

        assertEquals(OrderException.ErrorCode.INSUFFICIENT_STOCK, ex.getCode());
        assertTrue(db.orders.isEmpty());
        assertEquals(10, db.products.get(1).stockQuantity());
        assertEquals(8, db.products.get(2).stockQuantity());
        assertEquals(2, db.carts.get(alice.getId()).size());
        assertEquals(1, db.connections.get(0).rollbackCount);
    }

    @Test
    @DisplayName("9. Failure on payment insert or cart clearing rolls back entire transaction")
    void testRollbackOnPaymentAndCartClearFailure() {
        InMemoryDb db = new InMemoryDb();
        db.seedProduct(1, "Item A", "500.00", 10, true);
        db.seedCartItem(alice.getId(), 1, "Item A", "500.00", 2, 10);
        db.failOnPaymentInsert = true;

        OrderService service = db.buildService(alice);
        assertEquals(OrderException.ErrorCode.DATABASE_ERROR,
                assertThrows(OrderException.class,
                        () -> service.placeOrder(alice, new OrderRequest(alice.getId(), "42 Indiranagar, Bengaluru", "9876543210", "COD", "idem-pay-fail"))).getCode());
        assertTrue(db.orders.isEmpty());
        assertEquals(10, db.products.get(1).stockQuantity());
        assertEquals(1, db.carts.get(alice.getId()).size());

        db.failOnPaymentInsert = false;
        db.failOnClearCart = true;
        assertEquals(OrderException.ErrorCode.DATABASE_ERROR,
                assertThrows(OrderException.class,
                        () -> service.placeOrder(alice, new OrderRequest(alice.getId(), "42 Indiranagar, Bengaluru", "9876543210", "COD", "idem-clear-fail"))).getCode());
        assertTrue(db.orders.isEmpty());
        assertEquals(10, db.products.get(1).stockQuantity());
        assertEquals(1, db.carts.get(alice.getId()).size());
    }

    @Test
    @DisplayName("10. Duplicate order prevention via idempotency key (pre-check, 1062 race, and cross-user guard)")
    void testIdempotencyPreventsDuplicateOrders() throws Exception {
        InMemoryDb db = new InMemoryDb();
        db.seedProduct(1, "iPhone", "60000.00", 10, true);
        db.seedCartItem(alice.getId(), 1, "iPhone", "60000.00", 1, 10);

        OrderService service = db.buildService(alice, bob);
        OrderRequest req = new OrderRequest(alice.getId(), "42 Indiranagar, Bengaluru", "9876543210", "COD", "idem-unique-key");

        OrderPlacementResult first = service.placeOrder(alice, req);
        assertFalse(first.duplicate());
        assertEquals(9, db.products.get(1).stockQuantity());

        // Retry same submission -> returns existing order, stock untouched
        OrderPlacementResult retry = service.placeOrder(alice, req);
        assertTrue(retry.duplicate());
        assertEquals(first.order().getId(), retry.order().getId());
        assertEquals(9, db.products.get(1).stockQuantity());
        assertEquals(1, db.orders.size());

        // Another user attempting to reuse Alice's key is blocked
        db.seedCartItem(bob.getId(), 1, "iPhone", "60000.00", 1, 9);
        OrderException crossErr = assertThrows(OrderException.class,
                () -> service.placeOrder(bob, new OrderRequest(bob.getId(), "12 Park Street, Kolkata", "9123456789", "COD", "idem-unique-key")));
        assertEquals(OrderException.ErrorCode.FORBIDDEN, crossErr.getCode());

        // Race simulating MySQL error 1062 on insert recovers existing order safely
        db.seedCartItem(alice.getId(), 1, "iPhone", "60000.00", 1, 9);
        db.simulateDuplicateKey1062OnInsertOrder = true;
        OrderService raceService = new OrderService(
                () -> {
                    FakeConnectionState st = new FakeConnectionState();
                    db.beginStage();
                    return st.asProxy(db::commitStage, db::rollbackStage);
                },
                new CartReadRepository() {
                    @Override public List<CartItemView> findCartItemsByUserId(int u) { return List.of(); }
                    @Override public List<CartItemView> findCartItemsByUserId(Connection c, int u) { return List.of(new CartItemView(1, 1, "SKU-1", "iPhone", new BigDecimal("60000.00"), 1, 9, true, true)); }
                    @Override public int clearCartByUserId(Connection c, int u) { return 1; }
                },
                new OrderRepository() {
                    private boolean firstCheck = true;
                    @Override public Optional<IdempotencyMatch> findByIdempotencyKey(Connection c, String k) {
                        if (firstCheck) { firstCheck = false; return Optional.empty(); }
                        return Optional.of(new IdempotencyMatch(first.order().getId(), alice.getId()));
                    }
                    @Override public Optional<LockedProduct> lockProductForOrder(Connection c, int id) { return Optional.of(db.products.get(1)); }
                    @Override public boolean deductProductStock(Connection c, int id, int q) { return true; }
                    @Override public void insertInventorySaleTransaction(Connection c, int id, int q, int oid) {}
                    @Override public int insertOrder(Connection c, int u, BigDecimal t, String s, String a, String ph, String k) throws SQLException {
                        throw new SQLException("Duplicate entry", "23000", 1062);
                    }
                    @Override public void insertOrderItem(Connection c, int o, int p, String n, BigDecimal up, int q, BigDecimal lt) {}
                    @Override public List<Order> findOrdersByUserId(int u) { return List.of(); }
                    @Override public Optional<Order> findOrderDetailsByIdAndUser(int oid, int u) { return Optional.empty(); }
                    @Override public Optional<Order> findOrderDetailsByIdAndUser(Connection c, int oid, int u) {
                        return Optional.of(first.order());
                    }
                },
                (c, oid, m, s, a, r) -> {}
        );
        OrderPlacementResult recovered = raceService.placeOrder(alice, req);
        assertTrue(recovered.duplicate());
        assertEquals(first.order().getId(), recovered.order().getId());
    }

    @Test
    @DisplayName("11. Concurrent orders competing for limited stock never oversell below zero")
    void testConcurrentOrdersPreventOversell() throws Exception {
        InMemoryDb db = new InMemoryDb();
        db.seedProduct(1, "Limited Laptop", "45000.00", 5, true);
        db.seedCartItem(alice.getId(), 1, "Limited Laptop", "45000.00", 3, 5);
        db.seedCartItem(bob.getId(), 1, "Limited Laptop", "45000.00", 3, 5);

        // Serialize transaction lock to emulate InnoDB row-level FOR UPDATE locking
        final Object rowLock = new Object();
        OrderService base = db.buildService(alice, bob);
        OrderService serializedService = new OrderService(
                () -> {
                    FakeConnectionState state = new FakeConnectionState();
                    synchronized (rowLock) {
                        db.beginStage();
                    }
                    return state.asProxy(db::commitStage, db::rollbackStage);
                },
                new CartReadRepository() {
                    @Override public List<CartItemView> findCartItemsByUserId(int u) { return db.carts.getOrDefault(u, List.of()); }
                    @Override public List<CartItemView> findCartItemsByUserId(Connection c, int u) { return new ArrayList<>(db.carts.getOrDefault(u, List.of())); }
                    @Override public int clearCartByUserId(Connection c, int u) { db.stagedCarts.remove(u); return 1; }
                },
                new OrderRepository() {
                    @Override public Optional<IdempotencyMatch> findByIdempotencyKey(Connection c, String k) { return Optional.empty(); }
                    @Override public Optional<LockedProduct> lockProductForOrder(Connection c, int pid) { return Optional.ofNullable(db.stagedProducts.get(pid)); }
                    @Override public boolean deductProductStock(Connection c, int pid, int qty) {
                        OrderRepository.LockedProduct p = db.stagedProducts.get(pid);
                        if (p == null || p.stockQuantity() < qty) return false;
                        db.stagedProducts.put(pid, new LockedProduct(p.id(), p.name(), p.price(), p.stockQuantity() - qty, p.active()));
                        return true;
                    }
                    @Override public void insertInventorySaleTransaction(Connection c, int pid, int qty, int oid) {
                        db.stagedLogs.add("sale:" + pid + ":" + qty);
                    }
                    @Override public int insertOrder(Connection c, int u, BigDecimal t, String s, String a, String ph, String k) {
                        int oid = db.orderSeq.incrementAndGet();
                        db.stagedOrders.put(oid, new Order(oid, u, "U" + u, "", t, s, a, ph, k, "COD", "pending", "COD-ORD-" + oid, Timestamp.from(Instant.now()), List.of()));
                        db.stagedOrderItems.put(oid, new ArrayList<>());
                        return oid;
                    }
                    @Override public void insertOrderItem(Connection c, int oid, int pid, String n, BigDecimal up, int q, BigDecimal lt) {
                        db.stagedOrderItems.get(oid).add(new OrderItem(db.itemSeq.incrementAndGet(), oid, pid, n, up, q, lt));
                    }
                    @Override public List<Order> findOrdersByUserId(int u) { return List.of(); }
                    @Override public Optional<Order> findOrderDetailsByIdAndUser(int oid, int u) { return Optional.empty(); }
                    @Override public Optional<Order> findOrderDetailsByIdAndUser(Connection c, int oid, int u) {
                        return Optional.ofNullable(db.stagedOrders.get(oid));
                    }
                },
                (c, oid, m, s, a, r) -> {}
        );
        assertNotNull(base);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        final Object serviceLock = new Object();

        Future<String> f1 = pool.submit(() -> {
            start.await();
            synchronized (serviceLock) {
                try {
                    serializedService.placeOrder(alice, new OrderRequest(alice.getId(), "42 Indiranagar, Bengaluru", "9876543210", "COD", "c1"));
                    return "OK";
                } catch (OrderException ex) {
                    return ex.getCode().name();
                }
            }
        });
        Future<String> f2 = pool.submit(() -> {
            start.await();
            synchronized (serviceLock) {
                try {
                    serializedService.placeOrder(bob, new OrderRequest(bob.getId(), "12 Park Street, Kolkata", "9123456789", "COD", "c2"));
                    return "OK";
                } catch (OrderException ex) {
                    return ex.getCode().name();
                }
            }
        });

        start.countDown();
        List<String> outcomes = List.of(f1.get(), f2.get()).stream().sorted().toList();
        pool.shutdown();

        assertEquals(List.of("INSUFFICIENT_STOCK", "OK"), outcomes);
        assertEquals(2, db.products.get(1).stockQuantity(), "Stock must never go negative");
        assertEquals(1, db.orders.size());
        assertEquals(1, db.carts.size(), "Losing customer's cart must remain intact");
    }

    // -------------------------------------------------------------------------
    // TASK 3 & TASK 4: ORDER HISTORY & ORDER DETAILS TESTS
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("12. Order history returns only logged-in customer's orders sorted newest first & handles empty/DB errors")
    void testOrderHistoryIsolationSortingAndErrors() throws Exception {
        InMemoryDb db = new InMemoryDb();
        Order oOld = new Order(10, alice.getId(), alice.getFullName(), alice.getEmail(),
                new BigDecimal("1000.00"), "delivered", "Addr 1", "9876543210", null,
                "COD", "paid", "COD-ORD-10", Timestamp.from(Instant.parse("2026-01-01T10:00:00Z")), List.of());
        Order oNew = new Order(11, alice.getId(), alice.getFullName(), alice.getEmail(),
                new BigDecimal("2500.00"), "confirmed", "Addr 1", "9876543210", null,
                "COD", "pending", "COD-ORD-11", Timestamp.from(Instant.parse("2026-01-05T15:30:00Z")), List.of());
        Order oBob = new Order(12, bob.getId(), bob.getFullName(), bob.getEmail(),
                new BigDecimal("9999.00"), "confirmed", "Addr 2", "9123456789", null,
                "COD", "pending", "COD-ORD-12", Timestamp.from(Instant.parse("2026-01-06T09:00:00Z")), List.of());

        db.seedOrder(oOld);
        db.seedOrder(oNew);
        db.seedOrder(oBob);

        OrderService service = db.buildService(alice, bob);

        List<Order> aliceHistory = service.getOrderHistory(alice);
        assertEquals(List.of(11, 10), aliceHistory.stream().map(Order::getId).toList());

        User charlie = new User(3, "Charlie Das", "charlie@example.com", "hash", "customer");
        assertTrue(service.getOrderHistory(charlie).isEmpty());

        assertEquals(OrderException.ErrorCode.AUTH_REQUIRED,
                assertThrows(OrderException.class, () -> service.getOrderHistory(null)).getCode());

        db.forceHistorySqlError = new SQLException("Connection refused");
        assertEquals(OrderException.ErrorCode.DATABASE_ERROR,
                assertThrows(OrderException.class, () -> service.getOrderHistory(alice)).getCode());
    }

    @Test
    @DisplayName("13. Order details enforces ownership and protects immutable item list")
    void testOrderDetailsOwnershipAndValidation() throws Exception {
        InMemoryDb db = new InMemoryDb();
        db.seedProduct(1, "Headphones", "1500.00", 10, true);
        db.seedCartItem(alice.getId(), 1, "Headphones", "1500.00", 2, 10);

        OrderService service = db.buildService(alice, bob);
        int orderId = service.placeOrder(alice,
                new OrderRequest(alice.getId(), "42 Indiranagar, Bengaluru", "9876543210", "COD", "det-key-1"))
                .order().getId();

        // Owner sees full details
        Order details = service.getOrderDetails(alice, orderId);
        assertEquals(orderId, details.getId());
        assertEquals(new BigDecimal("3000.00"), details.getItemsSubtotal());
        assertEquals(new BigDecimal("3000.00"), details.getTotalAmount());
        assertEquals(1, details.getItems().size());
        assertThrows(UnsupportedOperationException.class, () -> details.getItems().add(null));

        // Bob CANNOT view Alice's order
        OrderException unauth = assertThrows(OrderException.class, () -> service.getOrderDetails(bob, orderId));
        assertEquals(OrderException.ErrorCode.NOT_FOUND, unauth.getCode());

        // Invalid order IDs rejected
        assertEquals(OrderException.ErrorCode.VALIDATION_ERROR,
                assertThrows(OrderException.class, () -> service.getOrderDetails(alice, 0)).getCode());
        assertEquals(OrderException.ErrorCode.NOT_FOUND,
                assertThrows(OrderException.class, () -> service.getOrderDetails(alice, 99999)).getCode());
    }

    @Test
    @DisplayName("14. Missing column SQL error (1054) gives clear migration guidance")
    void testMissingMigrationErrorMessage() {
        InMemoryDb db = new InMemoryDb();
        db.forceHistorySqlError = new SQLException("Unknown column 'o.contact_phone'", "42S22", 1054);
        OrderService service = db.buildService(alice);

        OrderException ex = assertThrows(OrderException.class, () -> service.getOrderHistory(alice));
        assertEquals(OrderException.ErrorCode.DATABASE_ERROR, ex.getCode());
        assertTrue(ex.getMessage().contains("001_checkout_order_management.sql"));
    }

    @Test
    @DisplayName("15. CurrencyUtil formats BigDecimal cleanly in INR with HALF_UP rounding")
    void testCurrencyFormatting() {
        assertEquals("₹25,000.00", CurrencyUtil.format(new BigDecimal("25000")));
        assertEquals("₹1,499.56", CurrencyUtil.format(new BigDecimal("1499.555")));
        assertEquals("₹0.00", CurrencyUtil.format(null));
    }
}
