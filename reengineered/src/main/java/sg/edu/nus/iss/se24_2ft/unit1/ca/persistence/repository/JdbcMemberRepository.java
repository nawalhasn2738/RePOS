package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.ReadSession;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.WriteSession;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class JdbcMemberRepository implements MemberRepository {

    private static final String SELECT_COLUMNS =
            "member_id, name, loyalty_balance, balance_status, " +
            "first_purchase_eligible, version";

    @Override
    public Optional<MemberRecord> findById(ReadSession session, String memberId)
            throws SQLException {
        String id = MemberRepository.required(memberId, "memberId");
        String sql = "SELECT " + SELECT_COLUMNS + " FROM members WHERE member_id = ?";
        try (PreparedStatement ps = connection(session).prepareStatement(sql)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(readMember(rs)) : Optional.empty();
            }
        }
    }

    @Override
    public List<MemberRecord> listAll(ReadSession session) throws SQLException {
        List<MemberRecord> result = new ArrayList<MemberRecord>();
        String sql = "SELECT " + SELECT_COLUMNS + " FROM members ORDER BY member_id";
        try (PreparedStatement ps = connection(session).prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) result.add(readMember(rs));
        }
        return result;
    }

    @Override
    public void insert(WriteSession session, NewMember member) throws SQLException {
        if (member == null) throw new IllegalArgumentException("member is required.");

        String sql = "INSERT INTO members " +
                "(member_id, name, loyalty_balance, balance_status, " +
                "first_purchase_eligible, version) VALUES (?, ?, ?, ?, ?, 0)";

        try (PreparedStatement ps = connection(session).prepareStatement(sql)) {
            ps.setString(1, member.getId());
            ps.setString(2, member.getName());

            if (member.hasKnownBalance()) {
                ps.setInt(3, member.getOpeningBalance());
                ps.setString(4, "KNOWN");
            } else {
                ps.setNull(3, java.sql.Types.INTEGER);
                ps.setString(4, "UNKNOWN");
            }

            if (member.getFirstPurchaseEligibleNullable() == null) {
                ps.setNull(5, java.sql.Types.BOOLEAN);
            } else {
                ps.setBoolean(5, member.getFirstPurchaseEligibleNullable());
            }
            ps.executeUpdate();
        }
    }

    @Override
    public LoyaltyUpdateResult applyLoyalty(
            WriteSession session, String memberId, LoyaltyChange change,
            long expectedVersion) throws SQLException {

        if (change == null || expectedVersion < 0) {
            return LoyaltyUpdateResult.INVALID_AMOUNT;
        }

        String id = MemberRepository.required(memberId, "memberId");
        Optional<MemberRecord> found = findById(session, id);

        if (!found.isPresent()) return LoyaltyUpdateResult.NOT_FOUND;

        MemberRecord member = found.get();

        if (member.getVersion() != expectedVersion) {
            return LoyaltyUpdateResult.VERSION_CONFLICT;
        }
        if (!member.hasKnownBalance() || member.getLoyaltyBalance() == null) {
            return LoyaltyUpdateResult.UNKNOWN_BALANCE;
        }

        int before = member.getLoyaltyBalance();
        int redeemed = change.getRedeemedPoints();
        int earned = change.getEarnedPoints();

        if (redeemed < 0 || earned < 0) {
            return LoyaltyUpdateResult.INVALID_AMOUNT;
        }
        if (before < redeemed) return LoyaltyUpdateResult.INSUFFICIENT_POINTS;

        long afterRedeem = (long) before - redeemed;
        long finalBalance = afterRedeem + earned;

        if (finalBalance > Integer.MAX_VALUE) {
            return LoyaltyUpdateResult.INVALID_AMOUNT;
        }

        String update = "UPDATE members SET loyalty_balance = ?, " +
                "first_purchase_eligible = ?, version = version + 1 " +
                "WHERE member_id = ? AND version = ? AND balance_status = 'KNOWN'";

        try (PreparedStatement ps = connection(session).prepareStatement(update)) {
            ps.setInt(1, (int) finalBalance);
            ps.setBoolean(2, change.isFirstPurchaseEligibleAfter());
            ps.setString(3, id);
            ps.setLong(4, expectedVersion);

            if (ps.executeUpdate() != 1) {
                return LoyaltyUpdateResult.VERSION_CONFLICT;
            }
        }

        if (redeemed > 0) {
            insertMovement(session, id, change.getSaleId(), "REDEEMED",
                    -redeemed, (int) afterRedeem);
        }

        if (earned > 0) {
            insertMovement(session, id, change.getSaleId(), "EARNED",
                    earned, (int) finalBalance);
        }

        return LoyaltyUpdateResult.UPDATED;
    }

    private void insertMovement(WriteSession session, String memberId,
                                long saleId, String kind, int delta,
                                int balanceAfter) throws SQLException {
        String sql = "INSERT INTO loyalty_movements " +
                "(member_id, sale_id, movement_kind, points_delta, balance_after) " +
                "VALUES (?, ?, ?, ?, ?)";

        try (PreparedStatement ps = connection(session).prepareStatement(sql)) {
            ps.setString(1, memberId);
            ps.setLong(2, saleId);
            ps.setString(3, kind);
            ps.setInt(4, delta);
            ps.setInt(5, balanceAfter);
            ps.executeUpdate();
        }
    }

    @Override
    public List<MovementRecord> listMovements(ReadSession session, String memberId)
            throws SQLException {
        String id = MemberRepository.required(memberId, "memberId");
        List<MovementRecord> result = new ArrayList<MovementRecord>();

        String sql = "SELECT movement_id, sale_id, movement_kind, points_delta, " +
                "balance_after, provenance, created_at FROM loyalty_movements " +
                "WHERE member_id = ? ORDER BY movement_id";

        try (PreparedStatement ps = connection(session).prepareStatement(sql)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long saleId = rs.getLong("sale_id");
                    boolean noSale = rs.wasNull();
                    result.add(new MovementRecord(
                            rs.getLong("movement_id"),
                            noSale ? 0L : saleId,
                            rs.getString("movement_kind"),
                            rs.getInt("points_delta"),
                            rs.getInt("balance_after"),
                            rs.getString("provenance"),
                            rs.getTimestamp("created_at")));
                }
            }
        }
        return result;
    }

    private static MemberRecord readMember(ResultSet rs) throws SQLException {
        int balanceValue = rs.getInt("loyalty_balance");
        Integer balance = rs.wasNull() ? null : Integer.valueOf(balanceValue);

        boolean eligibleValue = rs.getBoolean("first_purchase_eligible");
        Boolean eligible = rs.wasNull() ? null : Boolean.valueOf(eligibleValue);

        return new MemberRecord(
                rs.getString("member_id"),
                rs.getString("name"),
                balance,
                rs.getString("balance_status"),
                eligible,
                rs.getLong("version"));
    }

    private static Connection connection(ReadSession session) throws SQLException {
        if (session == null) throw new IllegalArgumentException("session is required.");
        return session.getConnection();
    }
}
