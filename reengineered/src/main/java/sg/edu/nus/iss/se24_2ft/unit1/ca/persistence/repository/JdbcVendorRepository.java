package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.ReadSession;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.WriteSession;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class JdbcVendorRepository implements VendorRepository {

    private static final String SELECT_COLUMNS =
            "SELECT v.vendor_id, v.name, v.description, vc.category_id "
          + "FROM vendors v "
          + "LEFT JOIN vendor_categories vc ON vc.vendor_id = v.vendor_id ";
    @Override
    public long insert(
            WriteSession session, String name, String description)
            throws SQLException {

        String sql = "INSERT INTO vendors (name, description) "
                   + "VALUES (?, ?) RETURNING vendor_id";

        try (PreparedStatement statement =
                     connection(session).prepareStatement(sql)) {
            statement.setString(1, VendorRepository.required(name, "name"));
            statement.setString(2, description);

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new SQLException("Vendor insert returned no ID.");
                }
                return result.getLong(1);
            }
        }
    }

    @Override
    public void linkToCategory(
            WriteSession session, long vendorId, String categoryId)
            throws SQLException {

        if (vendorId <= 0) {
            throw new IllegalArgumentException("vendorId must be positive.");
        }

        String sql = "INSERT INTO vendor_categories (vendor_id, category_id) "
                   + "VALUES (?, ?) ON CONFLICT DO NOTHING";

        try (PreparedStatement statement =
                     connection(session).prepareStatement(sql)) {
            statement.setLong(1, vendorId);
            statement.setString(2,
                    VendorRepository.required(categoryId, "categoryId"));
            statement.executeUpdate();
        }
    }
    @Override
    public Optional<VendorRecord> findById(
            ReadSession session, long vendorId) throws SQLException {

        if (vendorId <= 0) {
            throw new IllegalArgumentException("vendorId must be positive.");
        }

        String sql = SELECT_COLUMNS
                   + "WHERE v.vendor_id = ? "
                   + "ORDER BY vc.category_id";

        List<VendorRecord> records = query(session, sql, vendorId);
        return records.isEmpty()
                ? Optional.<VendorRecord>empty()
                : Optional.of(records.get(0));
    }

    @Override
    public List<VendorRecord> listByCategory(
            ReadSession session, String categoryId) throws SQLException {

        String sql = SELECT_COLUMNS
                   + "WHERE EXISTS ("
                   + "SELECT 1 FROM vendor_categories selected "
                   + "WHERE selected.vendor_id = v.vendor_id "
                   + "AND selected.category_id = ?) "
                   + "ORDER BY v.name, v.vendor_id, vc.category_id";

        return query(session, sql,
                VendorRepository.required(categoryId, "categoryId"));
    }

    private static List<VendorRecord> query(
            ReadSession session, String sql, Object parameter)
            throws SQLException {

        Map<Long, VendorBuilder> vendors =
                new LinkedHashMap<Long, VendorBuilder>();

        try (PreparedStatement statement =
                     connection(session).prepareStatement(sql)) {

            if (parameter instanceof Long) {
                statement.setLong(1, ((Long) parameter).longValue());
            } else {
                statement.setString(1, (String) parameter);
            }

            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    long id = result.getLong("vendor_id");

                    VendorBuilder vendor = vendors.get(id);
                    if (vendor == null) {
                        vendor = new VendorBuilder(
                                id,
                                result.getString("name"),
                                result.getString("description"));
                        vendors.put(id, vendor);
                    }

                    String categoryId = result.getString("category_id");
                    if (categoryId != null) {
                        vendor.categoryIds.add(categoryId);
                    }
                }
            }
        }

        List<VendorRecord> records = new ArrayList<VendorRecord>();
        for (VendorBuilder vendor : vendors.values()) {
            records.add(new VendorRecord(
                    vendor.id,
                    vendor.name,
                    vendor.description,
                    new ArrayList<String>(vendor.categoryIds)));
        }
        return records;
    }

    private static Connection connection(ReadSession session)
            throws SQLException {
        if (session == null) {
            throw new IllegalArgumentException("Session is required.");
        }
        return session.getConnection();
    }

    private static final class VendorBuilder {
        private final long id;
        private final String name;
        private final String description;
        private final Set<String> categoryIds =
                new LinkedHashSet<String>();

        private VendorBuilder(long id, String name, String description) {
            this.id = id;
            this.name = name;
            this.description = description;
        }
    }
}