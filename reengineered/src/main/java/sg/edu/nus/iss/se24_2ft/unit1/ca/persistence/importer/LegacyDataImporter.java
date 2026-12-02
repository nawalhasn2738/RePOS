package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.importer;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.CategoryRepository;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.CategoryRepository.NewCategory;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.ProductRepository;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.ProductRepository.NewProduct;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.MemberRepository;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.MemberRepository.NewMember;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.DiscountRepository;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.DiscountRepository.NewDiscount;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.VendorRepository;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.VendorRepository.VendorRecord;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.TransactionRepository;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.TransactionRepository.CustomerType;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.TransactionRepository.LegacySaleDraft;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.TransactionRepository.LegacySaleLine;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.TransactionRepository.SourceRecordKeys;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.TransactionRepository.ImportResult;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.CommandEnvelope;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.MutationReceipt;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.WriteSession;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.UUID;

/**
 * Imports legacy master data and history atomically, with reconciliation.
 */
public final class LegacyDataImporter {
    private final UnitOfWork unitOfWork;
    private final CategoryRepository categories;
    private final ProductRepository products;
    private final MemberRepository members;
    private final DiscountRepository discounts;
    private VendorRepository vendors;
    private TransactionRepository transactions;

    public LegacyDataImporter(
            UnitOfWork unitOfWork,
            CategoryRepository categories,
            ProductRepository products,
            MemberRepository members,
            DiscountRepository discounts) {
        if (unitOfWork == null || categories == null || products == null
                || members == null || discounts == null) {
            throw new IllegalArgumentException("Importer dependencies cannot be null.");
        }
        this.unitOfWork = unitOfWork;
        this.categories = categories;
        this.products = products;
        this.members = members;
        this.discounts = discounts;
    }

    public LegacyDataImporter(
            UnitOfWork unitOfWork,
            CategoryRepository categories,
            ProductRepository products,
            MemberRepository members,
            DiscountRepository discounts,
            VendorRepository vendors,
            TransactionRepository transactions) {
        this(unitOfWork, categories, products, members, discounts);
        if (vendors == null || transactions == null) {
            throw new IllegalArgumentException("Vendor and transaction repositories cannot be null.");
        }
        this.vendors = vendors;
        this.transactions = transactions;
    }
    public String importDirectory(final Path directory) throws Exception {
        if (directory == null || !Files.isDirectory(directory)) {
            throw new IllegalArgumentException("Legacy data directory does not exist: " + directory);
        }

        final byte[] fingerprint = fingerprint(directory);
        final UUID commandId = UUID.nameUUIDFromBytes(fingerprint);
        final ImportReport report = new ImportReport();
        report.commandId = commandId.toString();
        report.scan(directory);
        final boolean[] executed = {false};

        CommandEnvelope command = new CommandEnvelope(
                commandId, "LEGACY_MASTER_DATA_IMPORT", fingerprint);

        UnitOfWork.CommittedReceipt receipt;
        try {
        receipt = unitOfWork.write(command,
                new UnitOfWork.WriteWork() {
                    @Override
                    public MutationReceipt execute(WriteSession session) throws Exception {
                        try (java.sql.PreparedStatement lock = session.getConnection().prepareStatement("SELECT pg_advisory_xact_lock(726391, 999)")) {
                            lock.execute();
                        }
                        executed[0] = true;
                        importCategories(session, directory, report);
                        importProducts(session, directory, report);
                        importMembers(session, directory, report);
                        importDiscounts(session, directory, report);

                        if (vendors != null) {
                            importVendors(session, directory, report);
                        }
                        if (transactions != null) {
                            importTransactions(session, directory, report);
                        }
                        if (Files.exists(directory.resolve("Storekeepers.dat"))) {
                            report.warning("Storekeepers.dat not imported: it contains plaintext "
                                    + "passwords. Provision secure credentials separately.");
                        }

                        if (!java.util.Arrays.equals(fingerprint, fingerprint(directory)))
                            report.issue("Input", 0, "Source files changed during import");
                        if (!report.issues.isEmpty()) throw new ImportFailure(report.toJson());
                        return new MutationReceipt(report.toJson());
                    }
                });
        } catch (UnitOfWork.OutcomeUnknownException uncertain) {
            throw uncertain;
        } catch (UnitOfWork.PersistenceException failure) {
            for (Throwable cause = failure; cause != null; cause = cause.getCause())
                if (cause instanceof ImportFailure) throw (ImportFailure) cause;
            report.issue("Database", 0, "Import aborted; no batch changes committed. Check schema, constraints and connectivity.");
            throw new ImportFailure(report.toJson());
        }

        return receipt.getJson().replaceFirst("\\{", "{\"replayed\":" + !executed[0] + ",");
    }

    private void importCategories(
            WriteSession session, Path directory, ImportReport report) throws Exception {
        Path file = directory.resolve("Category.dat");
        if (!Files.exists(file)) {
            report.issue("Input", 0, "Category.dat not found.");
            return;
        }

        List<String> rows = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 0; i < rows.size(); i++) {
            String row = rows.get(i);
            if (row.trim().isEmpty()) continue;

            try {
                String[] fields = row.split(",", -1);
                requireFields(fields, 2);
                String id = required(fields[0], "category ID");
                String name = required(fields[1], "category name");

                if (categories.findById(session, id).isPresent()) {
                    if (!categories.findById(session, id).get().getName().equals(name))
                        report.issue("Category.dat", i + 1, "Conflicting category: " + id);
                    else report.skipped("Category.dat", i + 1, "Identical category: " + id);
                    continue;
                }

                categories.insert(session, new NewCategory(id, name));
                report.categoryImported++;
            } catch (IllegalArgumentException | java.time.DateTimeException ex) {
                report.issue("Category.dat", i + 1, ex.getMessage());
            }
        }
    }

    private void importProducts(
            WriteSession session, Path directory, ImportReport report) throws Exception {
        Path file = directory.resolve("Products.dat");
        if (!Files.exists(file)) {
            report.issue("Input", 0, "Products.dat not found.");
            return;
        }

        List<String> rows = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 0; i < rows.size(); i++) {
            String row = rows.get(i);
            if (row.trim().isEmpty()) continue;

            try {
                String[] f = row.split(",", -1);
                requireFields(f, 8);

                String id = required(f[0], "product ID");
                int slash = id.indexOf('/');
                if (slash <= 0 || slash == id.length() - 1) {
                    throw new IllegalArgumentException("Invalid product ID: " + id);
                }
                String categoryId = id.substring(0, slash);
                String name = required(f[1], "product name");
                String description = f[2];
                int quantity = integer(f[3], "quantity");
                BigDecimal price = decimal(f[4], "price");
                String barcode = required(f[5], "barcode");
                int threshold = integer(f[6], "reorder threshold");
                int orderQuantity = integer(f[7], "order quantity");

                if (!categories.findById(session, categoryId).isPresent()) {
                    report.issue("Products.dat", i + 1,
                            "Category does not exist: " + categoryId);
                    continue;
                }
                if (products.findById(session, id).isPresent()) {
                    ProductRepository.ProductRecord old = products.findById(session, id).get();
                    if (!old.getCategoryId().equals(categoryId) || !old.getName().equals(name)
                            || !java.util.Objects.equals(old.getDescription(), description) || old.getQuantity() != quantity
                            || old.getPrice().compareTo(price) != 0 || !old.getBarcode().equals(barcode)
                            || old.getThreshold() != threshold || old.getOrderQuantity() != orderQuantity)
                        report.issue("Products.dat", i + 1, "Conflicting product: " + id);
                    else { seedSequence(session, categoryId, id); report.skipped("Products.dat", i + 1, "Identical product: " + id); }
                    continue;
                }
                if (products.findByBarcode(session, barcode).isPresent()) {
                    report.issue("Products.dat", i + 1,
                            "Barcode already exists: " + barcode);
                    continue;
                }

                products.insert(session, new NewProduct(
                        id, categoryId, name, description, quantity,
                        price, barcode, threshold, orderQuantity));
                seedSequence(session, categoryId, id);
                report.productImported++;
            } catch (IllegalArgumentException | java.time.DateTimeException ex) {
                report.issue("Products.dat", i + 1, ex.getMessage());
            }
        }
    }

    private void importMembers(
            WriteSession session, Path directory, ImportReport report) throws Exception {
        Path file = directory.resolve("Members.dat");
        if (!Files.exists(file)) {
            report.issue("Input", 0, "Members.dat not found.");
            return;
        }

        List<String> rows = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 0; i < rows.size(); i++) {
            String row = rows.get(i);
            if (row.trim().isEmpty()) continue;

            try {
                String[] f = row.split(",", -1);
                requireFields(f, 3);

                String name = required(f[0], "member name");
                String id = required(f[1], "member ID");
                int legacyBalance = integer(f[2], "loyalty balance");
                if (legacyBalance < -1) throw new IllegalArgumentException("Unrecognized negative loyalty balance");
                Integer balance = legacyBalance == -1 ? null : Integer.valueOf(legacyBalance);

                if (members.findById(session, id).isPresent()) {
                    MemberRepository.MemberRecord old = members.findById(session, id).get();
                    if (!old.getName().equals(name) || !java.util.Objects.equals(old.getLoyaltyBalance(), balance)
                            || old.getFirstPurchaseEligible() != null)
                        report.issue("Members.dat", i + 1, "Conflicting member: " + id);
                    else { opening(session, id, balance, i + 1); report.skipped("Members.dat", i + 1, "Identical member: " + id); }
                    continue;
                }

                // Legacy data does not establish first-purchase eligibility.
                members.insert(session, new NewMember(id, name, balance, (Boolean) null));
                opening(session, id, balance, i + 1);
                report.memberImported++;
            } catch (IllegalArgumentException | java.time.DateTimeException ex) {
                report.issue("Members.dat", i + 1, ex.getMessage());
            }
        }
    }

    private void importDiscounts(
            WriteSession session, Path directory, ImportReport report) throws Exception {
        Path file = directory.resolve("Discounts.dat");
        if (!Files.exists(file)) {
            report.issue("Input", 0, "Discounts.dat not found.");
            return;
        }

        List<String> rows = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 0; i < rows.size(); i++) {
            String row = rows.get(i);
            if (row.trim().isEmpty()) continue;

            try {
                String[] f = row.split(",", -1);
                requireFields(f, 6);

                String code = required(f[0], "discount code");
                if (!code.equals(code.toUpperCase(java.util.Locale.ROOT)))
                    throw new IllegalArgumentException("Discount code would be normalized; review source: " + code);
                String description = required(f[1], "discount description");
                LocalDate startDate = "ALWAYS".equalsIgnoreCase(f[2].trim())
                        ? null : LocalDate.parse(required(f[2], "start date"));
                Integer periodDays = "ALWAYS".equalsIgnoreCase(f[3].trim())
                        ? null : Integer.valueOf(integer(f[3], "period days"));
                BigDecimal percent = decimal(f[4], "discount percentage");
                if (!f[5].equals("M") && !f[5].equals("A")) throw new IllegalArgumentException("Unknown discount audience");
                boolean memberOnly = "M".equals(f[5]);

                if (discounts.findByCode(session, code).isPresent()) {
                    DiscountRepository.DiscountRecord old = discounts.findByCode(session, code).get();
                    if (!old.getDescription().equals(description) || !java.util.Objects.equals(old.getStartDate(), startDate)
                            || !java.util.Objects.equals(old.getPeriodDays(), periodDays)
                            || old.getPercent().compareTo(percent) != 0 || old.isMemberOnly() != memberOnly)
                        report.issue("Discounts.dat", i + 1, "Conflicting discount: " + code);
                    else report.skipped("Discounts.dat", i + 1, "Identical discount: " + code);
                    continue;
                }

                discounts.insert(session, new NewDiscount(
                        code, description, startDate, periodDays, percent, memberOnly));
                report.discountImported++;
            } catch (IllegalArgumentException | java.time.DateTimeException ex) {
                report.issue("Discounts.dat", i + 1, ex.getMessage());
            }
        }
    }

    private void importVendors(
            WriteSession session, Path directory, ImportReport report) throws Exception {
        List<Path> files = new ArrayList<Path>();
        try (java.util.stream.Stream<Path> stream = Files.list(directory)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().matches("Vendors[A-Z]{3}\\.dat"))
                    .forEach(files::add);
        }
        Collections.sort(files, Comparator.comparing(
                p -> p.getFileName().toString()));

        Map<String, VendorRecord> existing = new LinkedHashMap<String, VendorRecord>();
        Map<String, VendorDraft> source = new LinkedHashMap<String, VendorDraft>();
        Set<String> sourceCategories = new LinkedHashSet<String>();

        for (Path path : files) {
            String filename = path.getFileName().toString();
            String categoryId = filename.substring(7, 10);
            sourceCategories.add(categoryId);

            List<String> rows = Files.readAllLines(path, StandardCharsets.UTF_8);
            for (int i = 0; i < rows.size(); i++) {
                String row = rows.get(i);
                if (row.trim().isEmpty()) continue;

                try {
                    String[] f = row.split(",", 2);
                    requireFields(f, 2);
                    String name = required(f[0], "vendor name");
                    String description = required(f[1], "vendor description");

                    if (!categories.findById(session, categoryId).isPresent()) {
                        report.issue(filename, i + 1,
                                "Category does not exist: " + categoryId);
                        continue;
                    }

                    VendorDraft previous = source.get(name);
                    if (previous != null && !previous.description.equals(description)) {
                        report.issue(filename, i + 1,
                                "Conflicting descriptions for vendor: " + name);
                        continue;
                    }

                    if (previous == null) {
                        previous = new VendorDraft(name, description);
                        source.put(name, previous);
                    }
                    if (!previous.categoryIds.add(categoryId)) report.skipped(filename, i + 1, "Identical vendor/category row");
                } catch (IllegalArgumentException ex) {
                    report.issue(filename, i + 1, ex.getMessage());
                }
            }
        }

        for (String categoryId : sourceCategories) {
            for (VendorRecord record : vendors.listByCategory(session, categoryId)) {
                VendorRecord previous = existing.get(record.getName());
                if (previous == null) {
                    existing.put(record.getName(), record);
                }
            }
        }

        for (VendorDraft draft : source.values()) {
            VendorRecord record = existing.get(draft.name);
            long vendorId;

            if (record != null) {
                if (!safeEquals(record.getDescription(), draft.description)) {
                    report.issue("Vendor import", 0,
                            "Existing vendor has a conflicting description: " + draft.name);
                    continue;
                }
                vendorId = record.getId();
            } else {
                vendorId = vendors.insert(session, draft.name, draft.description);
                report.vendorImported++;
            }

            for (String categoryId : draft.categoryIds) {
                if (record != null && record.getCategoryIds().contains(categoryId))
                    report.skipped("Vendor import", 0, "Identical vendor/category association: " + draft.name + "/" + categoryId);
                else {
                    vendors.linkToCategory(session, vendorId, categoryId);
                    report.vendorLinksImported++;
                }
                report.vendorLinksProcessed++;
            }
        }
    }

    private void importTransactions(
            WriteSession session, Path directory, ImportReport report) throws Exception {
        Path file = directory.resolve("Transactions.dat");
        if (!Files.exists(file)) {
            report.issue("Input", 0, "Transactions.dat not found.");
            return;
        }

        List<String> rows = Files.readAllLines(file, StandardCharsets.UTF_8);
        Map<Long, List<TransactionRow>> groups =
                new LinkedHashMap<Long, List<TransactionRow>>();

        for (int i = 0; i < rows.size(); i++) {
            String row = rows.get(i);
            if (row.trim().isEmpty()) continue;

            try {
                String[] f = row.split(",", -1);
                requireFields(f, 5);

                long saleId = Long.parseLong(required(f[0], "sale ID"));
                String productId = required(f[1], "product ID");
                String customer = required(f[2], "customer ID");
                int quantity = integer(f[3], "quantity");
                LocalDate date = LocalDate.parse(required(f[4], "sale date"));
                if (saleId < 0 || quantity <= 0) throw new IllegalArgumentException("Invalid sale ID or quantity");

                CustomerType type = "PUBLIC".equalsIgnoreCase(customer)
                        ? CustomerType.PUBLIC : CustomerType.MEMBER;
                String memberId = type == CustomerType.PUBLIC ? null : customer;

                TransactionRow transactionRow = new TransactionRow(
                        i, i + 1, saleId, productId, type, memberId, quantity, date);

                List<TransactionRow> group = groups.get(Long.valueOf(saleId));
                if (group == null) {
                    group = new ArrayList<TransactionRow>();
                    groups.put(Long.valueOf(saleId), group);
                }
                group.add(transactionRow);
            } catch (IllegalArgumentException | java.time.DateTimeException ex) {
                report.issue("Transactions.dat", i + 1, ex.getMessage());
            }
        }

        for (Map.Entry<Long, List<TransactionRow>> entry : groups.entrySet()) {
            List<TransactionRow> group = entry.getValue();
            TransactionRow first = group.get(0);
            boolean invalid = false;
            List<LegacySaleLine> saleLines = new ArrayList<LegacySaleLine>();
            List<String> lineKeys = new ArrayList<String>();

            for (TransactionRow row : group) {
                if (row.customerType != first.customerType
                        || !safeEquals(row.memberId, first.memberId)
                        || !row.saleDate.equals(first.saleDate)) {
                    report.issue("Transactions.dat", row.fileLine,
                            "Sale group has inconsistent customer or date; sale skipped.");
                    invalid = true;
                    break;
                }

                if (!products.findById(session, row.productId).isPresent()) {
                    report.issue("Transactions.dat", row.fileLine,
                            "Unknown product " + row.productId + "; sale skipped.");
                    invalid = true;
                    break;
                }

                saleLines.add(new LegacySaleLine(
                        row.sourceOrdinal, row.productId, row.quantity));
                lineKeys.add("row:" + row.fileLine);
            }

            if (invalid) continue;

            if (first.customerType == CustomerType.MEMBER
                    && !members.findById(session, first.memberId).isPresent()) {
                report.issue("Transactions.dat", first.fileLine,
                        "Unknown member " + first.memberId + "; sale skipped.");
                continue;
            }

            LegacySaleDraft draft = new LegacySaleDraft(
                    first.saleId, first.customerType, first.memberId,
                    first.saleDate, saleLines);

            SourceRecordKeys keys = new SourceRecordKeys(
                    "Transactions.dat", String.valueOf(first.saleId), lineKeys);

            ImportResult result = transactions.importLegacyAggregate(
                    session, draft, keys);

            if (result.getStatus() == ImportResult.Status.INSERTED) {
                report.salesImported++;
                report.saleLinesImported += saleLines.size();
            } else if (result.getStatus() == ImportResult.Status.ALREADY_IMPORTED) {
                report.salesAlreadyImported++;
                report.skipped += saleLines.size();
            } else {
                report.issue("Transactions.dat", first.fileLine,
                        "Sale import conflict for source sale " + first.saleId
                                + ": " + result.getMessage());
            }
        }
    }

    public static final class ImportFailure extends RuntimeException {
        public ImportFailure(String summary) { super(summary); }
    }

    private static void seedSequence(WriteSession session, String category, String id) throws Exception {
        long suffix;
        try { suffix = Long.parseLong(id.substring(id.indexOf('/') + 1)); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("Product suffix is not numeric: " + id); }
        if (suffix < 0 || suffix == Long.MAX_VALUE) throw new IllegalArgumentException("Product suffix outside allocation range: " + id);
        // Allocator increments existing next_value before returning it, so store the highest imported suffix.
        try (java.sql.PreparedStatement ps = session.getConnection().prepareStatement(
                "INSERT INTO category_product_sequences(category_id,next_value) VALUES (?,?) "
                + "ON CONFLICT(category_id) DO UPDATE SET next_value=GREATEST(category_product_sequences.next_value,EXCLUDED.next_value)")) {
            ps.setString(1, category); ps.setLong(2, Math.max(1, suffix)); ps.executeUpdate();
        }
    }

    private static void opening(WriteSession session, String id, Integer balance, int line) throws Exception {
        if (balance == null) return;
        try (java.sql.PreparedStatement query = session.getConnection().prepareStatement(
                "SELECT points_delta,balance_after FROM loyalty_movements WHERE member_id=? AND movement_kind='MIGRATION_OPENING'")) {
            query.setString(1, id);
            try (java.sql.ResultSet rs = query.executeQuery()) {
                if (rs.next()) {
                    if (rs.getInt(1) != balance || rs.getInt(2) != balance || rs.next())
                        throw new IllegalArgumentException("Conflicting opening movement for member: " + id);
                    return;
                }
            }
        }
        try (java.sql.PreparedStatement ps = session.getConnection().prepareStatement(
                "INSERT INTO loyalty_movements(member_id,sale_id,movement_kind,points_delta,balance_after,provenance) "
                + "VALUES (?,NULL,'MIGRATION_OPENING',?,?,?)")) {
            ps.setString(1, id); ps.setInt(2, balance); ps.setInt(3, balance);
            ps.setString(4, "Members.dat line " + line + "; imported opening snapshot, not historical earning"); ps.executeUpdate();
        }
    }

    private static boolean safeEquals(String first, String second) {
        return first == null ? second == null : first.equals(second);
    }

    private static final class VendorDraft {
        private final String name;
        private final String description;
        private final Set<String> categoryIds = new LinkedHashSet<String>();

        private VendorDraft(String name, String description) {
            this.name = name;
            this.description = description;
        }
    }

    private static final class TransactionRow {
        private final int sourceOrdinal;
        private final int fileLine;
        private final long saleId;
        private final String productId;
        private final CustomerType customerType;
        private final String memberId;
        private final int quantity;
        private final LocalDate saleDate;

        private TransactionRow(int sourceOrdinal, int fileLine, long saleId,
                               String productId, CustomerType customerType,
                               String memberId, int quantity, LocalDate saleDate) {
            this.sourceOrdinal = sourceOrdinal;
            this.fileLine = fileLine;
            this.saleId = saleId;
            this.productId = productId;
            this.customerType = customerType;
            this.memberId = memberId;
            this.quantity = quantity;
            this.saleDate = saleDate;
        }
    }
    private static byte[] fingerprint(Path directory)
            throws IOException, NoSuchAlgorithmException {
        List<Path> files = new ArrayList<Path>();
        try (java.util.stream.Stream<Path> stream = Files.list(directory)) {
            stream.filter(Files::isRegularFile).forEach(files::add);
        }
        Collections.sort(files, Comparator.comparing(
                p -> p.getFileName().toString()));

        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (Path file : files) {
            digest.update(file.getFileName().toString().getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(Files.readAllBytes(file));
            digest.update((byte) 0);
        }
        digest.update("RePOS-import-v2".getBytes(StandardCharsets.UTF_8));
        return digest.digest();
    }

    private static void requireFields(String[] fields, int count) {
        if (fields.length != count) {
            throw new IllegalArgumentException(
                    "Expected " + count + " comma-separated fields but found " + fields.length);
        }
    }

    private static String required(String value, String field) {
        String result = value == null ? "" : value;
        if (!result.equals(result.trim())) throw new IllegalArgumentException(field + " contains surrounding whitespace; review source");
        if (result.isEmpty()) {
            throw new IllegalArgumentException(field + " cannot be empty.");
        }
        return result;
    }

    private static int integer(String value, String field) {
        try {
            return Integer.parseInt(required(value, field));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid " + field + ": " + value);
        }
    }

    private static BigDecimal decimal(String value, String field) {
        try {
            BigDecimal amount = new BigDecimal(required(value, field));
            try { amount = amount.setScale(2, java.math.RoundingMode.UNNECESSARY); }
            catch (ArithmeticException ex) { throw new IllegalArgumentException(field + " contains fractional cents"); }
            if (amount.signum() < 0 || amount.compareTo(new BigDecimal("9999999999.99")) > 0)
                throw new IllegalArgumentException(field + " outside supported range");
            return amount;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid " + field + ": " + value);
        }
    }

    private static final class ImportReport {
        private String commandId;
        private int sourceRows, blankRows, skipped, saleLinesImported;
        private final Map<String, Integer> sourceCounts = new LinkedHashMap<String, Integer>();
        private void scan(Path directory) throws Exception {
            try (java.util.stream.Stream<Path> paths = Files.list(directory)) {
                for (Path path : (Iterable<Path>) paths.sorted()::iterator) {
                    if (!Files.isRegularFile(path)) continue;
                    String name = path.getFileName().toString();
                    if (name.equals("Storekeepers.dat")) {
                        int count = (int) Files.readAllLines(path, StandardCharsets.UTF_8).stream().filter(row -> !row.trim().isEmpty()).count();
                        sourceCounts.put(name, count); sourceRows += count; skipped += count; continue;
                    }
                    if (!(name.matches("Vendors[A-Z]{3}\\.dat") || java.util.Arrays.asList("Category.dat", "Products.dat", "Members.dat", "Discounts.dat", "Transactions.dat").contains(name))) {
                        warning("Unmapped file retained at source: " + name); continue;
                    }
                    int count = 0;
                    for (String row : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                        if (row.trim().isEmpty()) blankRows++; else count++;
                    }
                    sourceCounts.put(name, count); sourceRows += count;
                }
            }
        }
        private int categoryImported;
        private int productImported;
        private int memberImported;
        private int discountImported;
        private int vendorImported;
        private int vendorLinksProcessed, vendorLinksImported;
        private int salesImported;
        private int salesAlreadyImported;
        private final List<String> issues = new ArrayList<String>();
        private final List<String> warnings = new ArrayList<String>();

        private void issue(String file, int line, String message) {
            issues.add(file + " line " + line + ": " + message);
        }

        private void skipped(String file, int line, String message) {
            skipped++;
            warnings.add(file + " line " + line + " skipped: " + message);
        }

        private void warning(String message) {
            warnings.add(message);
        }

        private String toJson() {
            StringBuilder counts = new StringBuilder("{");
            for (Map.Entry<String, Integer> entry : sourceCounts.entrySet()) {
                if (counts.length() > 1) counts.append(',');
                counts.append('"').append(escapeJson(entry.getKey())).append("\":").append(entry.getValue());
            }
            counts.append('}');
            return "{\"commandId\":\"" + commandId + "\",\"sourceCounts\":" + counts + ",\"sourceRows\":" + sourceRows
                    + ",\"blankRows\":" + blankRows + ",\"skippedRows\":" + skipped
                    + ",\"errorCount\":" + issues.size() + ",\"saleLinesImported\":" + saleLinesImported + ","
                    + "\"categoriesImported\":" + categoryImported + ","
                    + "\"productsImported\":" + productImported + ","
                    + "\"membersImported\":" + memberImported + ","
                    + "\"discountsImported\":" + discountImported + ","
                    + "\"vendorsImported\":" + vendorImported + ","
                    + "\"vendorLinksProcessed\":" + vendorLinksProcessed + ",\"vendorLinksImported\":" + vendorLinksImported + ","
                    + "\"salesImported\":" + salesImported + ","
                    + "\"salesAlreadyImported\":" + salesAlreadyImported + ","
                    + "\"issues\":" + jsonArray(issues) + ","
                    + "\"warnings\":" + jsonArray(warnings)
                    + "}";
        }

        private static String jsonArray(List<String> values) {
            StringBuilder out = new StringBuilder("[");
            for (int i = 0; i < values.size(); i++) {
                if (i > 0) out.append(',');
                out.append('"').append(escapeJson(values.get(i))).append('"');
            }
            return out.append(']').toString();
        }

        private static String escapeJson(String value) {
            return value.replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("\n", "\\n")
                    .replace("\r", "\\r")
                    .replace("\t", "\\t");
        }
    }
}
