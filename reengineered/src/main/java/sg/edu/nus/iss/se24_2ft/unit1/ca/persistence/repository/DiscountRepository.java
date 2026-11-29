package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.ReadSession;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.WriteSession;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface DiscountRepository {

    Optional<DiscountRecord> findByCode(
            ReadSession session, String code) throws SQLException;

    List<DiscountRecord> listAll(ReadSession session) throws SQLException;

    DiscountRecord insert(
            WriteSession session, NewDiscount discount) throws SQLException;

    final class NewDiscount {
        private final String code;
        private final String description;
        private final LocalDate startDate;
        private final Integer periodDays;
        private final BigDecimal percent;
        private final boolean memberOnly;

        public NewDiscount(String code, String description,
                           LocalDate startDate, Integer periodDays,
                           BigDecimal percent, boolean memberOnly) {
            this.code = required(code, "code").toUpperCase(java.util.Locale.ROOT);
            this.description = required(description, "description");

            if (this.code.length() > 64 || this.description.length() > 250) {
                throw new IllegalArgumentException("Discount code or description is too long.");
            }
            if ((startDate == null) != (periodDays == null)) {
                throw new IllegalArgumentException(
                        "Start date and period must both be present or both be null.");
            }
            if (periodDays != null && periodDays < 0) {
                throw new IllegalArgumentException("Period cannot be negative.");
            }
            if (percent == null || percent.compareTo(BigDecimal.ZERO) < 0
                    || percent.compareTo(new BigDecimal("100")) > 0
                    || percent.scale() > 2) {
                throw new IllegalArgumentException("Discount percent must be between 0 and 100 with at most 2 decimals.");
            }

            this.startDate = startDate;
            this.periodDays = periodDays;
            this.percent = percent;
            this.memberOnly = memberOnly;
        }

        public String getCode() { return code; }
        public String getDescription() { return description; }
        public LocalDate getStartDate() { return startDate; }
        public Integer getPeriodDays() { return periodDays; }
        public BigDecimal getPercent() { return percent; }
        public boolean isMemberOnly() { return memberOnly; }
    }

    final class DiscountRecord {
        private final String code;
        private final String description;
        private final LocalDate startDate;
        private final Integer periodDays;
        private final BigDecimal percent;
        private final boolean memberOnly;
        private final long version;

        public DiscountRecord(String code, String description,
                              LocalDate startDate, Integer periodDays,
                              BigDecimal percent, boolean memberOnly,
                              long version) {
            this.code = code;
            this.description = description;
            this.startDate = startDate;
            this.periodDays = periodDays;
            this.percent = percent;
            this.memberOnly = memberOnly;
            this.version = version;
        }

        public String getCode() { return code; }
        public String getDescription() { return description; }
        public LocalDate getStartDate() { return startDate; }
        public Integer getPeriodDays() { return periodDays; }
        public BigDecimal getPercent() { return percent; }
        public boolean isMemberOnly() { return memberOnly; }
        public long getVersion() { return version; }
    }

    static String required(String value, String field) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(field + " is required.");
        }
        return value.trim();
    }
}
