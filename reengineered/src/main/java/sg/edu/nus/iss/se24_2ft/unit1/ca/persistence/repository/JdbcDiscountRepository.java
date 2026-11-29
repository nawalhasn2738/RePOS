package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.ReadSession;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.WriteSession;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class JdbcDiscountRepository implements DiscountRepository {

    @Override
    public Optional<DiscountRecord> findByCode(
            ReadSession session, String code) throws SQLException {

        String sql = "SELECT discount_code, description, start_date, period_days, "
                + "discount_percent, member_only, version "
                + "FROM discounts WHERE discount_code = ?";

        try (PreparedStatement statement = connection(session).prepareStatement(sql)) {
            statement.setString(1, required(code, "code")
                    .toUpperCase(java.util.Locale.ROOT));

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return Optional.empty();
                }
                return Optional.of(map(result));
            }
        }
    }

    @Override
    public List<DiscountRecord> listAll(ReadSession session) throws SQLException {
        String sql = "SELECT discount_code, description, start_date, period_days, "
                + "discount_percent, member_only, version "
                + "FROM discounts ORDER BY discount_code";

        List<DiscountRecord> discounts = new ArrayList<DiscountRecord>();

        try (PreparedStatement statement = connection(session).prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {

            while (result.next()) {
                discounts.add(map(result));
            }
        }
        return discounts;
    }

    @Override
    public DiscountRecord insert(WriteSession session, NewDiscount discount)
            throws SQLException {

        if (discount == null) {
            throw new IllegalArgumentException("Discount is required.");
        }

        String sql = "INSERT INTO discounts "
                + "(discount_code, description, start_date, period_days, "
                + "discount_percent, member_only) "
                + "VALUES (?, ?, ?, ?, ?, ?) RETURNING discount_code, description, "
                + "start_date, period_days, discount_percent, member_only, version";

        try (PreparedStatement statement = connection(session).prepareStatement(sql)) {
            statement.setString(1, discount.getCode());
            statement.setString(2, discount.getDescription());

            if (discount.getStartDate() == null) {
                statement.setNull(3, java.sql.Types.DATE);
                statement.setNull(4, java.sql.Types.INTEGER);
            } else {
                statement.setDate(3, Date.valueOf(discount.getStartDate()));
                statement.setInt(4, discount.getPeriodDays());
            }

            statement.setBigDecimal(5, discount.getPercent());
            statement.setBoolean(6, discount.isMemberOnly());

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new SQLException("Discount insert returned no record.");
                }
                return map(result);
            }
        }
    }

    private static DiscountRecord map(ResultSet result) throws SQLException {
        Date sqlDate = result.getDate("start_date");
        int period = result.getInt("period_days");
        Integer periodDays = result.wasNull() ? null : Integer.valueOf(period);

        return new DiscountRecord(
                result.getString("discount_code"),
                result.getString("description"),
                sqlDate == null ? null : sqlDate.toLocalDate(),
                periodDays,
                result.getBigDecimal("discount_percent"),
                result.getBoolean("member_only"),
                result.getLong("version"));
    }

    private static Connection connection(ReadSession session) throws SQLException {
        if (session == null) {
            throw new IllegalArgumentException("Session is required.");
        }
        return session.getConnection();
    }

    private static String required(String value, String field) {
        return DiscountRepository.required(value, field);
    }
}
