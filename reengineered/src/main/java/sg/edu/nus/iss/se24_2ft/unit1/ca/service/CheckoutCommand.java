package sg.edu.nus.iss.se24_2ft.unit1.ca.service;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.TransactionRepository.CustomerType;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable checkout intent supplied by the presentation layer.
 * Generated timestamps and database IDs are deliberately excluded.
 */
public final class CheckoutCommand {
    private final UUID commandId;
    private final CustomerType customerType;
    private final String memberId;
    private final List<Line> lines;
    private final String discountCode;
    private final int requestedRedeemedPoints;
    private final BigDecimal paymentAmount;

    public CheckoutCommand(
            UUID commandId,
            CustomerType customerType,
            String memberId,
            List<Line> lines,
            String discountCode,
            int requestedRedeemedPoints,
            BigDecimal paymentAmount) {

        this.commandId = Objects.requireNonNull(commandId, "commandId");
        this.customerType = Objects.requireNonNull(customerType, "customerType");

        if (customerType == CustomerType.PUBLIC && memberId != null) {
            throw new IllegalArgumentException("Public checkout cannot contain a member ID.");
        }
        if (customerType == CustomerType.MEMBER
                && (memberId == null || memberId.trim().isEmpty())) {
            throw new IllegalArgumentException("Member checkout requires a member ID.");
        }
        if (lines == null || lines.isEmpty()) {
            throw new IllegalArgumentException("At least one checkout line is required.");
        }
        for (Line line : lines) {
            if (line == null) throw new IllegalArgumentException("Checkout lines cannot be null.");
        }
        if (customerType == CustomerType.PUBLIC && requestedRedeemedPoints != 0) {
            throw new IllegalArgumentException("Public checkout cannot redeem loyalty points.");
        }
        if (requestedRedeemedPoints < 0) {
            throw new IllegalArgumentException("Redeemed points cannot be negative.");
        }
        if (paymentAmount == null || paymentAmount.signum() < 0) {
            throw new IllegalArgumentException("Payment amount cannot be negative.");
        }
        // Legacy payment entry accepts cents only; never round an insufficient tender upwards.
        try { paymentAmount = paymentAmount.setScale(2, java.math.RoundingMode.UNNECESSARY); }
        catch (ArithmeticException invalidPrecision) {
            throw new IllegalArgumentException("Payment amount must be an exact number of cents.", invalidPrecision);
        }
        if (paymentAmount.compareTo(new BigDecimal("9999999999.99")) > 0)
            throw new IllegalArgumentException("Payment amount exceeds NUMERIC(12,2).");

        this.memberId = memberId == null ? null : memberId.trim();
        this.lines = Collections.unmodifiableList(new ArrayList<Line>(lines));
        this.discountCode = discountCode == null || discountCode.trim().isEmpty()
                ? null : discountCode.trim();
        this.requestedRedeemedPoints = requestedRedeemedPoints;
        this.paymentAmount = paymentAmount;
    }

    public UUID getCommandId() { return commandId; }
    public CustomerType getCustomerType() { return customerType; }
    public String getMemberId() { return memberId; }
    public List<Line> getLines() { return lines; }
    public String getDiscountCode() { return discountCode; }
    public int getRequestedRedeemedPoints() { return requestedRedeemedPoints; }
    public BigDecimal getPaymentAmount() { return paymentAmount; }

    public static final class Line {
        private final String productId;
        private final int quantity;

        public Line(String productId, int quantity) {
            if (productId == null || productId.trim().isEmpty()) {
                throw new IllegalArgumentException("Product ID is required.");
            }
            if (quantity <= 0) {
                throw new IllegalArgumentException("Quantity must be positive.");
            }
            this.productId = productId.trim();
            this.quantity = quantity;
        }

        public String getProductId() { return productId; }
        public int getQuantity() { return quantity; }
    }
}
