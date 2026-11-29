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
 * Imports the non-transactional legacy master data.
 * Transaction and vendor imports are added in the next implementation step.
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

        CommandEnvelope command = new CommandEnvelope(
                commandId, "LEGACY_MASTER_DATA_IMPORT", fingerprint);

        UnitOfWork.CommittedReceipt receipt = unitOfWork.write(command,
                new UnitOfWork.WriteWork() {
                    @Override
                    public MutationReceipt execute(WriteSession session) throws Exception {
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

                        return new MutationReceipt(report.toJson());
                    }
                });

        return receipt.getJson();
    }

    private void importCategories(
            WriteSession session, Path directory, ImportReport report) throws Exception {
        Path file = directory.resolve("Category.dat");
        if (!Files.exists(file)) {
            report.warning("Category.dat not found.");
            return;
        }

        List<String> rows = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 0; i < rows.size(); i++) {
            String row = rows.get(i).trim();
            if (row.isEmpty()) continue;

            try {
                String[] fields = row.split(",", -1);
                requireFields(fields, 2);
                String id = required(fields[0], "category ID");
                String name = required(fields[1], "category name");

                if (categories.findById(session, id).isPresent()) {
                    report.skipped("Category.dat", i + 1, "Category already exists: " + id);
                    continue;
                }

                categories.insert(session, new NewCategory(id, name));
                report.categoryImported++;
            } catch (IllegalArgumentException ex) {
                report.issue("Category.dat", i + 1, ex.getMessage());
            }
        }
    }

    private void importProducts(
            WriteSession session, Path directory, ImportReport report) throws Exception {
        Path file = directory.resolve("Products.dat");
        if (!Files.exists(file)) {
            report.warning("Products.dat not found.");
            return;
        }

        List<String> rows = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 0; i < rows.size(); i++) {
            String row = rows.get(i).trim();
            if (row.isEmpty()) continue;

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
                    report.skipped("Products.dat", i + 1,
                            "Category does not exist: " + categoryId);
                    continue;
                }
                if (products.findById(session, id).isPresent()) {
                    report.skipped("Products.dat", i + 1,
                            "Product ID already exists: " + id);
                    continue;
                }
                if (products.findByBarcode(session, barcode).isPresent()) {
                    report.skipped("Products.dat", i + 1,
                            "Barcode already exists: " + barcode);
                    continue;
                }

                products.insert(session, new NewProduct(
                        id, categoryId, name, description, quantity,
                        price, barcode, threshold, orderQuantity));
                report.productImported++;
            } catch (IllegalArgumentException ex) {
                report.issue("Products.dat", i + 1, ex.getMessage());
            }
        }
    }

    private void importMembers(
            WriteSession session, Path directory, ImportReport report) throws Exception {
        Path file = directory.resolve("Members.dat");
        if (!Files.exists(file)) {
            report.warning("Members.dat not found.");
            return;
        }

        List<String> rows = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 0; i < rows.size(); i++) {
            String row = rows.get(i).trim();
            if (row.isEmpty()) continue;

            try {
                String[] f = row.split(",", -1);
                requireFields(f, 3);

                String name = required(f[0], "member name");
                String id = required(f[1], "member ID");
                int legacyBalance = integer(f[2], "loyalty balance");
                Integer balance = legacyBalance < 0 ? null : Integer.valueOf(legacyBalance);

                if (members.findById(session, id).isPresent()) {
                    report.skipped("Members.dat", i + 1, "Member already exists: " + id);
                    continue;
                }

                // Legacy data does not establish first-purchase eligibility.
                members.insert(session, new NewMember(id, name, balance, (Boolean) null));
                report.memberImported++;
            } catch (IllegalArgumentException ex) {
                report.issue("Members.dat", i + 1, ex.getMessage());
            }
        }
    }

    private void importDiscounts(
            WriteSession session, Path directory, ImportReport report) throws Exception {
        Path file = directory.resolve("Discounts.dat");
        if (!Files.exists(file)) {
            report.warning("Discounts.dat not found.");
            return;
        }

        List<String> rows = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 0; i < rows.size(); i++) {
            String row = rows.get(i).trim();
            if (row.isEmpty()) continue;

            try {
                String[] f = row.split(",", -1);
                requireFields(f, 6);

                String code = required(f[0], "discount code");
                String description = required(f[1], "discount description");
                LocalDate startDate = "ALWAYS".equalsIgnoreCase(f[2].trim())
                        ? null : LocalDate.parse(required(f[2], "start date"));
                Integer periodDays = "ALWAYS".equalsIgnoreCase(f[3].trim())
                        ? null : Integer.valueOf(integer(f[3], "period days"));
                BigDecimal percent = decimal(f[4], "discount percentage");
                boolean memberOnly = "M".equalsIgnoreCase(f[5].trim());

                if (discounts.findByCode(session, code).isPresent()) {
                    report.skipped("Discounts.dat", i + 1,
                            "Discount already exists: " + code);
                    continue;
                }

                discounts.insert(session, new NewDiscount(
                        code, description, startDate, periodDays, percent, memberOnly));
                report.discountImported++;
            } catch (IllegalArgumentException ex) {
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
                String row = rows.get(i).trim();
                if (row.isEmpty()) continue;

                try {
                    String[] f = row.split(",", 2);
                    requireFields(f, 2);
                    String name = required(f[0], "vendor name");
                    String description = required(f[1], "vendor description");

                    if (!categories.findById(session, categoryId).isPresent()) {
                        report.skipped(filename, i + 1,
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
                    previous.categoryIds.add(categoryId);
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
                vendors.linkToCategory(session, vendorId, categoryId);
                report.vendorLinksProcessed++;
            }
        }
    }

    private void importTransactions(
            WriteSession session, Path directory, ImportReport report) throws Exception {
        Path file = directory.resolve("Transactions.dat");
        if (!Files.exists(file)) {
            report.warning("Transactions.dat not found.");
            return;
        }

        List<String> rows = Files.readAllLines(file, StandardCharsets.UTF_8);
        Map<Long, List<TransactionRow>> groups =
                new LinkedHashMap<Long, List<TransactionRow>>();

        for (int i = 0; i < rows.size(); i++) {
            String row = rows.get(i).trim();
            if (row.isEmpty()) continue;

            try {
                String[] f = row.split(",", -1);
                requireFields(f, 5);

                long saleId = Long.parseLong(required(f[0], "sale ID"));
                String productId = required(f[1], "product ID");
                String customer = required(f[2], "customer ID");
                int quantity = integer(f[3], "quantity");
                LocalDate date = LocalDate.parse(required(f[4], "sale date"));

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
            } catch (IllegalArgumentException ex) {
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
            } else if (result.getStatus() == ImportResult.Status.ALREADY_IMPORTED) {
                report.salesAlreadyImported++;
            } else {
                report.issue("Transactions.dat", first.fileLine,
                        "Sale import conflict for source sale " + first.saleId
                                + ": " + result.getMessage());
            }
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
        return digest.digest();
    }

    private static void requireFields(String[] fields, int count) {
        if (fields.length != count) {
            throw new IllegalArgumentException(
                    "Expected " + count + " comma-separated fields but found " + fields.length);
        }
    }

    private static String required(String value, String field) {
        String result = value == null ? "" : value.trim();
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
            return new BigDecimal(required(value, field));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid " + field + ": " + value);
        }
    }

    private static final class ImportReport {
        private int categoryImported;
        private int productImported;
        private int memberImported;
        private int discountImported;
        private int vendorImported;
        private int vendorLinksProcessed;
        private int salesImported;
        private int salesAlreadyImported;
        private final List<String> issues = new ArrayList<String>();
        private final List<String> warnings = new ArrayList<String>();

        private void issue(String file, int line, String message) {
            issues.add(file + " line " + line + ": " + message);
        }

        private void skipped(String file, int line, String message) {
            issues.add(file + " line " + line + " skipped: " + message);
        }

        private void warning(String message) {
            warnings.add(message);
        }

        private String toJson() {
            return "{"
                    + "\"categoriesImported\":" + categoryImported + ","
                    + "\"productsImported\":" + productImported + ","
                    + "\"membersImported\":" + memberImported + ","
                    + "\"discountsImported\":" + discountImported + ","
                    + "\"vendorsImported\":" + vendorImported + ","
                    + "\"vendorLinksProcessed\":" + vendorLinksProcessed + ","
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