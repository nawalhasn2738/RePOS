package repos.refactoring;

import java.awt.*;
import java.lang.reflect.*;
import java.math.BigDecimal;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.List;
import java.util.logging.Logger;
import javax.swing.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.bootstrap.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.gui.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.gui.checkout.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.service.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.product.Product;
import sg.edu.nus.iss.se24_2ft.unit1.ca.transaction.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.config.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.CategoryRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.ProductRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.MemberRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.DiscountRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.TransactionRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork;

/** Real Swing/service/UnitOfWork tests with controlled boundaries; not a live PostgreSQL test. */
public final class DatabaseBindingTests {
    private static int passed;
    private interface Checked { void run() throws Exception; }
    private static void test(String name, Checked action) throws Exception {
        action.run(); passed++; System.out.println("PASS " + name);
    }
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
    private static void rejects(Checked action) throws Exception {
        try { action.run(); } catch (RuntimeException expected) { return; }
        throw new AssertionError("Expected failure");
    }

    public static void main(String[] args) throws Exception {
        test("Database is default; legacy requires explicit selection; unknown modes fail", () -> {
            check(!StoreContext.legacyMode(new String[0]));
            check(StoreContext.legacyMode(new String[]{"--legacy"}));
            rejects(() -> StoreContext.legacyMode(new String[]{"--typo"}));
        });
        test("Unavailable database fails composition without constructing file managers", () -> {
            try {
                StoreContext.database(new DatabaseConfig("jdbc:repos-unavailable:test", "fixture", "fixture"));
                throw new AssertionError();
            } catch (IllegalStateException expected) {
                check(expected.getMessage().contains("No file fallback"));
            }
        });
        test("Argon2id credentials accept correct password and reject wrong password", () -> {
            byte[] salt = new byte[16]; Arrays.fill(salt, (byte) 7);
            byte[] hash = Argon2Credentials.derive("fixture-only".toCharArray(), salt, 19, 19456, 2, 1);
            StaffRepository.CredentialRecord record = new StaffRepository.CredentialRecord(
                    1, "fixture", "ARGON2ID", 19, 19456, 2, 1, salt, hash);
            check(Argon2Credentials.verify(record, "fixture-only"));
            check(!Argon2Credentials.verify(record, "wrong"));
        });
        test("Production policy rounds money and preserves earning/redemption rules", () -> {
            MemberRecord member = new MemberRecord("M1", "Member", 10, "KNOWN", true, 2);
            StoreCheckoutPolicy policy = new StoreCheckoutPolicy(Collections.singletonList(
                    new DiscountRecord("MEMBER_FIRST", "First", null, null, new BigDecimal("10"), true, 0)), LocalDate.now());
            CheckoutCommand command = command(CustomerType.MEMBER, "M1", 1, new BigDecimal("20"));
            CheckoutPolicy.CheckoutAmounts amounts = policy.calculateAmounts(
                    Collections.singletonList(product()), command, member);
            check(amounts.getTotalAmount().compareTo(new BigDecimal("18.00")) == 0);
            CheckoutPolicy.LoyaltyDecision loyalty = policy.calculateLoyalty(command, member, amounts.getTotalAmount());
            check(loyalty.getEarnedPoints() == 2 && loyalty.getRedeemedValue().intValueExact() == 5);
            rejects(() -> policy.calculateLoyalty(command,
                    new MemberRecord("M1", "Member", null, "UNKNOWN", null, 2), amounts.getTotalAmount()));
        });
        Throwable[] failure = {null};
        SwingUtilities.invokeAndWait(() -> {
            try { swingBindings(); } catch (Throwable error) { failure[0] = error; }
        });
        if (failure[0] != null) throw new AssertionError("Swing binding tests", failure[0]);
        transactionTests();
        System.out.println("RESULT: " + passed + " database composition/binding tests passed; 0 failed (no live PostgreSQL)");
    }

    private static void swingBindings() throws Exception {
        test("Discount save failures are displayed without escaping the action or clearing input", () -> {
            String[] message = {null};
            DiscountPanel panel = new DiscountPanel() {
                @Override protected void showSaveError(String value) { message[0] = value; }
            };
            panel.addDiscountPanelListener(d -> { throw new IllegalArgumentException("Database operation failed"); });
            fill(panel, "SALE", "Sale", "ALWAYS", "ALWAYS", "10");
            click(panel, "Add");
            check("Database operation failed".equals(message[0]));
            check("SALE".equals(components(panel, JTextField.class).get(0).getText()));
        });
        test("Database history rebinds on new composition; date filtering preserves Singapore dates across host zones", () -> {
            TimeZone original = TimeZone.getDefault();
            try {
                TimeZone.setDefault(TimeZone.getTimeZone("Asia/Karachi"));
                RecordingStore persisted = new RecordingStore();
                persisted.historyRows = Collections.singletonList(new HistoryRow(1, 1, "MUG/1", "Saved mug", "Description",
                        CustomerType.PUBLIC, null, 1, DatePrecision.TIMESTAMP, null,
                        OffsetDateTime.parse("2016-01-01T16:30:00Z"), BigDecimal.TEN, BigDecimal.TEN));
                for (int restart = 0; restart < 2; restart++) {
                    try (StoreFeatures features = new StoreFeatures(StoreContext.using(persisted))) {
                        Component report = features.panels().get("Reports");
                        JTable history = components(report, JTable.class).stream().filter(t -> t.getColumnCount() == 7).findFirst().get();
                        check(history.getRowCount() == 1);
                        check("2016-01-02".equals(sg.edu.nus.iss.se24_2ft.unit1.ca.util.Util.formatDateOrDefault((java.util.Date) history.getValueAt(0, 6), null)));
                        java.util.List<JFormattedTextField> dates = components(report, JFormattedTextField.class);
                        java.util.Date day = java.util.Date.from(LocalDate.of(2016, 1, 2).atStartOfDay(ZoneId.systemDefault()).toInstant());
                        dates.get(0).setValue(day); dates.get(1).setValue(day); click(report, "Get Report"); check(history.getRowCount() == 1);
                        day = java.util.Date.from(LocalDate.of(2017, 1, 2).atStartOfDay(ZoneId.systemDefault()).toInstant());
                        dates.get(0).setValue(day); dates.get(1).setValue(day); click(report, "Get Report"); check(history.getRowCount() == 0);
                    }
                }
            } finally { TimeZone.setDefault(original); }
        });
        RecordingStore store = new RecordingStore();
        StoreContext context = StoreContext.using(store);
        try (StoreFeatures features = new StoreFeatures(context)) {
            test("Database composition builds all seven existing panels with service data", () -> {
                check(context.isDatabase() && context.service() == store);
                check(features.panels().size() == 7 && store.reads >= 5);
            });
            test("Database payment preview uses service rounding and accepts exact-cent tender", () -> {
                CheckoutPanel panel = (CheckoutPanel) features.panels().get("Checkout");
                Field field = CheckoutPanel.class.getDeclaredField("transaction"); field.setAccessible(true);
                Transaction transaction = (Transaction) field.get(panel);
                transaction.addTransactionItem(new TransactionItem(Product.snapshot("MUG/ROUND", "Mug", "Rounding", 5, 1.05, 0, 1), 1));
                transaction.setDiscount(sg.edu.nus.iss.se24_2ft.unit1.ca.discount.Discount.snapshot("SALE", "Sale", null, -1, 10, false));
                transaction.setPayment(0.94);
                check(BigDecimal.valueOf(transaction.getSubtotalAfterDiscount()).compareTo(new BigDecimal("0.94")) == 0);
                check(transaction.getBalance() == 0);
            });
            test("Real category and member Add buttons call services and refresh report models", () -> {
                Component category = features.panels().get("New Category");
                fill(category, "NEW", "New category"); click(category, "Add");
                Component member = features.panels().get("New Member");
                fill(member, "M2", "New member"); click(member, "Add");
                check(store.categoryAdds == 1 && store.memberAdds == 1 && store.reads >= 15);
            });
            test("Product, discount and replenishment listeners call service operations", () -> {
                ProductPanel product = (ProductPanel) features.panels().get("New Product");
                for (ProductPanelListener l : DatabaseBindingTests.<ProductPanelListener>listeners(product, "productPanelListenerList"))
                    l.addProductRequested("MUG", new Product("New mug", "Description", 1, 4.50, 123, 2, 5));
                DiscountPanel discount = (DiscountPanel) features.panels().get("Discount");
                for (DiscountPanelListener l : DatabaseBindingTests.<DiscountPanelListener>listeners(discount, "discountPanelListenerList"))
                    l.addDiscountRequested(new sg.edu.nus.iss.se24_2ft.unit1.ca.discount.Discount(
                            "SALE", "Sale", null, -1, 10, false));
                InventoryPanel inventory = (InventoryPanel) features.panels().get("Inventory");
                for (InventoryPanelListener l : DatabaseBindingTests.<InventoryPanelListener>listeners(inventory, "inventoryPanelListenerList"))
                    l.purchaseOrderRequested(Collections.singletonList(0));
                check(store.productAdds == 1 && store.discountAdds == 1);
                check(store.replenished.equals(Collections.singletonList("MUG/1")));
            });
            test("Checkout callback persists through service and applies committed receipt", () -> {
                CheckoutPanel panel = (CheckoutPanel) features.panels().get("Checkout");
                Transaction transaction = basket();
                List<CheckoutPanelListener> listeners = listeners(panel, "checkoutPanelListenerList");
                listeners.get(0).addTransactionRequested(transaction);
                check(store.checkoutCalls == 1 && transaction.getId() == 42 && transaction.getSubtotal() == 20);
                check(transaction.getDate() != null);
            });
            test("Failed checkout callback propagates failure and reuses command ID on retry", () -> {
                CheckoutPanel panel = (CheckoutPanel) features.panels().get("Checkout");
                Transaction transaction = basket();
                List<CheckoutPanelListener> listeners = listeners(panel, "checkoutPanelListenerList");
                store.failCheckout = true;
                rejects(() -> listeners.get(0).addTransactionRequested(transaction));
                UUID firstId = store.lastCommand.getCommandId();
                store.failCheckout = false;
                listeners.get(0).addTransactionRequested(transaction);
                check(firstId.equals(store.lastCommand.getCommandId()));
            });
            test("Committed receipt snapshots refresh stock and loyalty balances from service data", () -> {
                CheckoutPanel panel = (CheckoutPanel) features.panels().get("Checkout");
                Transaction transaction = basket();
                transaction.setCustomer(sg.edu.nus.iss.se24_2ft.unit1.ca.customer.member.Member.snapshot("M1", "Member", 10));
                List<CheckoutPanelListener> listeners = listeners(panel, "checkoutPanelListenerList");
                listeners.get(0).addTransactionRequested(transaction);
                check(((sg.edu.nus.iss.se24_2ft.unit1.ca.customer.member.Member) transaction.getCustomer()).getLoyaltyPoint() == 12);
                check(transaction.getTransactionItemList().get(0).getProduct().getQuantity() == 5);
                check("Persisted mug".equals(transaction.getTransactionItemList().get(0).getProduct().getName()));
            });
            test("Unresolved UI checkout retries without reopening payment or recomputing its discount", () -> {
                CheckoutPanel panel = (CheckoutPanel) features.panels().get("Checkout");
                Field retry = CheckoutPanel.class.getDeclaredField("retryPending"); retry.setAccessible(true);
                retry.setBoolean(panel, true);
                int before = store.checkoutCalls;
                JButton proceed = components(panel, JButton.class).stream()
                        .filter(b -> "Proceed to Payment".equals(b.getText())).findFirst().get();
                proceed.setEnabled(true);
                // Success notification is a native dialog; stop there in the headless test.
                try { proceed.doClick(); throw new AssertionError("Expected native success dialog"); }
                catch (HeadlessException expected) { }
                check(store.checkoutCalls == before + 1);
                check("SALE".equals(store.lastCommand.getDiscountCode()));
                check(!retry.getBoolean(panel));
            });
        }
    }

    private static void transactionTests() throws Exception {
        StubDriver driver = new StubDriver(); DriverManager.registerDriver(driver);
        try {
            test("Category service enforces recovered ID length and duplicate checks before insertion", () -> {
                driver.events.clear(); Repositories repos = new Repositories(driver.events);
                rejects(() -> repos.service().addCategory(new NewCategory("LONG", "Invalid")));
                rejects(() -> repos.service().addCategory(new NewCategory("MUG", "Duplicate")));
                check(!driver.events.contains("category"));
                repos.service().addCategory(new NewCategory("NEW", "New category"));
                check(driver.events.contains("category"));
            });
            test("Product service rejects missing categories and duplicate barcodes before insertion", () -> {
                driver.events.clear(); Repositories repos = new Repositories(driver.events);
                NewProduct input = new NewProduct("pending", "MUG", "Mug", "Description", 1,
                        new BigDecimal("4.50"), "00123", 2, 5);
                rejects(() -> repos.service().addProduct("BAD", input));
                rejects(() -> repos.service().addProduct("MUG", input));
                check(!driver.events.contains("product"));
            });
            test("Product service allocates an unused ID and inserts through the existing repository", () -> {
                driver.events.clear(); Repositories repos = new Repositories(driver.events);
                repos.service().addProduct(" MUG ", new NewProduct("pending", "MUG", "Mug", "Description", 1,
                        new BigDecimal("4.50"), "NEW-BARCODE", 2, 5));
                check("MUG/2".equals(repos.insertedProduct.getId()));
                check(driver.events.equals(Arrays.asList("product", "receipt", "commit")));
            });
            test("Member service rejects duplicates and inserts a new member through the repository", () -> {
                driver.events.clear(); Repositories repos = new Repositories(driver.events);
                rejects(() -> repos.service().addMember(new NewMember("M1", "Duplicate", 0, true)));
                check(!driver.events.contains("member"));
                repos.service().addMember(new NewMember("M2", "New member", 0, true));
                check(driver.events.contains("member"));
            });
            test("Discount service rejects duplicates and inserts accepted definitions through the repository", () -> {
                driver.events.clear(); Repositories repos = new Repositories(driver.events);
                rejects(() -> repos.service().addDiscount(new NewDiscount("SALE", "Duplicate", null, null, BigDecimal.TEN, false)));
                check(!driver.events.contains("discount"));
                repos.service().addDiscount(new NewDiscount("NEW", "New discount", null, null, BigDecimal.TEN, false));
                check(driver.events.contains("discount"));
            });
            test("Database factory composes the actual JDBC-backed application service", () -> {
                StoreContext context = StoreContext.database(new DatabaseConfig("jdbc:repos-stub:test", "fixture", "fixture"));
                check(context.isDatabase() && context.service() instanceof PostgresStoreService);
            });
            test("Checkout orchestrates sale, stock and loyalty in one UnitOfWork transaction", () -> {
                driver.events.clear(); Repositories repos = new Repositories(driver.events);
                SaleSnapshot sale = repos.service().checkout(command(CustomerType.MEMBER, "M1", 1, new BigDecimal("20")));
                check(sale.getSaleId() == 42);
                check(driver.events.equals(Arrays.asList("stock", "sale", "loyalty", "receipt", "commit")));
                check(repos.sameSession && repos.loyaltyVersion == 2);
            });
            test("Stock conflict rolls back without writing sale, loyalty or receipt", () -> {
                driver.events.clear(); Repositories repos = new Repositories(driver.events); repos.stockConflict = true;
                rejects(() -> repos.service().checkout(command(CustomerType.MEMBER, "M1", 0, new BigDecimal("20"))));
                check(driver.events.equals(Arrays.asList("stock", "rollback")));
            });
            test("Loyalty conflict rolls back the enclosing sale and stock transaction", () -> {
                driver.events.clear(); Repositories repos = new Repositories(driver.events); repos.loyaltyConflict = true;
                rejects(() -> repos.service().checkout(command(CustomerType.MEMBER, "M1", 0, new BigDecimal("20"))));
                check(driver.events.equals(Arrays.asList("stock", "sale", "loyalty", "rollback")));
            });
            test("Insufficient payment makes no mutations", () -> {
                driver.events.clear(); Repositories repos = new Repositories(driver.events);
                rejects(() -> repos.service().checkout(command(CustomerType.PUBLIC, null, 0, BigDecimal.ZERO)));
                check(driver.events.equals(Collections.singletonList("rollback")));
            });
            test("Duplicate product lines are consolidated before repository insertion", () -> {
                driver.events.clear(); Repositories repos = new Repositories(driver.events);
                CheckoutCommand command = new CheckoutCommand(UUID.randomUUID(), CustomerType.PUBLIC, null,
                        Arrays.asList(new CheckoutCommand.Line("MUG/1", 1), new CheckoutCommand.Line("MUG/1", 1)),
                        null, 0, new BigDecimal("40"));
                repos.service().checkout(command);
                check(repos.insertedLines.size() == 1 && repos.insertedLines.get(0).getQuantity() == 2);
            });
        } finally { DriverManager.deregisterDriver(driver); }
    }

    private static ProductRecord product() {
        return new ProductRecord("MUG/1", "MUG", "Mug", "Description", 5,
                new BigDecimal("20.00"), "00123", 5, 4, 3);
    }
    private static CheckoutCommand command(CustomerType type, String member, int points, BigDecimal payment) {
        return new CheckoutCommand(UUID.randomUUID(), type, member,
                Collections.singletonList(new CheckoutCommand.Line("MUG/1", 1)), null, points, payment);
    }
    private static Transaction basket() {
        Transaction transaction = new Transaction();
        transaction.addTransactionItem(new TransactionItem(Product.snapshot("MUG/1", "Mug", "Description", 5, 20, 5, 4), 1));
        transaction.setPayment(20); return transaction;
    }
    private static SaleSnapshot snapshot(long id, NewSale sale, List<NewSaleLine> lines) {
        return new SaleSnapshot(id, sale.getCustomerType(), sale.getMemberId(), DatePrecision.TIMESTAMP, null,
                sale.getOccurredAt(), sale.getSubtotal(), sale.getDiscountCode(), sale.getDiscountPercent(),
                sale.getDiscountAmount(), sale.getTotalAmount(), sale.getPaymentAmount(), sale.getRedeemedPoints(),
                sale.getRedeemedValue(), sale.getEarnedPoints(), lines);
    }

    private static final class RecordingStore implements StoreService {
        int reads, categoryAdds, memberAdds, productAdds, discountAdds, checkoutCalls;
        List<HistoryRow> historyRows = Collections.emptyList();
        boolean failCheckout; CheckoutCommand lastCommand; List<String> replenished;
        public List<CategoryRecord> categories() { reads++; return Collections.singletonList(new CategoryRecord("MUG", "Mugs")); }
        public List<ProductRecord> products() { reads++; return Collections.singletonList(product()); }
        public List<MemberRecord> members() {
            reads++; return Collections.singletonList(new MemberRecord("M1", "Member", 12, "KNOWN", false, 1));
        }
        public List<DiscountRecord> discounts() { reads++; return Collections.emptyList(); }
        public List<HistoryRow> history() { reads++; return historyRows; }
        public void addCategory(NewCategory value) { check(value.getId().equals("NEW")); categoryAdds++; }
        public void addProduct(String id, NewProduct value) { check(id.equals("MUG")); productAdds++; }
        public void addMember(NewMember value) { check(value.getId().equals("M2") && value.hasKnownBalance()); memberAdds++; }
        public void addDiscount(NewDiscount value) { check(value.getCode().equals("SALE")); discountAdds++; }
        public void replenish(List<String> ids) { replenished = ids; }
        public boolean login(String name, String password) { return false; }
        public SaleSnapshot checkout(CheckoutCommand command) {
            checkoutCalls++; lastCommand = command;
            if (failCheckout) throw new IllegalStateException("Unavailable");
            return snapshot(42, new NewSale(command.getCustomerType(), command.getMemberId(), OffsetDateTime.now(),
                    new BigDecimal("20"), null, BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("20"),
                    new BigDecimal("20"), 0, BigDecimal.ZERO, 0), Collections.singletonList(new NewSaleLine(1, "MUG/1", "Persisted mug", "Saved description", 1, new BigDecimal("20"), new BigDecimal("20"))));
        }
    }

    private static final class Repositories {
        final List<String> events; Object writeSession;
        boolean stockConflict, loyaltyConflict, sameSession = true;
        long loyaltyVersion; SaleSnapshot saved; List<NewSaleLine> insertedLines;
        NewProduct insertedProduct; long nextProduct = 1;
        Repositories(List<String> events) { this.events = events; }
        void session(Object value) {
            if (writeSession == null) writeSession = value;
            else sameSession &= writeSession == value;
        }
        PostgresStoreService service() {
            CategoryRepository category = proxy(CategoryRepository.class, (p,m,a) -> {
                if (m.getName().equals("findById")) return "MUG".equals(a[1])
                        ? Optional.of(new CategoryRecord("MUG", "Mugs")) : Optional.empty();
                if (m.getName().equals("reserveProductSequence")) return nextProduct++;
                if (m.getName().equals("insert")) { events.add("category"); return null; }
                throw new AssertionError(m);
            });
            ProductRepository productRepo = proxy(ProductRepository.class, (p,m,a) -> {
                if (m.getName().equals("findById")) { session(a[0]); return "MUG/1".equals(a[1]) ? Optional.of(product()) : Optional.empty(); }
                if (m.getName().equals("findByBarcode")) return "00123".equals(a[1]) ? Optional.of(product()) : Optional.empty();
                if (m.getName().equals("insert")) { insertedProduct = (NewProduct) a[1]; events.add("product"); return null; }
                if (m.getName().equals("adjustStock")) {
                    session(a[0]); events.add("stock");
                    return stockConflict ? StockAdjustmentResult.VERSION_CONFLICT : StockAdjustmentResult.UPDATED;
                }
                throw new AssertionError(m);
            });
            MemberRepository member = proxy(MemberRepository.class, (p,m,a) -> {
                if (m.getName().equals("findById")) {
                    session(a[0]); return "M1".equals(a[1]) ? Optional.of(new MemberRecord("M1", "Member", 10, "KNOWN", false, 2)) : Optional.empty();
                }
                if (m.getName().equals("insert")) { events.add("member"); return null; }
                if (m.getName().equals("applyLoyalty")) {
                    session(a[0]); events.add("loyalty"); loyaltyVersion = (Long) a[3];
                    return loyaltyConflict ? LoyaltyUpdateResult.VERSION_CONFLICT : LoyaltyUpdateResult.UPDATED;
                }
                throw new AssertionError(m);
            });
            DiscountRepository discount = proxy(DiscountRepository.class, (p,m,a) -> {
                if (m.getName().equals("findByCode")) return "SALE".equals(a[1]) ? Optional.of(
                        new DiscountRecord("SALE", "Sale", null, null, BigDecimal.TEN, false, 0)) : Optional.empty();
                if (m.getName().equals("insert")) { events.add("discount"); return null; }
                session(a[0]); return Collections.emptyList();
            });
            TransactionRepository sale = proxy(TransactionRepository.class, (p,m,a) -> {
                if (m.getName().equals("reserveSaleId")) { session(a[0]); return 42L; }
                if (m.getName().equals("insertAggregate")) {
                    session(a[0]); events.add("sale");
                    @SuppressWarnings("unchecked") List<NewSaleLine> lines = (List<NewSaleLine>) a[3];
                    insertedLines = lines; saved = snapshot((Long) a[1], (NewSale) a[2], lines); return saved;
                }
                if (m.getName().equals("findById")) return Optional.of(saved);
                throw new AssertionError(m);
            });
            StaffRepository staff = proxy(StaffRepository.class, (p,m,a) -> Optional.empty());
            return new PostgresStoreService(new UnitOfWork(new ConnectionFactory(
                    new DatabaseConfig("jdbc:repos-stub:test", "fixture", "fixture"))), category,
                    productRepo, member, discount, sale, staff);
        }
    }

    private static final class StubDriver implements Driver {
        final List<String> events = new ArrayList<String>();
        public boolean acceptsURL(String url) { return url.startsWith("jdbc:repos-stub:"); }
        public Connection connect(String url, Properties properties) {
            if (!acceptsURL(url)) return null;
            return proxy(Connection.class, (p,m,a) -> {
                if (m.getName().equals("prepareStatement")) return proxy(PreparedStatement.class, (ps,method,args) -> {
                    if (method.getName().equals("executeQuery")) return proxy(ResultSet.class, (r,rm,ra) -> defaultValue(rm.getReturnType()));
                    if (method.getName().equals("executeUpdate")) { events.add("receipt"); return 1; }
                    return defaultValue(method.getReturnType());
                });
                if (m.getName().equals("commit")) events.add("commit");
                if (m.getName().equals("rollback")) events.add("rollback");
                return defaultValue(m.getReturnType());
            });
        }
        public DriverPropertyInfo[] getPropertyInfo(String url, Properties p) { return new DriverPropertyInfo[0]; }
        public int getMajorVersion() { return 1; }
        public int getMinorVersion() { return 0; }
        public boolean jdbcCompliant() { return false; }
        public Logger getParentLogger() { return Logger.getGlobal(); }
    }
    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        return null;
    }
    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }
    @SuppressWarnings("unchecked")
    private static <T> List<T> listeners(Object target, String name) throws Exception {
        Class<?> type = target.getClass();
        while (type != null) {
            try { Field field = type.getDeclaredField(name); field.setAccessible(true); return (List<T>) field.get(target); }
            catch (NoSuchFieldException e) { type = type.getSuperclass(); }
        }
        throw new NoSuchFieldException(name);
    }
    private static <T extends Component> List<T> components(Component root, Class<T> type) {
        List<T> result = new ArrayList<T>(); if (type.isInstance(root)) result.add(type.cast(root));
        if (root instanceof Container) for (Component c : ((Container) root).getComponents()) result.addAll(components(c, type));
        return result;
    }
    private static void fill(Component panel, String... values) {
        List<JTextField> fields = components(panel, JTextField.class); check(fields.size() == values.length);
        for (int i = 0; i < values.length; i++) fields.get(i).setText(values[i]);
    }
    private static void click(Component panel, String label) {
        for (JButton button : components(panel, JButton.class)) if (button.getText().equals(label)) { button.doClick(); return; }
        throw new AssertionError(label);
    }
}
