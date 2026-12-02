package repos.refactoring;

import java.lang.reflect.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.importer.LegacyDataImporter;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.CategoryRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.VendorRepository.*;
import java.math.BigDecimal;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.logging.Logger;
import sg.edu.nus.iss.se24_2ft.unit1.ca.service.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.config.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.ProductRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.MemberRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.DiscountRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.TransactionRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork;

/** Stateful boundary tests with real application policy/service and UnitOfWork; no PostgreSQL server. */
public final class CheckoutWorkflowTests {
    private static int passed;
    private interface Scenario { void run(Database db) throws Exception; }
    private interface Checked { void run() throws Exception; }
    private static void scenario(String name, Scenario scenario) throws Exception {
        Database db = new Database(); DriverManager.registerDriver(db);
        try { scenario.run(db); passed++; System.out.println("PASS " + name); }
        finally { DriverManager.deregisterDriver(db); }
    }
    private static void check(boolean condition) { if (!condition) throw new AssertionError(); }
    private static void amount(String expected, BigDecimal actual) {
        if (actual == null || new BigDecimal(expected).compareTo(actual) != 0)
            throw new AssertionError("Expected " + expected + ", got " + actual);
    }
    private static Throwable rejects(Checked action) throws Exception {
        try { action.run(); } catch (RuntimeException expected) { return expected; }
        throw new AssertionError("Expected checkout failure");
    }
    private static CheckoutCommand command(boolean member, int points, String payment, CheckoutCommand.Line... lines) {
        return new CheckoutCommand(UUID.randomUUID(), member ? CustomerType.MEMBER : CustomerType.PUBLIC,
                member ? "M1" : null, Arrays.asList(lines), null, points, new BigDecimal(payment));
    }
    private static CheckoutCommand.Line line(int quantity) { return new CheckoutCommand.Line("MUG/1", quantity); }
    private static void untouched(Database db) {
        check(db.committed.products.get("MUG/1").getQuantity() == 5);
        check(db.committed.member.getLoyaltyBalance() == 10);
        check(db.committed.sales.isEmpty() && db.committed.receipts.isEmpty() && db.committed.movements.isEmpty());
    }

    public static void main(String[] args) throws Exception {
        scenario("Public checkout commits sale, lines, payment and stock without loyalty", db -> {
            SaleSnapshot sale = db.service().checkout(command(false, 0, "25", line(1)));
            amount("20.00", sale.getSubtotal()); amount("20.00", sale.getTotalAmount());
            amount("25.00", sale.getPaymentAmount()); check(sale.getEarnedPoints() == 0);
            check(sale.getLines().size() == 1 && db.committed.products.get("MUG/1").getQuantity() == 4);
            check(db.committed.member.getLoyaltyBalance() == 10 && db.committed.movements.isEmpty());
            check(db.committed.sales.size() == 1 && db.committed.receipts.size() == 1 && db.writeCommits == 1);
        });
        scenario("Acknowledged checkout returns its committed snapshot without another database read", db -> {
            db.failRead = true;
            SaleSnapshot sale = db.service().checkout(command(false, 0, "20", line(1)));
            check(db.committed.sales.containsKey(sale.getSaleId()) && db.writeCommits == 1);
        });
        scenario("Member checkout applies maximum discount, redemption and pre-discount earning", db -> {
            db.discounts.add(discount("MEMBER_FIRST", "20", true));
            db.discounts.add(discount("PUBLIC_SALE", "15", false));
            SaleSnapshot sale = db.service().checkout(command(true, 2, "75", line(5)));
            amount("100", sale.getSubtotal()); amount("20", sale.getDiscountAmount());
            amount("80", sale.getTotalAmount()); amount("10", sale.getRedeemedValue());
            amount("5", sale.getPaymentAmount().add(sale.getRedeemedValue()).subtract(sale.getTotalAmount()));
            check("MEMBER_FIRST".equals(sale.getDiscountCode()) && sale.getEarnedPoints() == 10);
            check(db.committed.member.getLoyaltyBalance() == 18 && !db.committed.member.getFirstPurchaseEligible());
            check(db.committed.movements.equals(Arrays.asList("REDEEMED:-2:8", "EARNED:10:18")));
            check(db.committed.products.get("MUG/1").getQuantity() == 0 && db.writeCommits == 1);
        });
        scenario("First-purchase eligibility changes independently of balance and selects subsequent discount", db -> {
            db.committed.member = new MemberRecord("M1", "Member", 0, "KNOWN", true, 0);
            db.discounts.add(discount("MEMBER_FIRST", "20", true));
            db.discounts.add(discount("MEMBER_SUBSEQ", "10", true));
            SaleSnapshot first = db.service().checkout(command(true, 0, "20", line(1)));
            SaleSnapshot second = db.service().checkout(command(true, 0, "20", line(1)));
            check("MEMBER_FIRST".equals(first.getDiscountCode()) && "MEMBER_SUBSEQ".equals(second.getDiscountCode()));
            check(db.committed.member.getLoyaltyBalance() == 4);
        });
        scenario("Public customer cannot receive member-only discount; discounts never stack", db -> {
            db.discounts.add(discount("MEMBER_FIRST", "50", true));
            db.discounts.add(discount("SALE_A", "10", false)); db.discounts.add(discount("SALE_B", "20", false));
            SaleSnapshot sale = db.service().checkout(command(false, 0, "20", line(1)));
            amount("16", sale.getTotalAmount()); check("SALE_B".equals(sale.getDiscountCode()));
        });
        scenario("Expired and future discounts are excluded", db -> {
            LocalDate today = LocalDate.now(PostgresStoreService.STORE_ZONE);
            db.discounts.add(new DiscountRecord("OLD", "Old", today.minusDays(5), 1, new BigDecimal("90"), false, 0));
            db.discounts.add(new DiscountRecord("FUTURE", "Future", today.plusDays(1), 1, new BigDecimal("90"), false, 0));
            amount("20", db.service().checkout(command(false, 0, "20", line(1))).getTotalAmount());
        });
        scenario("Approved HALF_UP money rounding is applied once to percentage discount", db -> {
            db.committed.products.put("MUG/1", product("MUG/1", 5, "1.05", 0));
            db.discounts.add(discount("SALE", "10", false));
            SaleSnapshot sale = db.service().checkout(command(false, 0, "0.94", line(1)));
            amount("0.11", sale.getDiscountAmount()); amount("0.94", sale.getTotalAmount());
        });
        scenario("Discount dates preserve the recovered Calendar last-second boundary", db -> {
            LocalDate start = LocalDate.of(2026, 1, 2);
            List<DiscountRecord> discounts = Collections.singletonList(new DiscountRecord(
                    "DATED", "Dated", start, 0, new BigDecimal("10"), false, 0));
            Instant lastSecond = start.atTime(23, 59, 59).atZone(PostgresStoreService.STORE_ZONE).toInstant();
            check(StoreCheckoutPolicy.select(discounts, null, lastSecond) != null);
            check(StoreCheckoutPolicy.select(discounts, null, lastSecond.plusMillis(1)) == null);
            check(StoreCheckoutPolicy.select(discounts, null,
                    start.atStartOfDay(PostgresStoreService.STORE_ZONE).toInstant().minusMillis(1)) == null);
        });
        scenario("Insufficient payment rolls back with no sale, stock or loyalty changes", db -> {
            rejects(() -> db.service().checkout(command(false, 0, "19.99", line(1)))); untouched(db);
            check(db.rollbacks == 1 && db.writeCommits == 0);
        });
        scenario("Insufficient aggregate stock is rejected before any mutations", db -> {
            rejects(() -> db.service().checkout(command(false, 0, "200", line(3), line(3)))); untouched(db);
        });
        scenario("Duplicate product lines become one sale line and one aggregate stock adjustment", db -> {
            SaleSnapshot sale = db.service().checkout(command(false, 0, "60", line(1), line(2)));
            check(sale.getLines().size() == 1 && sale.getLines().get(0).getQuantity() == 3);
            amount("60", sale.getLines().get(0).getLineAmount());
            check(db.committed.products.get("MUG/1").getQuantity() == 2 && db.stockCalls == 1);
        });
        scenario("Later product version conflict rolls back an earlier stock adjustment", db -> {
            db.conflictProduct = "MUG/2";
            rejects(() -> db.service().checkout(command(false, 0, "40", line(1), new CheckoutCommand.Line("MUG/2", 1))));
            untouched(db); check(db.committed.products.get("MUG/2").getQuantity() == 5 && db.stockCalls == 2);
        });
        scenario("Forced sale-write error rolls back the partial sale and deducted stock", db -> {
            db.failSale = true;
            rejects(() -> db.service().checkout(command(false, 0, "20", line(1)))); untouched(db);
            check(db.rollbacks == 1);
        });
        scenario("Forced loyalty error after mutation rolls back sale, stock, balance and movements", db -> {
            db.failLoyalty = true;
            rejects(() -> db.service().checkout(command(true, 1, "20", line(1)))); untouched(db);
            check(db.rollbacks == 1);
        });
        scenario("Receipt-write error rolls back all business mutations", db -> {
            db.failReceipt = true;
            rejects(() -> db.service().checkout(command(true, 1, "20", line(1)))); untouched(db);
        });
        scenario("Identical retry returns committed sale without another debit, movement or sale", db -> {
            CheckoutCommand command = command(true, 1, "20", line(1));
            SaleSnapshot first = db.service().checkout(command);
            SaleSnapshot retry = db.service().checkout(command);
            check(first.getSaleId() == retry.getSaleId());
            check(db.committed.sales.size() == 1 && db.committed.receipts.size() == 1);
            check(db.committed.products.get("MUG/1").getQuantity() == 4 && db.committed.member.getLoyaltyBalance() == 11);
            check(db.committed.movements.size() == 2 && db.stockCalls == 1 && db.writeCommits == 1);
        });
        scenario("Reusing command ID with changed payment is rejected without another sale", db -> {
            CheckoutCommand first = command(false, 0, "20", line(1)); db.service().checkout(first);
            CheckoutCommand changed = new CheckoutCommand(first.getCommandId(), CustomerType.PUBLIC, null,
                    first.getLines(), null, 0, new BigDecimal("21"));
            check(rejects(() -> db.service().checkout(changed)) instanceof UnitOfWork.DuplicateCommandException);
            check(db.committed.sales.size() == 1 && db.committed.products.get("MUG/1").getQuantity() == 4);
        });
        scenario("Rolled-back command can be retried successfully with the same ID", db -> {
            CheckoutCommand command = command(true, 0, "20", line(1)); db.failReceipt = true;
            rejects(() -> db.service().checkout(command)); untouched(db); db.failReceipt = false;
            db.service().checkout(command);
            check(db.committed.sales.size() == 1 && db.committed.receipts.size() == 1 && db.writeCommits == 1);
        });
        scenario("Lost commit acknowledgement reports unknown; retry reconciles without duplicate sale", db -> {
            CheckoutCommand command = command(true, 1, "20", line(1)); db.loseAcknowledgement = true;
            Throwable error = rejects(() -> db.service().checkout(command));
            check(error instanceof UnitOfWork.OutcomeUnknownException);
            check(((UnitOfWork.OutcomeUnknownException) error).getCommandId().equals(command.getCommandId()));
            check(db.committed.sales.size() == 1); db.loseAcknowledgement = false;
            db.service().checkout(command);
            check(db.committed.sales.size() == 1 && db.committed.movements.size() == 2 && db.stockCalls == 1);
        });
        scenario("Insufficient loyalty points and unknown balances are rejected without writes", db -> {
            rejects(() -> db.service().checkout(command(true, 11, "100", line(5)))); untouched(db);
            db.committed.member = new MemberRecord("M1", "Member", null, "UNKNOWN", null, 0);
            rejects(() -> db.service().checkout(command(true, 0, "20", line(1))));
            check(db.committed.sales.isEmpty() && db.committed.member.getLoyaltyBalance() == null);
        });
        scenario("Redemption cannot turn points into cash change", db -> {
            rejects(() -> db.service().checkout(command(true, 5, "20", line(1)))); untouched(db);
        });
        scenario("Zero earned points still consume first purchase without zero-value movements", db -> {
            db.committed.products.put("MUG/1", product("MUG/1", 5, "0", 0));
            db.committed.member = new MemberRecord("M1", "Member", 0, "KNOWN", true, 0);
            db.service().checkout(command(true, 0, "0", line(1)));
            check(!db.committed.member.getFirstPurchaseEligible() && db.committed.movements.isEmpty());
        });
        scenario("Fractional-cent, overflow payments and null lines are rejected before storage", db -> {
            rejects(() -> command(false, 0, "19.999", line(1)));
            rejects(() -> command(false, 0, "10000000000", line(1)));
            rejects(() -> command(false, 0, "20", (CheckoutCommand.Line) null)); untouched(db);
        });
        scenario("Legacy import preserves balances, sequences and unknown history; exact replay adds nothing", db -> {
            try (ImportFixture fixture = new ImportFixture()) {
                String report = db.importer().importDirectory(fixture.path);
                check(report.contains("\"errorCount\":0") && report.contains("\"productsImported\":1"));
                check(db.committed.sequences.get("MUG") == 100L && db.committed.openings.get("M2") == 12);
                check(db.committed.legacySales.size() == 1 && db.committed.products.get("MUG/100").getQuantity() == 3);
                String retry = db.importer().importDirectory(fixture.path);
                check(retry.contains("\"replayed\":true") && db.committed.receipts.size() == 1);
            }
        });
        scenario("Changed legacy product conflicts roll back rather than silently skipping or overwriting", db -> {
            try (ImportFixture fixture = new ImportFixture()) {
                db.importer().importDirectory(fixture.path);
                fixture.write("Products.dat", "MUG/100,Mug,Description,3,21.00,100,2,4\n");
                Throwable error = rejects(() -> db.importer().importDirectory(fixture.path));
                while (error.getCause() != null) error = error.getCause();
                check(error instanceof LegacyDataImporter.ImportFailure && error.getMessage().contains("Conflicting product"));
                amount("20", db.committed.products.get("MUG/100").getPrice()); check(db.committed.receipts.size() == 1);
            }
        });
        scenario("Malformed history date reports source row and rolls back all newly imported rows", db -> {
            try (ImportFixture fixture = new ImportFixture()) {
                fixture.write("Transactions.dat", "1,MUG/100,PUBLIC,1,not-a-date\n");
                Throwable error = rejects(() -> db.importer().importDirectory(fixture.path));
                while (error.getCause() != null) error = error.getCause();
                check(error instanceof LegacyDataImporter.ImportFailure && error.getMessage().contains("Transactions.dat line 1"));
                check(!db.committed.products.containsKey("MUG/100") && db.committed.openings.isEmpty() && db.committed.receipts.isEmpty());
            }
        });
        scenario("Historical unknown amounts stay nullable in read DTOs", db -> {
            NewSaleLine historical = new NewSaleLine(1, "MUG/1", "Historical name unavailable", null, 1, null, null);
            check(historical.getUnitPrice() == null && historical.getLineAmount() == null);
        });
        System.out.println("RESULT: " + passed + " checkout workflow tests passed; 0 failed (transactional test double, not PostgreSQL)");
    }

    private static DiscountRecord discount(String code, String percent, boolean member) {
        return new DiscountRecord(code, code, null, null, new BigDecimal(percent), member, 0);
    }
    private static ProductRecord product(String id, int quantity, String price, long version) {
        return new ProductRecord(id, "MUG", "Mug", "Description", quantity, new BigDecimal(price), id, 2, 5, version);
    }
    private static SaleSnapshot snapshot(long id, NewSale sale, List<NewSaleLine> lines) {
        return new SaleSnapshot(id, sale.getCustomerType(), sale.getMemberId(), DatePrecision.TIMESTAMP, null,
                sale.getOccurredAt(), sale.getSubtotal(), sale.getDiscountCode(), sale.getDiscountPercent(), sale.getDiscountAmount(),
                sale.getTotalAmount(), sale.getPaymentAmount(), sale.getRedeemedPoints(), sale.getRedeemedValue(), sale.getEarnedPoints(), lines);
    }

    /** Immutable DTOs permit a shallow map copy for isolated transactional state. */
    private static final class State {
        final Map<String, ProductRecord> products = new LinkedHashMap<String, ProductRecord>();
        final Map<Long, SaleSnapshot> sales = new LinkedHashMap<Long, SaleSnapshot>();
        final Map<UUID, Receipt> receipts = new LinkedHashMap<UUID, Receipt>();
        final List<String> movements = new ArrayList<String>();
        final Map<String, Integer> openings = new HashMap<String, Integer>();
        final Map<String, Long> sequences = new HashMap<String, Long>();
        final Map<String, MemberRecord> importedMembers = new HashMap<String, MemberRecord>();
        final Map<Long, LegacySaleDraft> legacySales = new HashMap<Long, LegacySaleDraft>();
        final Map<String, VendorRecord> vendors = new HashMap<String, VendorRecord>();
        MemberRecord member;
        State() {
            products.put("MUG/1", product("MUG/1", 5, "20.00", 0));
            products.put("MUG/2", product("MUG/2", 5, "20.00", 0));
            member = new MemberRecord("M1", "Member", 10, "KNOWN", true, 0);
        }
        State(State source) {
            products.putAll(source.products); sales.putAll(source.sales); receipts.putAll(source.receipts);
            movements.addAll(source.movements); member = source.member;
            openings.putAll(source.openings); sequences.putAll(source.sequences); importedMembers.putAll(source.importedMembers);
            legacySales.putAll(source.legacySales); vendors.putAll(source.vendors);
        }
    }
    private static final class Receipt {
        final UUID id; final String type, json; final byte[] fingerprint;
        Receipt(Map<Integer, Object> parameters) {
            id = (UUID) parameters.get(1); type = (String) parameters.get(2);
            fingerprint = ((byte[]) parameters.get(3)).clone(); json = (String) parameters.get(4);
        }
    }
    private static final class TransactionState {
        State pending; boolean dirty;
        TransactionState(State committed) { pending = new State(committed); }
    }

    /** Implements only the JDBC boundary needed by real UnitOfWork, with commit/rollback state. */
    private static final class Database implements Driver {
        State committed = new State();
        final Map<Connection, TransactionState> sessions = new IdentityHashMap<Connection, TransactionState>();
        final List<DiscountRecord> discounts = new ArrayList<DiscountRecord>();
        long nextId = 1;
        int rollbacks, stockCalls, writeCommits;
        boolean failSale, failLoyalty, failReceipt, loseAcknowledgement, failRead;
        String conflictProduct;

        TransactionState transaction(Object session) throws SQLException {
            Connection connection = ((UnitOfWork.ReadSession) session).getConnection();
            TransactionState tx = sessions.get(connection);
            if (tx == null) throw new SQLException("Wrong session/connection");
            return tx;
        }
        PostgresStoreService service() {
            CategoryRepository categories = proxy(CategoryRepository.class, (p,m,a) -> { throw new AssertionError(m); });
            ProductRepository products = proxy(ProductRepository.class, (p,m,a) -> {
                TransactionState tx = transaction(a[0]);
                if (m.getName().equals("findById")) return Optional.ofNullable(tx.pending.products.get(a[1]));
                if (m.getName().equals("adjustStock")) {
                    stockCalls++; String id = (String) a[1]; ProductRecord product = tx.pending.products.get(id);
                    if (id.equals(conflictProduct) || product.getVersion() != (Long) a[3]) return StockAdjustmentResult.VERSION_CONFLICT;
                    int quantity = product.getQuantity() + (Integer) a[2];
                    if (quantity < 0) return StockAdjustmentResult.INSUFFICIENT_STOCK;
                    tx.pending.products.put(id, product(id, quantity, product.getPrice().toPlainString(), product.getVersion() + 1));
                    tx.dirty = true; return StockAdjustmentResult.UPDATED;
                }
                throw new AssertionError(m);
            });
            MemberRepository members = proxy(MemberRepository.class, (p,m,a) -> {
                TransactionState tx = transaction(a[0]); MemberRecord member = tx.pending.member;
                if (m.getName().equals("findById")) return "M1".equals(a[1]) ? Optional.of(member) : Optional.empty();
                if (m.getName().equals("applyLoyalty")) {
                    LoyaltyChange change = (LoyaltyChange) a[2];
                    if ((Long) a[3] != member.getVersion()) return LoyaltyUpdateResult.VERSION_CONFLICT;
                    if (!member.hasKnownBalance()) return LoyaltyUpdateResult.UNKNOWN_BALANCE;
                    if (member.getLoyaltyBalance() < change.getRedeemedPoints()) return LoyaltyUpdateResult.INSUFFICIENT_POINTS;
                    int afterRedeem = member.getLoyaltyBalance() - change.getRedeemedPoints();
                    int balance = afterRedeem + change.getEarnedPoints();
                    tx.pending.member = new MemberRecord("M1", "Member", balance, "KNOWN",
                            change.isFirstPurchaseEligibleAfter(), member.getVersion() + 1);
                    if (change.getRedeemedPoints() > 0) tx.pending.movements.add("REDEEMED:-" + change.getRedeemedPoints() + ":" + afterRedeem);
                    if (change.getEarnedPoints() > 0) tx.pending.movements.add("EARNED:" + change.getEarnedPoints() + ":" + balance);
                    tx.dirty = true;
                    if (failLoyalty) throw new SQLException("Forced loyalty write failure", "XX000");
                    return LoyaltyUpdateResult.UPDATED;
                }
                throw new AssertionError(m);
            });
            DiscountRepository discountRepo = proxy(DiscountRepository.class, (p,m,a) -> {
                transaction(a[0]);
                if (m.getName().equals("listAll")) return new ArrayList<DiscountRecord>(discounts);
                throw new AssertionError(m);
            });
            TransactionRepository sales = proxy(TransactionRepository.class, (p,m,a) -> {
                TransactionState tx = transaction(a[0]);
                if (m.getName().equals("reserveSaleId")) return nextId++;
                if (m.getName().equals("insertAggregate")) {
                    @SuppressWarnings("unchecked") List<NewSaleLine> lines = (List<NewSaleLine>) a[3];
                    Set<String> ids = new HashSet<String>();
                    for (NewSaleLine line : lines) if (!ids.add(line.getProductId())) throw new IllegalArgumentException("Duplicate product");
                    SaleSnapshot snapshot = snapshot((Long) a[1], (NewSale) a[2], lines);
                    tx.pending.sales.put(snapshot.getSaleId(), snapshot); tx.dirty = true;
                    if (failSale) throw new SQLException("Forced sale write failure", "XX000");
                    return snapshot;
                }
                if (m.getName().equals("findById")) {
                    if (failRead) throw new SQLException("Forced post-commit read failure", "08006");
                    return Optional.ofNullable(tx.pending.sales.get(a[1]));
                }
                throw new AssertionError(m);
            });
            StaffRepository staff = proxy(StaffRepository.class, (p,m,a) -> { throw new AssertionError(m); });
            return new PostgresStoreService(new UnitOfWork(new ConnectionFactory(new DatabaseConfig(
                    "jdbc:repos-checkout:test", "fixture", "fixture"))), categories, products, members, discountRepo, sales, staff);
        }

        LegacyDataImporter importer() {
            CategoryRepository categories = proxy(CategoryRepository.class, (p,m,a) -> {
                transaction(a[0]);
                if (m.getName().equals("findById")) return Optional.of(new CategoryRecord("MUG", "Mugs"));
                if (m.getName().equals("listAll")) return Collections.singletonList(new CategoryRecord("MUG", "Mugs"));
                throw new AssertionError(m);
            });
            ProductRepository products = proxy(ProductRepository.class, (p,m,a) -> {
                TransactionState tx = transaction(a[0]);
                if (m.getName().equals("findById")) return Optional.ofNullable(tx.pending.products.get(a[1]));
                if (m.getName().equals("findByBarcode")) return Optional.empty();
                if (m.getName().equals("insert")) {
                    NewProduct n = (NewProduct) a[1]; tx.pending.products.put(n.getId(), new ProductRecord(n.getId(), n.getCategoryId(),
                            n.getName(), n.getDescription(), n.getQuantity(), n.getPrice(), n.getBarcode(), n.getThreshold(), n.getOrderQuantity(), 0));
                    tx.dirty = true; return null;
                }
                throw new AssertionError(m);
            });
            MemberRepository members = proxy(MemberRepository.class, (p,m,a) -> {
                TransactionState tx = transaction(a[0]);
                if (m.getName().equals("findById")) return Optional.ofNullable(tx.pending.importedMembers.get(a[1]));
                if (m.getName().equals("insert")) {
                    NewMember n = (NewMember) a[1]; tx.pending.importedMembers.put(n.getId(), new MemberRecord(n.getId(), n.getName(),
                            n.getOpeningBalanceNullable(), n.hasKnownBalance() ? "KNOWN" : "UNKNOWN", n.getFirstPurchaseEligibleNullable(), 0));
                    tx.dirty = true; return null;
                }
                throw new AssertionError(m);
            });
            DiscountRepository discounts = proxy(DiscountRepository.class, (p,m,a) -> { throw new AssertionError(m); });
            VendorRepository vendors = proxy(VendorRepository.class, (p,m,a) -> {
                TransactionState tx = transaction(a[0]);
                if (m.getName().equals("listByCategory")) return new ArrayList<VendorRecord>(tx.pending.vendors.values());
                if (m.getName().equals("insert")) {
                    tx.pending.vendors.put((String) a[1], new VendorRecord(1, (String) a[1], (String) a[2], Collections.singletonList("MUG")));
                    tx.dirty = true; return 1L;
                }
                if (m.getName().equals("linkToCategory")) return null;
                throw new AssertionError(m);
            });
            TransactionRepository history = proxy(TransactionRepository.class, (p,m,a) -> {
                TransactionState tx = transaction(a[0]); LegacySaleDraft draft = (LegacySaleDraft) a[1];
                tx.pending.legacySales.put(draft.getSourceSaleId(), draft); tx.dirty = true;
                return new ImportResult(ImportResult.Status.INSERTED, 1L, "Imported");
            });
            return new LegacyDataImporter(new UnitOfWork(new ConnectionFactory(new DatabaseConfig("jdbc:repos-checkout:test", "fixture", "fixture"))),
                    categories, products, members, discounts, vendors, history);
        }

        public boolean acceptsURL(String url) { return url.startsWith("jdbc:repos-checkout:"); }
        public Connection connect(String url, Properties properties) {
            if (!acceptsURL(url)) return null;
            TransactionState tx = new TransactionState(committed);
            Connection connection = proxy(Connection.class, (p,m,a) -> {
                if (m.getName().equals("prepareStatement")) return statement(tx, (String) a[0]);
                if (m.getName().equals("commit")) {
                    committed = new State(tx.pending);
                    if (tx.dirty) {
                        writeCommits++; tx.dirty = false;
                        if (loseAcknowledgement) throw new SQLException("Lost commit acknowledgement", "08006");
                    }
                }
                if (m.getName().equals("rollback")) { rollbacks++; tx.pending = new State(committed); tx.dirty = false; }
                if (m.getName().equals("close")) sessions.remove(p);
                return defaultValue(m.getReturnType());
            });
            sessions.put(connection, tx); return connection;
        }
        PreparedStatement statement(TransactionState tx, String sql) {
            Map<Integer, Object> parameters = new HashMap<Integer, Object>();
            return proxy(PreparedStatement.class, (p,m,a) -> {
                if (m.getName().startsWith("set")) { parameters.put((Integer) a[0], a[1]); return null; }
                if (m.getName().equals("execute")) return true;
                if (sql.startsWith("SELECT points_delta") && m.getName().equals("executeQuery")) {
                    Integer opening = tx.pending.openings.get(parameters.get(1)); boolean[] consumed = {false};
                    return proxy(ResultSet.class, (r, method, args) -> {
                        if (method.getName().equals("next")) { boolean available = opening != null && !consumed[0]; consumed[0] = true; return available; }
                        if (method.getName().equals("getInt")) return opening;
                        return defaultValue(method.getReturnType());
                    });
                }
                if (m.getName().equals("executeUpdate") && sql.startsWith("INSERT INTO category_product_sequences")) {
                    String id = (String) parameters.get(1); long value = (Long) parameters.get(2);
                    tx.pending.sequences.put(id, Math.max(value, tx.pending.sequences.getOrDefault(id, 1L))); tx.dirty = true; return 1;
                }
                if (m.getName().equals("executeUpdate") && sql.startsWith("INSERT INTO loyalty_movements")) {
                    tx.pending.openings.put((String) parameters.get(1), (Integer) parameters.get(2)); tx.dirty = true; return 1;
                }
                if (m.getName().equals("executeQuery") && sql.contains("FROM command_receipts"))
                    return result(tx.pending.receipts.get(parameters.get(1)));
                if (m.getName().equals("executeUpdate") && sql.startsWith("INSERT INTO command_receipts")) {
                    if (failReceipt) throw new SQLException("Forced receipt failure", "XX000");
                    Receipt receipt = new Receipt(parameters);
                    if (tx.pending.receipts.containsKey(receipt.id)) throw new SQLException("Duplicate receipt", "23505");
                    tx.pending.receipts.put(receipt.id, receipt); tx.dirty = true; return 1;
                }
                if (m.getName().equals("close")) return null;
                throw new AssertionError("Unexpected JDBC call: " + m + " " + sql);
            });
        }
        ResultSet result(Receipt receipt) {
            boolean[] consumed = {false};
            return proxy(ResultSet.class, (p,m,a) -> {
                if (m.getName().equals("next")) { boolean available = receipt != null && !consumed[0]; consumed[0] = true; return available; }
                if (m.getName().equals("getObject")) return receipt.id;
                if (m.getName().equals("getBytes")) return receipt.fingerprint.clone();
                if (m.getName().equals("getTimestamp")) return Timestamp.from(Instant.now());
                if (m.getName().equals("getString")) return "command_type".equals(a[0]) ? receipt.type : receipt.json;
                if (m.getName().equals("close")) return null;
                throw new AssertionError(m);
            });
        }
        public DriverPropertyInfo[] getPropertyInfo(String url, Properties p) { return new DriverPropertyInfo[0]; }
        public int getMajorVersion() { return 1; }
        public int getMinorVersion() { return 0; }
        public boolean jdbcCompliant() { return false; }
        public Logger getParentLogger() { return Logger.getGlobal(); }
    }
    private static final class ImportFixture implements AutoCloseable {
        final Path path = Files.createTempDirectory("RePOS-import-fixture-");
        ImportFixture() throws Exception {
            write("Category.dat", "MUG,Mugs\n"); write("Products.dat", "MUG/100,Mug,Description,3,20.00,100,2,4\n");
            write("Members.dat", "Member,M2,12\n"); write("Discounts.dat", ""); write("VendorsMUG.dat", "Vendor,Description\n");
            write("Transactions.dat", "1,MUG/100,PUBLIC,1,2016-01-02\n"); write("Storekeepers.dat", "synthetic,not-imported\n");
        }
        void write(String name, String text) throws Exception { Files.write(path.resolve(name), text.getBytes(StandardCharsets.UTF_8)); }
        public void close() throws Exception {
            try (java.util.stream.Stream<Path> files = Files.walk(path)) {
                for (Path entry : (Iterable<Path>) files.sorted(Comparator.reverseOrder())::iterator) {
                    if (!entry.toAbsolutePath().normalize().startsWith(path.toAbsolutePath().normalize())) throw new AssertionError("Unsafe cleanup");
                    Files.delete(entry);
                }
            }
        }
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
}
