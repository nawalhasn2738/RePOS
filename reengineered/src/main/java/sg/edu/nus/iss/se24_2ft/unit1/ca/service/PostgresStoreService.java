package sg.edu.nus.iss.se24_2ft.unit1.ca.service;

import java.io.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.CategoryRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.ProductRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.MemberRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.DiscountRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.TransactionRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.*;

/** Coordinates existing repositories; all mutations belong to one UnitOfWork. */
public final class PostgresStoreService implements StoreService {
    public static final ZoneId STORE_ZONE = ZoneId.of("Asia/Singapore");
    private final UnitOfWork work;
    private final CategoryRepository categories;
    private final ProductRepository products;
    private final MemberRepository members;
    private final DiscountRepository discounts;
    private final TransactionRepository sales;
    private final StaffRepository staff;

    public PostgresStoreService(UnitOfWork work, CategoryRepository categories,
            ProductRepository products, MemberRepository members, DiscountRepository discounts,
            TransactionRepository sales, StaffRepository staff) {
        this.work = Objects.requireNonNull(work);
        this.categories = Objects.requireNonNull(categories);
        this.products = Objects.requireNonNull(products);
        this.members = Objects.requireNonNull(members);
        this.discounts = Objects.requireNonNull(discounts);
        this.sales = Objects.requireNonNull(sales);
        this.staff = Objects.requireNonNull(staff);
    }

    public List<CategoryRecord> categories() { return work.read(categories::listAll); }
    public List<ProductRecord> products() { return work.read(products::listAll); }
    public List<MemberRecord> members() { return work.read(members::listAll); }
    public List<DiscountRecord> discounts() { return work.read(discounts::listAll); }
    public List<HistoryRow> history() {
        return work.read(s -> sales.listLineHistory(s,
                new HistoryQuery(null, null, TemporalPolicy.TIME_ASC, STORE_ZONE)));
    }

    private void mutate(String type, WriteWork action) {
        UUID id = UUID.randomUUID();
        work.write(new CommandEnvelope(id, type, digest(id.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))), action);
    }

    public void addCategory(NewCategory category) {
        if (category == null || category.getId().length() != 3)
            throw new IllegalArgumentException("Category ID must contain exactly three characters.");
        mutate("ADD_CATEGORY", s -> {
            if (categories.findById(s, category.getId()).isPresent())
                throw new IllegalArgumentException("Category already exists: " + category.getId());
            categories.insert(s, category); return new MutationReceipt("{}");
        });
    }
    public void addProduct(String categoryId, NewProduct product) {
        if (product == null) throw new IllegalArgumentException("Product is required.");
        final String selectedCategory = CategoryRepository.required(categoryId, "categoryId");
        mutate("ADD_PRODUCT", s -> {
            if (!categories.findById(s, selectedCategory).isPresent())
                throw new IllegalArgumentException("Category does not exist: " + selectedCategory);
            if (products.findByBarcode(s, product.getBarcode()).isPresent())
                throw new IllegalArgumentException("Barcode already exists: " + product.getBarcode());
            // Existing imports may precede sequence seeding: reserve until an unused ID is reached.
            String id;
            do { id = selectedCategory + "/" + categories.reserveProductSequence(s, selectedCategory); }
            while (products.findById(s, id).isPresent());
            products.insert(s, new NewProduct(id, selectedCategory, product.getName(), product.getDescription(),
                    product.getQuantity(), money(product.getPrice()), product.getBarcode(),
                    product.getThreshold(), product.getOrderQuantity()));
            return new MutationReceipt("{}");
        });
    }
    public void addMember(NewMember member) {
        if (member == null) throw new IllegalArgumentException("Member is required.");
        mutate("ADD_MEMBER", s -> {
            if (members.findById(s, member.getId()).isPresent())
                throw new IllegalArgumentException("Member already exists: " + member.getId());
            members.insert(s, member); return new MutationReceipt("{}");
        });
    }
    public void addDiscount(NewDiscount discount) {
        if (discount == null) throw new IllegalArgumentException("Discount is required.");
        mutate("ADD_DISCOUNT", s -> {
            if (discounts.findByCode(s, discount.getCode()).isPresent())
                throw new IllegalArgumentException("Discount already exists: " + discount.getCode());
            discounts.insert(s, discount); return new MutationReceipt("{}");
        });
    }
    public void replenish(List<String> productIds) {
        mutate("REPLENISH", s -> {
            for (String id : new LinkedHashSet<String>(productIds)) {
                ProductRecord p = products.findById(s, id).orElseThrow(
                        () -> new IllegalArgumentException("Product no longer exists: " + id));
                if (p.isUnderstock() && p.getOrderQuantity() > 0)
                    requireStock(products.adjustStock(s, id, p.getOrderQuantity(), p.getVersion()));
            }
            return new MutationReceipt("{}");
        });
    }

    public SaleSnapshot checkout(CheckoutCommand input) {
        Objects.requireNonNull(input, "command");
        CommandEnvelope envelope = new CommandEnvelope(input.getCommandId(), "CHECKOUT", fingerprint(input));
        final SaleSnapshot[] writtenSale = {null};
        CommittedReceipt receipt = work.write(envelope, s -> {
            Map<String, Integer> quantities = new LinkedHashMap<String, Integer>();
            for (CheckoutCommand.Line line : input.getLines()) {
                quantities.put(line.getProductId(), Math.addExact(
                        quantities.containsKey(line.getProductId()) ? quantities.get(line.getProductId()) : 0,
                        line.getQuantity()));
            }
            List<CheckoutCommand.Line> lines = new ArrayList<CheckoutCommand.Line>();
            for (Map.Entry<String, Integer> line : quantities.entrySet())
                lines.add(new CheckoutCommand.Line(line.getKey(), line.getValue()));
            CheckoutCommand command = new CheckoutCommand(input.getCommandId(), input.getCustomerType(),
                    input.getMemberId(), lines, input.getDiscountCode(), input.getRequestedRedeemedPoints(),
                    money(input.getPaymentAmount()));
            // All price/member/discount reads and writes use this same transaction/session.
            final MemberRecord[] originalMember = {null};
            CheckoutService.CheckoutData data = new CheckoutService.CheckoutData() {
                public Optional<ProductRecord> findProduct(String id) {
                    try { return products.findById(s, id); }
                    catch (SQLException e) { throw new IllegalStateException("Product read failed", e); }
                }
                public Optional<MemberRecord> findMember(String id) {
                    try {
                        Optional<MemberRecord> found = members.findById(s, id);
                        originalMember[0] = found.orElse(null);
                        return found;
                    }
                    catch (SQLException e) { throw new IllegalStateException("Member read failed", e); }
                }
            };
            StoreCheckoutPolicy policy = new StoreCheckoutPolicy(discounts.listAll(s), Instant.now());
            CheckoutService.PreparedCheckout prepared = new CheckoutService(data, policy).prepare(command);
            if (!prepared.isReady()) throw new IllegalArgumentException(prepared.getFailure().getMessage());
            long saleId = sales.reserveSaleId(s);
            // Existing Swing receipt ID is an int; reject before persisting an unrepresentable receipt.
            Math.toIntExact(saleId);
            List<NewSaleLine> saleLines = new ArrayList<NewSaleLine>();
            for (int i = 0; i < lines.size(); i++) {
                ProductRecord p = prepared.getProducts().get(i);
                int quantity = lines.get(i).getQuantity();
                requireStock(products.adjustStock(s, p.getId(), -quantity, p.getVersion()));
                saleLines.add(new NewSaleLine(i + 1, p.getId(), p.getName(), p.getDescription(), quantity,
                        p.getPrice(), money(p.getPrice().multiply(BigDecimal.valueOf(quantity)))));
            }
            CheckoutPolicy.CheckoutAmounts amounts = prepared.getAmounts();
            CheckoutPolicy.LoyaltyDecision loyalty = prepared.getLoyalty();
            SaleSnapshot inserted = sales.insertAggregate(s, saleId, new NewSale(command.getCustomerType(), command.getMemberId(),
                    OffsetDateTime.now(ZoneOffset.UTC), amounts.getSubtotal(), policy.discountCode(),
                    amounts.getDiscountPercent(), amounts.getDiscountAmount(), amounts.getTotalAmount(),
                    command.getPaymentAmount(), loyalty.getRedeemedPoints(), loyalty.getRedeemedValue(),
                    loyalty.getEarnedPoints()), saleLines);
            if (command.getCustomerType() == CustomerType.MEMBER) {
                MemberRecord member = originalMember[0];
                LoyaltyUpdateResult result = members.applyLoyalty(s, member.getId(),
                        new LoyaltyChange(saleId, loyalty.getRedeemedPoints(), loyalty.getEarnedPoints(),
                                loyalty.isFirstPurchaseEligibleAfter()),
                        member.getVersion());
                if (result != LoyaltyUpdateResult.UPDATED)
                    throw new IllegalArgumentException("Loyalty update failed: " + result);
            }
            writtenSale[0] = inserted;
            return new MutationReceipt("{\"saleId\":" + saleId + "}");
        });
        // Receipt contains only our numeric sale ID, not user-supplied JSON.
        java.util.regex.Matcher match = java.util.regex.Pattern.compile("\"saleId\"\\s*:\\s*(\\d+)").matcher(receipt.getJson());
        if (!match.find()) throw new IllegalStateException("Committed checkout receipt has no sale ID.");
        long saleId = Long.parseLong(match.group(1));
        // Only return the snapshot after UnitOfWork has acknowledged the commit.
        // A reconciled concurrent command may refer to another sale; load that receipt instead.
        if (writtenSale[0] != null && writtenSale[0].getSaleId() == saleId) return writtenSale[0];
        return work.read(s -> sales.findById(s, saleId).orElseThrow(
                () -> new IllegalStateException("Committed sale could not be loaded: " + saleId)));
    }

    public boolean login(String username, String password) {
        Optional<StaffRepository.CredentialRecord> credential = work.read(s ->
                staff.findCredentialByLogin(s, new StaffRepository.StaffLogin(username)));
        return credential.isPresent() && Argon2Credentials.verify(credential.get(), password);
    }

    private static void requireStock(StockAdjustmentResult result) {
        if (result != StockAdjustmentResult.UPDATED)
            throw new IllegalArgumentException("Stock changed or is insufficient: " + result + ". Refresh and retry.");
    }
    private static BigDecimal money(BigDecimal amount) {
        if (amount == null || amount.signum() < 0) throw new IllegalArgumentException("Invalid monetary amount.");
        return amount.setScale(2, RoundingMode.HALF_UP);
    }
    private static byte[] digest(byte[] bytes) {
        try { return MessageDigest.getInstance("SHA-256").digest(bytes); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static byte[] fingerprint(CheckoutCommand c) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF(c.getCustomerType().name());
            out.writeUTF(c.getMemberId() == null ? "" : c.getMemberId());
            out.writeUTF(c.getDiscountCode() == null ? "" : c.getDiscountCode());
            out.writeInt(c.getRequestedRedeemedPoints());
            out.writeUTF(c.getPaymentAmount().stripTrailingZeros().toPlainString());
            out.writeInt(c.getLines().size());
            for (CheckoutCommand.Line line : c.getLines()) {
                out.writeUTF(line.getProductId()); out.writeInt(line.getQuantity());
            }
            out.flush();
            return digest(bytes.toByteArray());
        } catch (IOException e) { throw new IllegalStateException(e); }
    }
}
