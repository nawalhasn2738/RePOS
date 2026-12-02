package sg.edu.nus.iss.se24_2ft.unit1.ca.bootstrap;

import sg.edu.nus.iss.se24_2ft.unit1.ca.category.CategoryManager;
import sg.edu.nus.iss.se24_2ft.unit1.ca.customer.member.MemberManager;
import sg.edu.nus.iss.se24_2ft.unit1.ca.discount.DiscountManager;
import sg.edu.nus.iss.se24_2ft.unit1.ca.product.ProductManager;
import sg.edu.nus.iss.se24_2ft.unit1.ca.transaction.TransactionManager;
import sg.edu.nus.iss.se24_2ft.unit1.ca.vendor.VendorManager;
import java.util.Objects;
import sg.edu.nus.iss.se24_2ft.unit1.ca.service.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.config.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork;

/** Concrete composition, not a service or repository: legacy managers still own their I/O. */
public final class StoreContext {
    private final CategoryManager categories;
    private final VendorManager vendors;
    private final ProductManager products;
    private final MemberManager members;
    private final DiscountManager discounts;
    private final TransactionManager transactions;
    private final StoreService service;

    private StoreContext(StorePaths paths) {
        service = null;
        categories = new CategoryManager(paths.categories().toString());
        vendors = new VendorManager(paths.directory().toString(), categories);
        products = new ProductManager(paths.products().toString(), categories);
        members = new MemberManager(paths.members().toString());
        discounts = new DiscountManager(paths.discounts().toString());
        transactions = new TransactionManager(paths.transactions().toString(), products, members);
    }

    private StoreContext(StoreService service) {
        this.service = Objects.requireNonNull(service, "service");
        categories = null; vendors = null; products = null;
        members = null; discounts = null; transactions = null;
    }

    public static StoreContext database(DatabaseConfig config) {
        UnitOfWork work = new UnitOfWork(new ConnectionFactory(config));
        // Fail before showing a login screen if the driver/server/schema is unavailable.
        try {
            work.read(s -> {
                try (java.sql.PreparedStatement query = s.getConnection().prepareStatement(
                        "SELECT c.category_id, p.version, m.balance_status, d.version, s.payment_amount, "
                        + "l.product_name_snapshot, lm.points_delta, cr.request_fingerprint, sc.verifier, cps.next_value "
                        + "FROM categories c, products p, members m, discounts d, sales s, sale_lines l, "
                        + "loyalty_movements lm, command_receipts cr, staff_credentials sc, category_product_sequences cps "
                        + "WHERE FALSE")) { query.executeQuery().close(); }
                return null;
            });
        } catch (RuntimeException e) {
            throw new IllegalStateException("Cannot start PostgreSQL mode. Check REPOS_DB_URL, REPOS_DB_USER, "
                    + "REPOS_DB_PASSWORD, JDBC driver, server and schema migrations. No file fallback was used.", e);
        }
        return using(new PostgresStoreService(work, new JdbcCategoryRepository(), new JdbcProductRepository(),
                new JdbcMemberRepository(), new JdbcDiscountRepository(), new JdbcTransactionRepository(),
                new JdbcStaffRepository()));
    }

    /** Injection point for focused presentation binding tests. */
    public static StoreContext using(StoreService service) { return new StoreContext(service); }
    public boolean isDatabase() { return service != null; }
    public StoreService service() {
        if (service == null) throw new IllegalStateException("Services require database mode.");
        return service;
    }

    public static boolean legacyMode(String[] args) {
        if (args.length == 0) return false;
        if (args.length == 1 && "--legacy".equals(args[0])) return true;
        throw new IllegalArgumentException("Usage: StoreApplication [--legacy]. Default storage is PostgreSQL.");
    }

    public static StoreContext load(StorePaths paths) {
        return new StoreContext(Objects.requireNonNull(paths, "paths"));
    }
    public CategoryManager categories() { return categories; }
    public VendorManager vendors() { return vendors; }
    public ProductManager products() { return products; }
    public MemberManager members() { return members; }
    public DiscountManager discounts() { return discounts; }
    public TransactionManager transactions() { return transactions; }
}
