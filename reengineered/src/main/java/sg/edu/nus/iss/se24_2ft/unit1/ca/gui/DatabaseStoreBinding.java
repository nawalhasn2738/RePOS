package sg.edu.nus.iss.se24_2ft.unit1.ca.gui;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import sg.edu.nus.iss.se24_2ft.unit1.ca.service.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.CategoryRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.ProductRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.MemberRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.DiscountRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.TransactionRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.customer.Customer;
import sg.edu.nus.iss.se24_2ft.unit1.ca.customer.member.Member;
import sg.edu.nus.iss.se24_2ft.unit1.ca.product.Product;
import sg.edu.nus.iss.se24_2ft.unit1.ca.discount.Discount;
import sg.edu.nus.iss.se24_2ft.unit1.ca.gui.checkout.CheckoutPanel;
import sg.edu.nus.iss.se24_2ft.unit1.ca.transaction.Transaction;
import sg.edu.nus.iss.se24_2ft.unit1.ca.transaction.TransactionItem;

/** Binds unchanged Swing screens to application services, with no file managers or SQL. */
final class DatabaseStoreBinding {
    private final StoreService service;
    private final DefaultTableModel categoryRows = model("ID", "Name");
    private final DefaultTableModel productRows = model("ID", "Name", "Description", "Quantity", "Price", "Barcode", "Threshold", "Order Quantity");
    private final DefaultTableModel understockRows = model("ID", "Name", "Description", "Quantity", "Price", "Barcode", "Threshold", "Order Quantity");
    private final DefaultTableModel memberRows = model("ID", "Name", "Loyalty Points");
    private final DefaultTableModel discountRows = model("Code", "Description", "Start Date", "Period", "Percent", "M/A");
    private final DefaultTableModel historyRows = model("ID", "Product ID", "Product Name", "Product Description", "Member ID", "Qty", "Date");
    private final List<String> understockIds = new ArrayList<String>();
    private final Map<String, Integer> quantities = new HashMap<String, Integer>();
    private final Map<String, Integer> balances = new HashMap<String, Integer>();
    private final Map<Transaction, UUID> checkoutIds = new WeakHashMap<Transaction, UUID>();
    private final ReportPanel report = new ReportPanel();

    DatabaseStoreBinding(StoreService service, Map<String, FeaturePanel> panels) {
        this.service = service;
        CategoryPanel category = new CategoryPanel();
        category.setTableModel(categoryRows);
        category.addCategoryPanelListener(c -> change(() ->
                service.addCategory(new NewCategory(c.getRequestedId(), c.getName()))));
        MemberPanel member = new MemberPanel();
        member.setTableModel(memberRows);
        member.addMemberPaneListener(m -> change(() ->
                service.addMember(new NewMember(m.getRequestedId(), m.getName(), 0, true))));
        ProductPanel product = new ProductPanel();
        product.setTableModel(productRows);
        product.addProductPanelListener((id, p) -> change(() -> service.addProduct(id,
                new NewProduct("pending", id, p.getName(), p.getDescription(), p.getQuantity(),
                        BigDecimal.valueOf(p.getPrice()), Integer.toString(p.getBarcode()),
                        p.getThreshold(), p.getOrderQuantity()))));
        DiscountPanel discount = new DiscountPanel();
        discount.setTableModel(discountRows);
        discount.addDiscountPanelListener(d -> change(() -> service.addDiscount(new NewDiscount(
                d.getRequestedCode(), d.getDescription(), d.getStart() == null ? null :
                d.getStart().toInstant().atZone(PostgresStoreService.STORE_ZONE).toLocalDate(),
                d.getStart() == null ? null : Integer.valueOf(d.getPeriod()),
                BigDecimal.valueOf(d.getPercent()), d.isMemberOnly()))));
        InventoryPanel inventory = new InventoryPanel();
        inventory.setTableModel(understockRows);
        inventory.addInventoryPanelListener(indices -> {
            List<String> ids = new ArrayList<String>();
            for (int index : indices) ids.add(understockIds.get(index));
            try { change(() -> service.replenish(ids)); }
            catch (RuntimeException failure) {
                JOptionPane.showMessageDialog(inventory, failure.getMessage(), "Replenishment failed", JOptionPane.ERROR_MESSAGE);
            }
        });
        CheckoutPanel checkout = new CheckoutPanel() {
            @Override protected Transaction createTransaction() { return new Transaction(true); }
            protected Product getProduct(String id) {
                for (ProductRecord p : service.products()) if (p.getId().equals(id))
                    return Product.snapshot(p.getId(), p.getName(), p.getDescription(), p.getQuantity(),
                            p.getPrice().doubleValue(), p.getThreshold(), p.getOrderQuantity());
                return null;
            }
            protected Member getMember(String id) {
                for (MemberRecord m : service.members()) if (m.getId().equals(id))
                    return Member.snapshot(m.getId(), m.getName(), m.hasKnownBalance() ? m.getLoyaltyBalance() : 0);
                return null;
            }
            protected Discount getDiscount(Customer customer) {
                MemberRecord member = null;
                if (customer instanceof Member) {
                    for (MemberRecord m : service.members()) if (m.getId().equals(customer.getId())) member = m;
                }
                DiscountRecord d = StoreCheckoutPolicy.select(service.discounts(), member,
                        java.time.Instant.now());
                return d == null ? null : Discount.snapshot(d.getCode(), d.getDescription(),
                        d.getStartDate() == null ? null : date(d.getStartDate()),
                        d.getPeriodDays() == null ? -1 : d.getPeriodDays(), d.getPercent().doubleValue(), d.isMemberOnly());
            }
        };
        checkout.addCheckoutPanelListener(this::checkout);
        report.setCategoryTableModel(categoryRows);
        report.setProductTableModel(productRows);
        report.setMemberTableModel(memberRows);
        report.setTransactionTableModel(historyRows);
        panels.put("Checkout", checkout);
        panels.put("New Category", category);
        panels.put("New Member", member);
        panels.put("New Product", product);
        panels.put("Inventory", inventory);
        panels.put("Discount", discount);
        panels.put("Reports", report);
        refresh();
    }

    private void change(Runnable action) {
        try { action.run(); }
        catch (RuntimeException failure) { throw new IllegalArgumentException(message(failure), failure); }
        refreshAfterCommit();
    }

    private void checkout(Transaction transaction) {
        UUID id = checkoutIds.computeIfAbsent(transaction, ignored -> UUID.randomUUID());
        List<CheckoutCommand.Line> lines = new ArrayList<CheckoutCommand.Line>();
        for (TransactionItem item : transaction.getTransactionItemList())
            lines.add(new CheckoutCommand.Line(item.getProduct().getId(), item.getQuantity()));
        boolean member = transaction.getCustomer() instanceof Member;
        SaleSnapshot sale;
        try {
            sale = service.checkout(new CheckoutCommand(id, member ? CustomerType.MEMBER : CustomerType.PUBLIC,
                    member ? transaction.getCustomer().getId() : null, lines,
                    transaction.getDiscount() == null ? null : transaction.getDiscount().getCode(),
                    transaction.getRedeemPoint(), BigDecimal.valueOf(transaction.getPayment())));
        } catch (RuntimeException failure) {
            throw new IllegalArgumentException(message(failure) + "\nCheckout command: " + id
                    + ". If the outcome is unknown, retry this unchanged basket; do not enter a new sale.", failure);
        }
        transaction.setDiscount(sale.getDiscountCode() == null ? null : Discount.snapshot(
                sale.getDiscountCode(), "Committed discount", null, -1, sale.getDiscountPercent().doubleValue(), false));
        transaction.markCommitted(sale.getSaleId(), sale.getSubtotal(), sale.getDiscountAmount(),
                sale.getTotalAmount(), sale.getEarnedPoints(), Date.from(sale.getOccurredAt().toInstant()));
        List<TransactionItem> receiptItems = new ArrayList<TransactionItem>();
        for (NewSaleLine line : sale.getLines()) receiptItems.add(new TransactionItem(Product.snapshot(
                line.getProductId(), line.getProductName(), line.getProductDescription(), line.getQuantity(),
                line.getUnitPrice().doubleValue(), 0, 0), line.getQuantity()));
        if (!receiptItems.isEmpty()) transaction.replaceReceiptItems(receiptItems);
        if (refreshAfterCommit()) {
            if (transaction.getCustomer() instanceof Member) {
                Member customer = (Member) transaction.getCustomer();
                Integer balance = balances.get(customer.getId());
                if (balance != null) customer.synchronizeSnapshotBalance(balance);
            }
            for (TransactionItem item : transaction.getTransactionItemList()) {
                Integer quantity = quantities.get(item.getProduct().getId());
                if (quantity != null) item.getProduct().synchronizeSnapshotQuantity(quantity);
            }
        }
    }

    private boolean refreshAfterCommit() {
        try { refresh(); return true; }
        catch (RuntimeException failure) {
            // A failed refresh must never turn a committed sale into an apparent failed checkout.
            JOptionPane.showMessageDialog(report, "Saved to PostgreSQL, but the views could not refresh. "
                    + "Do not repeat the operation. " + message(failure), "Refresh failed", JOptionPane.WARNING_MESSAGE);
            return false;
        }
    }

    private void refresh() {
        // Load all results before replacing visible data.
        List<CategoryRecord> categories = service.categories();
        List<ProductRecord> products = service.products();
        List<MemberRecord> members = service.members();
        List<DiscountRecord> discounts = service.discounts();
        List<HistoryRow> history = service.history();
        categoryRows.setRowCount(0);
        for (CategoryRecord c : categories) categoryRows.addRow(new Object[] {c.getId(), c.getName()});
        productRows.setRowCount(0); understockRows.setRowCount(0); understockIds.clear(); quantities.clear();
        for (ProductRecord p : products) {
            quantities.put(p.getId(), p.getQuantity());
            Object[] row = {p.getId(), p.getName(), p.getDescription(), p.getQuantity(), p.getPrice(),
                    p.getBarcode(), p.getThreshold(), p.getOrderQuantity()};
            productRows.addRow(row);
            if (p.isUnderstock()) { understockRows.addRow(row); understockIds.add(p.getId()); }
        }
        memberRows.setRowCount(0); balances.clear();
        for (MemberRecord m : members) {
            if (m.hasKnownBalance()) balances.put(m.getId(), m.getLoyaltyBalance());
            memberRows.addRow(new Object[] {m.getId(), m.getName(), m.hasKnownBalance() ? m.getLoyaltyBalance() : "Unknown"});
        }
        discountRows.setRowCount(0);
        for (DiscountRecord d : discounts) discountRows.addRow(new Object[] {d.getCode(), d.getDescription(),
                d.getStartDate() == null ? "ALWAYS" : date(d.getStartDate()),
                d.getPeriodDays() == null ? "ALWAYS" : d.getPeriodDays(), d.getPercent(), d.isMemberOnly() ? "M" : "A"});
        historyRows.setRowCount(0);
        for (HistoryRow h : history) historyRows.addRow(new Object[] {h.getSaleId(), h.getProductId(),
                h.getProductName(), h.getProductDescription(), h.getMemberId() == null ? "PUBLIC" : h.getMemberId(),
                h.getQuantity(), h.getOccurredAt() == null ? date(h.getSaleDate()) :
                    date(h.getOccurredAt().atZoneSameInstant(PostgresStoreService.STORE_ZONE).toLocalDate())});
        report.setTransactionTableModel(historyRows);
    }

    private static Date date(LocalDate value) {
        // Date-only Swing controls/formatters use the host zone. Preserve the Singapore
        // calendar date as a display value, not as a falsely shifted exact timestamp.
        return Date.from(value.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant());
    }
    private static DefaultTableModel model(String... columns) {
        return new DefaultTableModel(columns, 0) {
            public boolean isCellEditable(int row, int column) { return false; }
        };
    }
    private static String message(Throwable failure) {
        Throwable cause = failure;
        while (true) {
            if (cause instanceof sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.OutcomeUnknownException)
                return cause.getMessage();
            if (cause.getCause() == null) break;
            cause = cause.getCause();
        }
        // Do not display raw connection errors, which can include connection details.
        return cause instanceof java.sql.SQLException ? "Database operation failed. Check connectivity, schema and input constraints."
                : cause.getMessage() == null ? "Operation failed." : cause.getMessage();
    }
}
