package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.ReadSession;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.WriteSession;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * Persistence contract for products.
 * Implementations must use the supplied UnitOfWork session.
 * They must never open or commit their own transactions.
 */
public interface ProductRepository {

    Optional<ProductRecord> findById(
            ReadSession session, String productId) throws SQLException;

    Optional<ProductRecord> findByBarcode(
            ReadSession session, String barcode) throws SQLException;

    List<ProductRecord> listAll(ReadSession session) throws SQLException;

    List<ProductRecord> listUnderstock(ReadSession session)
            throws SQLException;

    void insert(WriteSession session, NewProduct product)
            throws SQLException;

    StockAdjustmentResult adjustStock(
            WriteSession session,
            String productId,
            int signedDelta,
            long expectedVersion) throws SQLException;

    enum StockAdjustmentResult {
        UPDATED,
        NO_CHANGE,
        NOT_FOUND,
        VERSION_CONFLICT,
        INSUFFICIENT_STOCK
    }

    final class NewProduct {
        private final String id;
        private final String categoryId;
        private final String name;
        private final String description;
        private final int quantity;
        private final BigDecimal price;
        private final String barcode;
        private final int threshold;
        private final int orderQuantity;

        public NewProduct(
                String id,
                String categoryId,
                String name,
                String description,
                int quantity,
                BigDecimal price,
                String barcode,
                int threshold,
                int orderQuantity) {

            this.id = required(id, "id");
            this.categoryId = required(categoryId, "categoryId");
            this.name = required(name, "name");
            this.description = description;
            this.barcode = required(barcode, "barcode");

            if (quantity < 0 || threshold < 0 || orderQuantity < 0) {
                throw new IllegalArgumentException(
                        "Quantity, threshold and order quantity cannot be negative.");
            }

            if (price == null || price.signum() < 0) {
                throw new IllegalArgumentException(
                        "Price must be present and non-negative.");
            }

            this.quantity = quantity;
            this.price = price;
            this.threshold = threshold;
            this.orderQuantity = orderQuantity;
        }

        public String getId() { return id; }
        public String getCategoryId() { return categoryId; }
        public String getName() { return name; }
        public String getDescription() { return description; }
        public int getQuantity() { return quantity; }
        public BigDecimal getPrice() { return price; }
        public String getBarcode() { return barcode; }
        public int getThreshold() { return threshold; }
        public int getOrderQuantity() { return orderQuantity; }
    }

    final class ProductRecord {
        private final String id;
        private final String categoryId;
        private final String name;
        private final String description;
        private final int quantity;
        private final BigDecimal price;
        private final String barcode;
        private final int threshold;
        private final int orderQuantity;
        private final long version;

        public ProductRecord(
                String id,
                String categoryId,
                String name,
                String description,
                int quantity,
                BigDecimal price,
                String barcode,
                int threshold,
                int orderQuantity,
                long version) {

            this.id = id;
            this.categoryId = categoryId;
            this.name = name;
            this.description = description;
            this.quantity = quantity;
            this.price = price;
            this.barcode = barcode;
            this.threshold = threshold;
            this.orderQuantity = orderQuantity;
            this.version = version;
        }

        public String getId() { return id; }
        public String getCategoryId() { return categoryId; }
        public String getName() { return name; }
        public String getDescription() { return description; }
        public int getQuantity() { return quantity; }
        public BigDecimal getPrice() { return price; }
        public String getBarcode() { return barcode; }
        public int getThreshold() { return threshold; }
        public int getOrderQuantity() { return orderQuantity; }
        public long getVersion() { return version; }

        public boolean isUnderstock() {
            return quantity <= threshold;
        }
    }

    static String required(String value, String field) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(field + " is required.");
        }
        return value.trim();
    }
}