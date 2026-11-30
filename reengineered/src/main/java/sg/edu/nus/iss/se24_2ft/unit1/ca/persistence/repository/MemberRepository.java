package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.ReadSession;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.WriteSession;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public interface MemberRepository {

    Optional<MemberRecord> findById(ReadSession session, String memberId)
            throws SQLException;

    List<MemberRecord> listAll(ReadSession session) throws SQLException;

    void insert(WriteSession session, NewMember member) throws SQLException;

    LoyaltyUpdateResult applyLoyalty(
            WriteSession session, String memberId, LoyaltyChange change,
            long expectedVersion) throws SQLException;

    List<MovementRecord> listMovements(
            ReadSession session, String memberId) throws SQLException;

    enum LoyaltyUpdateResult {
        UPDATED, NOT_FOUND, VERSION_CONFLICT, UNKNOWN_BALANCE,
        INSUFFICIENT_POINTS, INVALID_AMOUNT
    }

final class NewMember {
        private final String id;
        private final String name;
        private final Integer openingBalance;
        private final Boolean firstPurchaseEligible;

        public NewMember(String id, String name, int openingBalance,
                         boolean firstPurchaseEligible) {
            this(id, name, Integer.valueOf(openingBalance),
                    firstPurchaseEligible);
        }

        public NewMember(String id, String name, Integer openingBalance,
                         boolean firstPurchaseEligible) {
            this(id, name, openingBalance,
                    Boolean.valueOf(firstPurchaseEligible));
        }

        public NewMember(String id, String name, Integer openingBalance,
                         Boolean firstPurchaseEligible) {
            this.id = required(id, "id");
            this.name = required(name, "name");

            if (openingBalance != null && openingBalance < 0) {
                throw new IllegalArgumentException(
                        "Opening balance cannot be negative.");
            }

            this.openingBalance = openingBalance;
            this.firstPurchaseEligible = firstPurchaseEligible;
        }

        public String getId() { return id; }
        public String getName() { return name; }

        public int getOpeningBalance() {
            return openingBalance == null ? 0 : openingBalance.intValue();
        }

        public Integer getOpeningBalanceNullable() {
            return openingBalance;
        }

        public boolean hasKnownBalance() {
            return openingBalance != null;
        }

        public boolean isFirstPurchaseEligible() {
        return Boolean.TRUE.equals(firstPurchaseEligible);
    }

    public Boolean getFirstPurchaseEligibleNullable() {
        return firstPurchaseEligible;
    }
    }

    final class LoyaltyChange {
        private final long saleId;
        private final int redeemedPoints;
        private final int earnedPoints;
        private final boolean firstPurchaseEligibleAfter;

        public LoyaltyChange(long saleId, int redeemedPoints, int earnedPoints,
                             boolean firstPurchaseEligibleAfter) {
            if (saleId <= 0 || redeemedPoints < 0 || earnedPoints < 0) {
                throw new IllegalArgumentException("Invalid loyalty change.");
            }
            this.saleId = saleId;
            this.redeemedPoints = redeemedPoints;
            this.earnedPoints = earnedPoints;
            this.firstPurchaseEligibleAfter = firstPurchaseEligibleAfter;
        }

        public long getSaleId() { return saleId; }
        public int getRedeemedPoints() { return redeemedPoints; }
        public int getEarnedPoints() { return earnedPoints; }
        public boolean isFirstPurchaseEligibleAfter() {
            return firstPurchaseEligibleAfter;
        }
    }

    final class MemberRecord {
        private final String id;
        private final String name;
        private final Integer loyaltyBalance;
        private final String balanceStatus;
        private final Boolean firstPurchaseEligible;
        private final long version;

        public MemberRecord(String id, String name, Integer loyaltyBalance,
                            String balanceStatus, Boolean firstPurchaseEligible,
                            long version) {
            this.id = id;
            this.name = name;
            this.loyaltyBalance = loyaltyBalance;
            this.balanceStatus = balanceStatus;
            this.firstPurchaseEligible = firstPurchaseEligible;
            this.version = version;
        }

        public String getId() { return id; }
        public String getName() { return name; }
        public Integer getLoyaltyBalance() { return loyaltyBalance; }
        public String getBalanceStatus() { return balanceStatus; }
        public Boolean getFirstPurchaseEligible() { return firstPurchaseEligible; }
        public long getVersion() { return version; }
        public boolean hasKnownBalance() { return "KNOWN".equals(balanceStatus); }
    }

    final class MovementRecord {
        private final long movementId;
        private final long saleId;
        private final String kind;
        private final int pointsDelta;
        private final int balanceAfter;
        private final String provenance;
        private final java.sql.Timestamp createdAt;

        public MovementRecord(long movementId, long saleId, String kind,
                              int pointsDelta, int balanceAfter,
                              String provenance, java.sql.Timestamp createdAt) {
            this.movementId = movementId;
            this.saleId = saleId;
            this.kind = kind;
            this.pointsDelta = pointsDelta;
            this.balanceAfter = balanceAfter;
            this.provenance = provenance;
            this.createdAt = createdAt == null ? null
                    : new java.sql.Timestamp(createdAt.getTime());
        }

        public long getMovementId() { return movementId; }
        public long getSaleId() { return saleId; }
        public String getKind() { return kind; }
        public int getPointsDelta() { return pointsDelta; }
        public int getBalanceAfter() { return balanceAfter; }
        public String getProvenance() { return provenance; }
        public java.sql.Timestamp getCreatedAt() {
            return createdAt == null ? null
                    : new java.sql.Timestamp(createdAt.getTime());
        }
    }

    static String required(String value, String field) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(field + " is required.");
        }
        return value.trim();
    }
}
