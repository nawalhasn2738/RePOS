package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.ReadSession;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.WriteSession;

import java.sql.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;

import static sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.TransactionRepository.*;

public final class JdbcTransactionRepository implements TransactionRepository {

    @Override
    public long reserveSaleId(WriteSession session) throws SQLException {
        String sql = "SELECT nextval(pg_get_serial_sequence('sales', 'sale_id'))";
        try (PreparedStatement ps = connection(session).prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) throw new SQLException("Could not reserve sale ID.");
            return rs.getLong(1);
        }
    }

    @Override
    public SaleSnapshot insertAggregate(
            WriteSession session, long saleId, NewSale sale,
            List<NewSaleLine> lines) throws SQLException {

        if (saleId <= 0 || sale == null || lines == null || lines.isEmpty()) {
            throw new IllegalArgumentException("Sale ID, sale and lines are required.");
        }

        Set<Integer> lineNumbers = new HashSet<Integer>();
        Set<String> products = new HashSet<String>();
        for (NewSaleLine line : lines) {
            if (line == null || !lineNumbers.add(line.getLineNumber())) {
                throw new IllegalArgumentException("Duplicate or invalid sale line.");
            }
            if (line.getUnitPrice() == null || line.getLineAmount() == null)
                throw new IllegalArgumentException("New sales require known unit prices and line amounts.");
            if (!products.add(line.getProductId())) {
                throw new IllegalArgumentException("Duplicate product in sale lines.");
            }
        }

        Connection c = connection(session);
        String header = "INSERT INTO sales (sale_id, customer_type, member_id, " +
                "date_precision, sale_date, occurred_at, subtotal, discount_code, " +
                "discount_percent, discount_amount, total_amount, payment_amount, " +
                "redeemed_points, redeemed_value, earned_points) " +
                "VALUES (?, ?, ?, 'TIMESTAMP', NULL, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement ps = c.prepareStatement(header)) {
            ps.setLong(1, saleId);
            ps.setString(2, sale.getCustomerType().name());
            ps.setString(3, sale.getMemberId());
            ps.setObject(4, sale.getOccurredAt());
            ps.setBigDecimal(5, sale.getSubtotal());
            ps.setString(6, sale.getDiscountCode());
            ps.setBigDecimal(7, sale.getDiscountPercent());
            ps.setBigDecimal(8, sale.getDiscountAmount());
            ps.setBigDecimal(9, sale.getTotalAmount());
            ps.setBigDecimal(10, sale.getPaymentAmount());
            ps.setInt(11, sale.getRedeemedPoints());
            ps.setBigDecimal(12, sale.getRedeemedValue());
            ps.setInt(13, sale.getEarnedPoints());
            ps.executeUpdate();
        }

        String lineSql = "INSERT INTO sale_lines " +
                "(sale_id, line_number, product_id, quantity, unit_price, line_amount, " +
                "product_name_snapshot, product_description_snapshot) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement ps = c.prepareStatement(lineSql)) {
            for (NewSaleLine line : lines) {
                ps.setLong(1, saleId);
                ps.setInt(2, line.getLineNumber());
                ps.setString(3, line.getProductId());
                ps.setInt(4, line.getQuantity());
                ps.setBigDecimal(5, line.getUnitPrice());
                ps.setBigDecimal(6, line.getLineAmount());
                ps.setString(7, line.getProductName());
                ps.setString(8, line.getProductDescription());
                ps.addBatch();
            }
            ps.executeBatch();
        }

        return findById(session, saleId).orElseThrow(
                () -> new SQLException("Inserted sale could not be read."));
    }

    @Override
    public Optional<SaleSnapshot> findById(ReadSession session, long saleId)
            throws SQLException {
        Connection c = connection(session);

        String sql = "SELECT s.*, l.line_number, l.product_id, l.quantity, " +
                "l.unit_price, l.line_amount, l.product_name_snapshot, " +
                "l.product_description_snapshot " +
                "FROM sales s LEFT JOIN sale_lines l ON l.sale_id = s.sale_id " +
                "WHERE s.sale_id = ? ORDER BY l.line_number";

        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, saleId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return Optional.empty();

                CustomerType customer = CustomerType.valueOf(rs.getString("customer_type"));
                DatePrecision precision =
                        DatePrecision.valueOf(rs.getString("date_precision"));

                LocalDate saleDate = rs.getObject("sale_date", LocalDate.class);
                OffsetDateTime occurredAt =
                        rs.getObject("occurred_at", OffsetDateTime.class);

                List<NewSaleLine> lines = new ArrayList<NewSaleLine>();
                do {
                    int lineNumber = rs.getInt("line_number");
                    if (!rs.wasNull()) {
                        String productName = rs.getString("product_name_snapshot");
                        String productDescription =
                                rs.getString("product_description_snapshot");

                        // Legacy records may not contain historical product snapshots.
                        if (productName == null) productName = "[Historical name unavailable]";

                        lines.add(new NewSaleLine(
                                lineNumber,
                                rs.getString("product_id"),
                                productName,
                                productDescription,
                                rs.getInt("quantity"),
                                rs.getBigDecimal("unit_price"),
                                rs.getBigDecimal("line_amount")));
                    }
                } while (rs.next());

                return Optional.of(new SaleSnapshot(
                        saleId, customer, rsValue(c, saleId, "member_id"),
                        precision, saleDate, occurredAt,
                        rsValue(c, saleId, "subtotal"),
                        rsValue(c, saleId, "discount_code"),
                        rsValue(c, saleId, "discount_percent"),
                        rsValue(c, saleId, "discount_amount"),
                        rsValue(c, saleId, "total_amount"),
                        rsValue(c, saleId, "payment_amount"),
                        rsInt(c, saleId, "redeemed_points"),
                        rsValue(c, saleId, "redeemed_value"),
                        rsInt(c, saleId, "earned_points"), lines));
            }
        }
    }

    @Override
    public List<HistoryRow> listLineHistory(ReadSession session, HistoryQuery query)
            throws SQLException {
        if (query == null) throw new IllegalArgumentException("History query is required.");

        StringBuilder sql = new StringBuilder(
                "SELECT s.sale_id, l.line_number, l.product_id, " +
                "COALESCE(l.product_name_snapshot, '[Historical name unavailable]') AS product_name, " +
                "l.product_description_snapshot AS product_description, " +
                "s.customer_type, s.member_id, l.quantity, s.date_precision, " +
                "s.sale_date, s.occurred_at, l.unit_price, l.line_amount " +
                "FROM sales s JOIN sale_lines l ON l.sale_id = s.sale_id WHERE 1=1");

        List<Object> args = new ArrayList<Object>();

        if (query.getFromInclusive() != null) {
            sql.append(" AND ((s.date_precision = 'DATE' AND s.sale_date >= ?) " +
                    "OR (s.date_precision = 'TIMESTAMP' AND s.occurred_at >= ?))");
            args.add(query.getFromInclusive());
            args.add(query.getFromInclusive().atStartOfDay(query.getZone()).toOffsetDateTime());
        }

        if (query.getToInclusive() != null) {
            sql.append(" AND ((s.date_precision = 'DATE' AND s.sale_date <= ?) " +
                    "OR (s.date_precision = 'TIMESTAMP' AND s.occurred_at < ?))");
            args.add(query.getToInclusive());
            args.add(query.getToInclusive().plusDays(1)
                    .atStartOfDay(query.getZone()).toOffsetDateTime());
        }

        if (query.getTemporalPolicy() == TemporalPolicy.LEGACY_ENCOUNTER) {
            sql.append(" ORDER BY s.sale_id, l.line_number");
        } else {
            sql.append(" ORDER BY COALESCE(s.occurred_at, " +
                    "(s.sale_date::timestamp AT TIME ZONE ?)), s.sale_id, l.line_number");
            args.add(query.getZone().getId());
        }

        List<HistoryRow> result = new ArrayList<HistoryRow>();
        try (PreparedStatement ps = connection(session).prepareStatement(sql.toString())) {
            bind(ps, args);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new HistoryRow(
                            rs.getLong("sale_id"), rs.getInt("line_number"),
                            rs.getString("product_id"), rs.getString("product_name"),
                            rs.getString("product_description"),
                            CustomerType.valueOf(rs.getString("customer_type")),
                            rs.getString("member_id"), rs.getInt("quantity"),
                            DatePrecision.valueOf(rs.getString("date_precision")),
                            rs.getObject("sale_date", LocalDate.class),
                            rs.getObject("occurred_at", OffsetDateTime.class),
                            rs.getBigDecimal("unit_price"),
                            rs.getBigDecimal("line_amount")));
                }
            }
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    public ImportResult importLegacyAggregate(
            WriteSession session, LegacySaleDraft draft,
            SourceRecordKeys sourceKeys) throws SQLException {

        if (draft == null || sourceKeys == null) {
            throw new IllegalArgumentException("Legacy draft and source keys are required.");
        }
        if (draft.getLines().size() != sourceKeys.getLineKeys().size()) {
            return new ImportResult(ImportResult.Status.CONFLICT, null,
                    "Number of source line keys does not match sale lines.");
        }

        Connection c = connection(session);

        String existing = "SELECT target_sale_id, source_sale_id FROM legacy_sale_imports " +
                "WHERE source_name = ? AND group_key = ?";
        try (PreparedStatement ps = c.prepareStatement(existing)) {
            ps.setString(1, sourceKeys.getSourceName());
            ps.setString(2, sourceKeys.getGroupKey());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    long target = rs.getLong(1);
                    if (rs.getLong(2) != draft.getSourceSaleId() || !sameLegacySale(session, target, draft, sourceKeys))
                        return new ImportResult(ImportResult.Status.CONFLICT, target, "Existing source key has changed sale content or line provenance.");
                    return new ImportResult(ImportResult.Status.ALREADY_IMPORTED,
                            target, "Identical legacy sale already imported.");
                }
            }
        }

        String lineExists = "SELECT 1 FROM legacy_sale_import_lines " +
                "WHERE source_name = ? AND line_key = ?";
        for (String key : sourceKeys.getLineKeys()) {
            try (PreparedStatement ps = c.prepareStatement(lineExists)) {
                ps.setString(1, sourceKeys.getSourceName());
                ps.setString(2, key);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return new ImportResult(ImportResult.Status.CONFLICT, null,
                                "A source line key is already assigned to another import.");
                    }
                }
            }
        }

        long targetId = reserveSaleId(session);

        String header = "INSERT INTO sales (sale_id, customer_type, member_id, " +
                "date_precision, sale_date, occurred_at, subtotal, discount_code, " +
                "discount_percent, discount_amount, total_amount, payment_amount, " +
                "redeemed_points, redeemed_value, earned_points) " +
                "VALUES (?, ?, ?, 'DATE', ?, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL)";

        try (PreparedStatement ps = c.prepareStatement(header)) {
            ps.setLong(1, targetId);
            ps.setString(2, draft.getCustomerType().name());
            ps.setString(3, draft.getMemberId());
            ps.setObject(4, draft.getSaleDate());
            ps.executeUpdate();
        }

        String lineSql = "INSERT INTO sale_lines " +
                "(sale_id, line_number, product_id, quantity, unit_price, line_amount, " +
                "product_name_snapshot, product_description_snapshot) " +
                "VALUES (?, ?, ?, ?, NULL, NULL, NULL, NULL)";

        try (PreparedStatement ps = c.prepareStatement(lineSql)) {
            for (int i = 0; i < draft.getLines().size(); i++) {
                LegacySaleLine line = draft.getLines().get(i);
                ps.setLong(1, targetId);
                ps.setInt(2, i + 1);
                ps.setString(3, line.getProductId());
                ps.setInt(4, line.getQuantity());
                ps.addBatch();
            }
            ps.executeBatch();
        }

        String importSql = "INSERT INTO legacy_sale_imports " +
                "(source_name, group_key, source_sale_id, target_sale_id) VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(importSql)) {
            ps.setString(1, sourceKeys.getSourceName());
            ps.setString(2, sourceKeys.getGroupKey());
            ps.setLong(3, draft.getSourceSaleId());
            ps.setLong(4, targetId);
            ps.executeUpdate();
        }

        String provenance = "INSERT INTO legacy_sale_import_lines " +
                "(source_name, line_key, target_sale_id, line_number, source_line_ordinal) " +
                "VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(provenance)) {
            for (int i = 0; i < draft.getLines().size(); i++) {
                ps.setString(1, sourceKeys.getSourceName());
                ps.setString(2, sourceKeys.getLineKeys().get(i));
                ps.setLong(3, targetId);
                ps.setInt(4, i + 1);
                ps.setInt(5, draft.getLines().get(i).getSourceLineOrdinal());
                ps.addBatch();
            }
            ps.executeBatch();
        }

        return new ImportResult(ImportResult.Status.INSERTED, targetId,
                "Legacy sale imported without replaying stock or loyalty changes.");
    }

    private boolean sameLegacySale(ReadSession session, long target, LegacySaleDraft draft, SourceRecordKeys keys) throws SQLException {
        Optional<SaleSnapshot> found = findById(session, target);
        if (!found.isPresent()) return false;
        SaleSnapshot old = found.get();
        if (old.getDatePrecision() != DatePrecision.DATE || old.getCustomerType() != draft.getCustomerType()
                || !Objects.equals(old.getMemberId(), draft.getMemberId()) || !Objects.equals(old.getSaleDate(), draft.getSaleDate())
                || old.getLines().size() != draft.getLines().size()) return false;
        String sql = "SELECT line_key, source_line_ordinal FROM legacy_sale_import_lines "
                + "WHERE target_sale_id=? AND source_name=? ORDER BY line_number";
        try (PreparedStatement ps = connection(session).prepareStatement(sql)) {
            ps.setLong(1, target); ps.setString(2, keys.getSourceName());
            try (ResultSet rs = ps.executeQuery()) {
                for (int i = 0; i < draft.getLines().size(); i++) {
                    LegacySaleLine line = draft.getLines().get(i);
                    NewSaleLine previous = old.getLines().get(i);
                    if (!rs.next() || !keys.getLineKeys().get(i).equals(rs.getString(1))
                            || line.getSourceLineOrdinal() != rs.getInt(2)
                            || !line.getProductId().equals(previous.getProductId()) || line.getQuantity() != previous.getQuantity()) return false;
                }
                return !rs.next();
            }
        }
    }

    private static Connection connection(ReadSession session) throws SQLException {
        if (session == null || session.getConnection() == null) {
            throw new IllegalArgumentException("Database session is required.");
        }
        return session.getConnection();
    }

    private static void bind(PreparedStatement ps, List<Object> args)
            throws SQLException {
        for (int i = 0; i < args.size(); i++) {
            Object value = args.get(i);
            if (value instanceof LocalDate) ps.setObject(i + 1, value);
            else if (value instanceof OffsetDateTime) ps.setObject(i + 1, value);
            else ps.setObject(i + 1, value);
        }
    }

    private static <T> T rsValue(Connection c, long id, String column)
            throws SQLException {
        String sql = "SELECT " + column + " FROM sales WHERE sale_id = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                @SuppressWarnings("unchecked")
                T value = (T) rs.getObject(1);
                return value;
            }
        }
    }

    private static Integer rsInt(Connection c, long id, String column)
            throws SQLException {
        String sql = "SELECT " + column + " FROM sales WHERE sale_id = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                int value = rs.getInt(1);
                return rs.wasNull() ? null : value;
            }
        }
    }
}
