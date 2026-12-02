package sg.edu.nus.iss.se24_2ft.unit1.ca.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Instant;
import java.util.Calendar;
import java.util.Date;
import java.util.TimeZone;
import java.util.List;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.DiscountRepository.DiscountRecord;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.MemberRepository.MemberRecord;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.ProductRepository.ProductRecord;

/**
 * BR-15/17/18/19/25: maximum eligible discount, subtotal percentage reduction,
 * $5 per redeemed point and floor(pre-discount subtotal / $10) earned points.
 * No tax or discount stacking. Money uses approved persistence decision D1:
 * BigDecimal, two decimal places, HALF_UP, NUMERIC(12,2) bounds.
 */
public final class StoreCheckoutPolicy implements CheckoutPolicy {
    private final List<DiscountRecord> discounts;
    private final Instant now;
    private DiscountRecord selected;
    private BigDecimal subtotal;

    public StoreCheckoutPolicy(List<DiscountRecord> discounts, LocalDate today) {
        this(discounts, today.atStartOfDay(PostgresStoreService.STORE_ZONE).toInstant());
    }

    public StoreCheckoutPolicy(List<DiscountRecord> discounts, Instant now) {
        this.discounts = discounts;
        this.now = now;
    }

    public static DiscountRecord select(List<DiscountRecord> discounts, MemberRecord member, LocalDate today) {
        return select(discounts, member, today.atStartOfDay(PostgresStoreService.STORE_ZONE).toInstant());
    }

    public static DiscountRecord select(List<DiscountRecord> discounts, MemberRecord member, Instant now) {
        DiscountRecord best = null;
        for (DiscountRecord d : discounts) {
            if (!available(d, now)) continue;
            if (d.isMemberOnly()) {
                if (member == null) continue;
                if ("MEMBER_FIRST".equals(d.getCode())
                        && !Boolean.TRUE.equals(member.getFirstPurchaseEligible())) continue;
                if ("MEMBER_SUBSEQ".equals(d.getCode())
                        && !Boolean.FALSE.equals(member.getFirstPurchaseEligible())) continue;
            }
            if (best == null || d.getPercent().compareTo(best.getPercent()) > 0) best = d;
        }
        return best;
    }

    private static boolean available(DiscountRecord discount, Instant now) {
        if (discount.getStartDate() == null) return true;
        Instant start = discount.getStartDate().atStartOfDay(PostgresStoreService.STORE_ZONE).toInstant();
        if (start.isAfter(now)) return false;
        if (discount.getPeriodDays() == null || discount.getPeriodDays() < 0) return true;
        // BR-12/13: preserve the executable Calendar.HOUR assignments, including
        // the exact last-second boundary, instead of inventing a full-day rule.
        Calendar end = Calendar.getInstance(TimeZone.getTimeZone(PostgresStoreService.STORE_ZONE));
        end.setTime(Date.from(start));
        end.set(Calendar.HOUR, 23);
        end.set(Calendar.MINUTE, 59);
        end.set(Calendar.SECOND, 59);
        end.add(Calendar.DATE, discount.getPeriodDays());
        return !end.toInstant().isBefore(now);
    }

    public CheckoutAmounts calculateAmounts(List<ProductRecord> products, CheckoutCommand command, MemberRecord member) {
        if (products == null || products.size() != command.getLines().size())
            throw new IllegalArgumentException("Product snapshots must match checkout lines.");
        subtotal = BigDecimal.ZERO;
        for (int i = 0; i < products.size(); i++) {
            if (products.get(i) == null || products.get(i).getPrice() == null
                    || products.get(i).getPrice().signum() < 0)
                throw new IllegalArgumentException("Product price is missing or invalid.");
            subtotal = subtotal.add(products.get(i).getPrice()
                    .multiply(BigDecimal.valueOf(command.getLines().get(i).getQuantity())));
        }
        subtotal = subtotal.setScale(2, RoundingMode.HALF_UP);
        if (subtotal.compareTo(new BigDecimal("9999999999.99")) > 0)
            throw new IllegalArgumentException("Sale subtotal exceeds NUMERIC(12,2).");
        selected = select(discounts, member, now);
        BigDecimal percent = selected == null ? BigDecimal.ZERO : selected.getPercent();
        if (percent == null || percent.signum() < 0 || percent.compareTo(new BigDecimal("100")) > 0)
            throw new IllegalArgumentException("Invalid discount percentage.");
        BigDecimal reduction = subtotal.multiply(percent).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        return new CheckoutAmounts(subtotal, percent, reduction, subtotal.subtract(reduction));
    }

    public LoyaltyDecision calculateLoyalty(CheckoutCommand command, MemberRecord member, BigDecimal total) {
        if (subtotal == null) throw new IllegalStateException("Calculate checkout amounts before loyalty.");
        int points = command.getRequestedRedeemedPoints();
        if (member != null && (!member.hasKnownBalance() || member.getLoyaltyBalance() == null)) {
            throw new IllegalArgumentException("Member loyalty balance is unknown; reconcile it before member checkout.");
        }
        if (member != null && points > member.getLoyaltyBalance())
            throw new IllegalArgumentException("Insufficient loyalty points.");
        BigDecimal value = BigDecimal.valueOf(points).multiply(new BigDecimal("5"));
        if (value.compareTo(total) > 0)
            throw new IllegalArgumentException("Redeemed points cannot exceed the sale total.");
        int earned = member == null ? 0 : subtotal.divideToIntegralValue(new BigDecimal("10")).intValueExact();
        return new LoyaltyDecision(points, value, earned, false);
    }

    public String discountCode() { return selected == null ? null : selected.getCode(); }
}
