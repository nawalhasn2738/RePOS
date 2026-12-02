package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.ReadSession;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.WriteSession;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository {

    long reserveSaleId(WriteSession session) throws SQLException;

    SaleSnapshot insertAggregate(
            WriteSession session,
            long saleId,
            NewSale sale,
            List<NewSaleLine> lines) throws SQLException;

    Optional<SaleSnapshot> findById(
            ReadSession session, long saleId) throws SQLException;

    List<HistoryRow> listLineHistory(
            ReadSession session, HistoryQuery query) throws SQLException;

    ImportResult importLegacyAggregate(
            WriteSession session,
            LegacySaleDraft draft,
            SourceRecordKeys sourceKeys) throws SQLException;

    enum CustomerType {
        PUBLIC, MEMBER
    }

    enum DatePrecision {
        DATE, TIMESTAMP
    }

    enum TemporalPolicy {
        LEGACY_ENCOUNTER, TIME_ASC
    }

    final class NewSale {
        private final CustomerType customerType;
        private final String memberId;
        private final OffsetDateTime occurredAt;
        private final BigDecimal subtotal;
        private final String discountCode;
        private final BigDecimal discountPercent;
        private final BigDecimal discountAmount;
        private final BigDecimal totalAmount;
        private final BigDecimal paymentAmount;
        private final Integer redeemedPoints;
        private final BigDecimal redeemedValue;
        private final Integer earnedPoints;

        public NewSale(CustomerType customerType, String memberId,
                       OffsetDateTime occurredAt, BigDecimal subtotal,
                       String discountCode, BigDecimal discountPercent,
                       BigDecimal discountAmount, BigDecimal totalAmount,
                       BigDecimal paymentAmount, Integer redeemedPoints,
                       BigDecimal redeemedValue, Integer earnedPoints) {
            if (customerType == null || occurredAt == null) {
                throw new IllegalArgumentException(
                        "Customer type and occurrence time are required.");
            }
            if (customerType == CustomerType.PUBLIC && memberId != null) {
                throw new IllegalArgumentException(
                        "Public sale cannot have a member ID.");
            }
            if (customerType == CustomerType.MEMBER
                    && (memberId == null || memberId.trim().isEmpty())) {
                throw new IllegalArgumentException(
                        "Member sale requires a member ID.");
            }
            this.customerType = customerType;
            this.memberId = memberId;
            this.occurredAt = occurredAt;
            this.subtotal = amount(subtotal, "subtotal");
            this.discountCode = discountCode;
            this.discountPercent = optionalAmount(discountPercent, "discountPercent");
            this.discountAmount = optionalAmount(discountAmount, "discountAmount");
            this.totalAmount = amount(totalAmount, "totalAmount");
            this.paymentAmount = amount(paymentAmount, "paymentAmount");
            this.redeemedPoints = nonNegative(redeemedPoints, "redeemedPoints");
            this.redeemedValue = amount(redeemedValue, "redeemedValue");
            this.earnedPoints = nonNegative(earnedPoints, "earnedPoints");
        }

        public CustomerType getCustomerType() { return customerType; }
        public String getMemberId() { return memberId; }
        public OffsetDateTime getOccurredAt() { return occurredAt; }
        public BigDecimal getSubtotal() { return subtotal; }
        public String getDiscountCode() { return discountCode; }
        public BigDecimal getDiscountPercent() { return discountPercent; }
        public BigDecimal getDiscountAmount() { return discountAmount; }
        public BigDecimal getTotalAmount() { return totalAmount; }
        public BigDecimal getPaymentAmount() { return paymentAmount; }
        public Integer getRedeemedPoints() { return redeemedPoints; }
        public BigDecimal getRedeemedValue() { return redeemedValue; }
        public Integer getEarnedPoints() { return earnedPoints; }
    }

    final class NewSaleLine {
        private final int lineNumber;
        private final String productId;
        private final String productName;
        private final String productDescription;
        private final int quantity;
        private final BigDecimal unitPrice;
        private final BigDecimal lineAmount;

        public NewSaleLine(int lineNumber, String productId,
                           String productName, String productDescription,
                           int quantity, BigDecimal unitPrice,
                           BigDecimal lineAmount) {
            if (lineNumber <= 0 || quantity <= 0) {
                throw new IllegalArgumentException(
                        "Line number and quantity must be positive.");
            }
            this.lineNumber = lineNumber;
            this.productId = required(productId, "productId");
            this.productName = required(productName, "productName");
            this.productDescription = productDescription;
            this.quantity = quantity;
            this.unitPrice = optionalAmount(unitPrice, "unitPrice");
            this.lineAmount = optionalAmount(lineAmount, "lineAmount");
        }

        public int getLineNumber() { return lineNumber; }
        public String getProductId() { return productId; }
        public String getProductName() { return productName; }
        public String getProductDescription() { return productDescription; }
        public int getQuantity() { return quantity; }
        public BigDecimal getUnitPrice() { return unitPrice; }
        public BigDecimal getLineAmount() { return lineAmount; }
    }

    final class SaleSnapshot {
        private final long saleId;
        private final CustomerType customerType;
        private final String memberId;
        private final DatePrecision datePrecision;
        private final LocalDate saleDate;
        private final OffsetDateTime occurredAt;
        private final BigDecimal subtotal;
        private final String discountCode;
        private final BigDecimal discountPercent;
        private final BigDecimal discountAmount;
        private final BigDecimal totalAmount;
        private final BigDecimal paymentAmount;
        private final Integer redeemedPoints;
        private final BigDecimal redeemedValue;
        private final Integer earnedPoints;
        private final List<NewSaleLine> lines;

        public SaleSnapshot(long saleId, CustomerType customerType,
                            String memberId, DatePrecision datePrecision,
                            LocalDate saleDate, OffsetDateTime occurredAt,
                            BigDecimal subtotal, String discountCode,
                            BigDecimal discountPercent, BigDecimal discountAmount,
                            BigDecimal totalAmount, BigDecimal paymentAmount,
                            Integer redeemedPoints, BigDecimal redeemedValue,
                            Integer earnedPoints, List<NewSaleLine> lines) {
            this.saleId = saleId;
            this.customerType = customerType;
            this.memberId = memberId;
            this.datePrecision = datePrecision;
            this.saleDate = saleDate;
            this.occurredAt = occurredAt;
            this.subtotal = subtotal;
            this.discountCode = discountCode;
            this.discountPercent = discountPercent;
            this.discountAmount = discountAmount;
            this.totalAmount = totalAmount;
            this.paymentAmount = paymentAmount;
            this.redeemedPoints = redeemedPoints;
            this.redeemedValue = redeemedValue;
            this.earnedPoints = earnedPoints;
            this.lines = Collections.unmodifiableList(
                    new ArrayList<NewSaleLine>(lines));
        }

        public long getSaleId() { return saleId; }
        public CustomerType getCustomerType() { return customerType; }
        public String getMemberId() { return memberId; }
        public DatePrecision getDatePrecision() { return datePrecision; }
        public LocalDate getSaleDate() { return saleDate; }
        public OffsetDateTime getOccurredAt() { return occurredAt; }
        public BigDecimal getSubtotal() { return subtotal; }
        public String getDiscountCode() { return discountCode; }
        public BigDecimal getDiscountPercent() { return discountPercent; }
        public BigDecimal getDiscountAmount() { return discountAmount; }
        public BigDecimal getTotalAmount() { return totalAmount; }
        public BigDecimal getPaymentAmount() { return paymentAmount; }
        public Integer getRedeemedPoints() { return redeemedPoints; }
        public BigDecimal getRedeemedValue() { return redeemedValue; }
        public Integer getEarnedPoints() { return earnedPoints; }
        public List<NewSaleLine> getLines() { return lines; }
    }

    final class HistoryQuery {
        private final LocalDate fromInclusive;
        private final LocalDate toInclusive;
        private final TemporalPolicy temporalPolicy;
        private final ZoneId zone;

        public HistoryQuery(LocalDate fromInclusive, LocalDate toInclusive,
                            TemporalPolicy temporalPolicy, ZoneId zone) {
            if (temporalPolicy == null || zone == null) {
                throw new IllegalArgumentException(
                        "Temporal policy and zone must be explicit.");
            }
            if (fromInclusive != null && toInclusive != null
                    && fromInclusive.isAfter(toInclusive)) {
                throw new IllegalArgumentException(
                        "From date must not be after to date.");
            }
            this.fromInclusive = fromInclusive;
            this.toInclusive = toInclusive;
            this.temporalPolicy = temporalPolicy;
            this.zone = zone;
        }

        public LocalDate getFromInclusive() { return fromInclusive; }
        public LocalDate getToInclusive() { return toInclusive; }
        public TemporalPolicy getTemporalPolicy() { return temporalPolicy; }
        public ZoneId getZone() { return zone; }
    }

    final class HistoryRow {
        private final long saleId;
        private final int lineNumber;
        private final String productId;
        private final String productName;
        private final String productDescription;
        private final CustomerType customerType;
        private final String memberId;
        private final int quantity;
        private final DatePrecision datePrecision;
        private final LocalDate saleDate;
        private final OffsetDateTime occurredAt;
        private final BigDecimal unitPrice;
        private final BigDecimal lineAmount;

        public HistoryRow(long saleId, int lineNumber, String productId,
                          String productName, String productDescription,
                          CustomerType customerType, String memberId,
                          int quantity, DatePrecision datePrecision,
                          LocalDate saleDate, OffsetDateTime occurredAt,
                          BigDecimal unitPrice, BigDecimal lineAmount) {
            this.saleId = saleId;
            this.lineNumber = lineNumber;
            this.productId = productId;
            this.productName = productName;
            this.productDescription = productDescription;
            this.customerType = customerType;
            this.memberId = memberId;
            this.quantity = quantity;
            this.datePrecision = datePrecision;
            this.saleDate = saleDate;
            this.occurredAt = occurredAt;
            this.unitPrice = unitPrice;
            this.lineAmount = lineAmount;
        }

        public long getSaleId() { return saleId; }
        public int getLineNumber() { return lineNumber; }
        public String getProductId() { return productId; }
        public String getProductName() { return productName; }
        public String getProductDescription() { return productDescription; }
        public CustomerType getCustomerType() { return customerType; }
        public String getMemberId() { return memberId; }
        public int getQuantity() { return quantity; }
        public DatePrecision getDatePrecision() { return datePrecision; }
        public LocalDate getSaleDate() { return saleDate; }
        public OffsetDateTime getOccurredAt() { return occurredAt; }
        public BigDecimal getUnitPrice() { return unitPrice; }
        public BigDecimal getLineAmount() { return lineAmount; }
    }

    final class LegacySaleDraft {
        private final long sourceSaleId;
        private final CustomerType customerType;
        private final String memberId;
        private final LocalDate saleDate;
        private final List<LegacySaleLine> lines;

        public LegacySaleDraft(long sourceSaleId, CustomerType customerType,
                               String memberId, LocalDate saleDate,
                               List<LegacySaleLine> lines) {
            if (sourceSaleId < 0 || customerType == null || saleDate == null
                    || lines == null || lines.isEmpty()) {
                throw new IllegalArgumentException(
                        "Legacy sale identity, date and lines are required.");
            }
            if (customerType == CustomerType.PUBLIC && memberId != null) {
                throw new IllegalArgumentException(
                        "Public sale cannot have a member ID.");
            }
            if (customerType == CustomerType.MEMBER
                    && (memberId == null || memberId.trim().isEmpty())) {
                throw new IllegalArgumentException(
                        "Member sale requires a member ID.");
            }
            this.sourceSaleId = sourceSaleId;
            this.customerType = customerType;
            this.memberId = memberId;
            this.saleDate = saleDate;
            this.lines = Collections.unmodifiableList(
                    new ArrayList<LegacySaleLine>(lines));
        }

        public long getSourceSaleId() { return sourceSaleId; }
        public CustomerType getCustomerType() { return customerType; }
        public String getMemberId() { return memberId; }
        public LocalDate getSaleDate() { return saleDate; }
        public List<LegacySaleLine> getLines() { return lines; }
    }

    final class LegacySaleLine {
        private final int sourceLineOrdinal;
        private final String productId;
        private final int quantity;

        public LegacySaleLine(int sourceLineOrdinal, String productId,
                              int quantity) {
            if (sourceLineOrdinal < 0 || quantity <= 0) {
                throw new IllegalArgumentException(
                        "Legacy line ordinal and quantity are invalid.");
            }
            this.sourceLineOrdinal = sourceLineOrdinal;
            this.productId = required(productId, "productId");
            this.quantity = quantity;
        }

        public int getSourceLineOrdinal() { return sourceLineOrdinal; }
        public String getProductId() { return productId; }
        public int getQuantity() { return quantity; }
    }

    final class SourceRecordKeys {
        private final String sourceName;
        private final String groupKey;
        private final List<String> lineKeys;

        public SourceRecordKeys(String sourceName, String groupKey,
                                List<String> lineKeys) {
            this.sourceName = required(sourceName, "sourceName");
            this.groupKey = required(groupKey, "groupKey");
            if (lineKeys == null || lineKeys.isEmpty()) {
                throw new IllegalArgumentException("Source line keys are required.");
            }
            this.lineKeys = Collections.unmodifiableList(
                    new ArrayList<String>(lineKeys));
        }

        public String getSourceName() { return sourceName; }
        public String getGroupKey() { return groupKey; }
        public List<String> getLineKeys() { return lineKeys; }
    }

    final class ImportResult {
        public enum Status { INSERTED, ALREADY_IMPORTED, CONFLICT }
        private final Status status;
        private final Long saleId;
        private final String message;

        public ImportResult(Status status, Long saleId, String message) {
            this.status = status;
            this.saleId = saleId;
            this.message = message;
        }

        public Status getStatus() { return status; }
        public Long getSaleId() { return saleId; }
        public String getMessage() { return message; }
    }

    static String required(String value, String field) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(field + " is required.");
        }
        return value.trim();
    }

    static BigDecimal amount(BigDecimal value, String field) {
        if (value == null || value.signum() < 0 || value.scale() > 2) {
            throw new IllegalArgumentException(
                    field + " must be non-negative with at most 2 decimals.");
        }
        return value;
    }

    static BigDecimal optionalAmount(BigDecimal value, String field) {
        if (value != null && (value.signum() < 0 || value.scale() > 2)) {
            throw new IllegalArgumentException(
                    field + " must be non-negative with at most 2 decimals.");
        }
        return value;
    }

    static Integer nonNegative(Integer value, String field) {
        if (value == null || value < 0) {
            throw new IllegalArgumentException(field + " must be non-negative.");
        }
        return value;
    }
}
