package sg.edu.nus.iss.se24_2ft.unit1.ca.service;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.MemberRepository.MemberRecord;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.ProductRepository.ProductRecord;

import java.math.BigDecimal;
import java.util.List;

/**
 * Business decisions requiring shared approval stay outside persistence.
 * Implementations must use the team's approved money and loyalty rules.
 */
public interface CheckoutPolicy {

    CheckoutAmounts calculateAmounts(
            List<ProductRecord> products,
            CheckoutCommand command,
            MemberRecord member);

    LoyaltyDecision calculateLoyalty(
            CheckoutCommand command,
            MemberRecord member,
            BigDecimal totalAmount);

    final class CheckoutAmounts {
        private final BigDecimal subtotal;
        private final BigDecimal discountPercent;
        private final BigDecimal discountAmount;
        private final BigDecimal totalAmount;

        public CheckoutAmounts(BigDecimal subtotal,
                              BigDecimal discountPercent,
                              BigDecimal discountAmount,
                              BigDecimal totalAmount) {
            if (subtotal == null || discountAmount == null || totalAmount == null) {
                throw new IllegalArgumentException("Checkout amounts are required.");
            }
            this.subtotal = subtotal;
            this.discountPercent = discountPercent;
            this.discountAmount = discountAmount;
            this.totalAmount = totalAmount;
        }

        public BigDecimal getSubtotal() { return subtotal; }
        public BigDecimal getDiscountPercent() { return discountPercent; }
        public BigDecimal getDiscountAmount() { return discountAmount; }
        public BigDecimal getTotalAmount() { return totalAmount; }
    }

    final class LoyaltyDecision {
        private final int redeemedPoints;
        private final BigDecimal redeemedValue;
        private final int earnedPoints;
        private final boolean firstPurchaseEligibleAfter;

        public LoyaltyDecision(int redeemedPoints, BigDecimal redeemedValue,
                               int earnedPoints,
                               boolean firstPurchaseEligibleAfter) {
            if (redeemedPoints < 0 || earnedPoints < 0 || redeemedValue == null
                    || redeemedValue.signum() < 0) {
                throw new IllegalArgumentException("Invalid loyalty decision.");
            }
            this.redeemedPoints = redeemedPoints;
            this.redeemedValue = redeemedValue;
            this.earnedPoints = earnedPoints;
            this.firstPurchaseEligibleAfter = firstPurchaseEligibleAfter;
        }

        public int getRedeemedPoints() { return redeemedPoints; }
        public BigDecimal getRedeemedValue() { return redeemedValue; }
        public int getEarnedPoints() { return earnedPoints; }
        public boolean isFirstPurchaseEligibleAfter() {
            return firstPurchaseEligibleAfter;
        }
    }
}
