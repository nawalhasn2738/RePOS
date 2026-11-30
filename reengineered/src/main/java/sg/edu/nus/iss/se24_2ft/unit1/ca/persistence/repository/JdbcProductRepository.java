package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.ReadSession;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.WriteSession;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * PostgreSQL JDBC implementation of ProductRepository.
 * All operations use the connection supplied by UnitOfWork.
 */
public final class JdbcProductRepository implements ProductRepository {

    private static final String SELECT_COLUMNS =
            "product_id, category_id, name, description, quantity, "
          + "price, barcode, threshold, order_quantity, version";

    @Override
    public Optional<ProductRecord> findById(
            ReadSession session, String productId) throws SQLException {

        String sql = "SELECT " + SELECT_COLUMNS
                   + " FROM products WHERE product_id = ?";

        try (PreparedStatement statement =
                     connection(session).prepareStatement(sql)) {

            statement.setString(1, required(productId, "productId"));

            try (ResultSet result = statement.executeQuery()) {
                return result.next()
                        ? Optional.of(map(result))
                        : Optional.<ProductRecord>empty();
            }
        }
    }

    @Override
    public Optional<ProductRecord> findByBarcode(
            ReadSession session, String barcode) throws SQLException {

        String sql = "SELECT " + SELECT_COLUMNS
                   + " FROM products WHERE barcode = ?";

        try (PreparedStatement statement =
                     connection(session).prepareStatement(sql)) {

            statement.setString(1, required(barcode, "barcode"));

            try (ResultSet result = statement.executeQuery()) {
                return result.next()
                        ? Optional.of(map(result))
                        : Optional.<ProductRecord>empty();
            }
        }
    }

    @Override
    public List<ProductRecord> listAll(ReadSession session)
            throws SQLException {

        String sql = "SELECT " + SELECT_COLUMNS
                   + " FROM products ORDER BY product_id";

        return queryList(session, sql);
    }

    @Override
    public List<ProductRecord> listUnderstock(ReadSession session)
            throws SQLException {

        String sql = "SELECT " + SELECT_COLUMNS
                   + " FROM products WHERE quantity <= threshold"
                   + " ORDER BY product_id";

        return queryList(session, sql);
    }

    @Override
    public void insert(WriteSession session, NewProduct product)
            throws SQLException {

        if (product == null) {
            throw new IllegalArgumentException("Product is required.");
        }

        String sql =
                "INSERT INTO products "
              + "(product_id, category_id, name, description, quantity, "
              + "price, barcode, threshold, order_quantity) "
              + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement statement =
                     connection(session).prepareStatement(sql)) {

            statement.setString(1, product.getId());
            statement.setString(2, product.getCategoryId());
            statement.setString(3, product.getName());
            statement.setString(4, product.getDescription());
            statement.setInt(5, product.getQuantity());
            statement.setBigDecimal(6, product.getPrice());
            statement.setString(7, product.getBarcode());
            statement.setInt(8, product.getThreshold());
            statement.setInt(9, product.getOrderQuantity());

            statement.executeUpdate();
        }
    }

    @Override
    public StockAdjustmentResult adjustStock(
            WriteSession session,
            String productId,
            int signedDelta,
            long expectedVersion) throws SQLException {

        String id = required(productId, "productId");

        if (expectedVersion < 0) {
            throw new IllegalArgumentException(
                    "Expected version cannot be negative.");
        }

        Connection connection = connection(session);

        if (signedDelta == 0) {
            String checkSql =
                    "SELECT version FROM products WHERE product_id = ?";

            try (PreparedStatement statement =
                         connection.prepareStatement(checkSql)) {

                statement.setString(1, id);

                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return StockAdjustmentResult.NOT_FOUND;
                    }

                    return result.getLong("version") == expectedVersion
                            ? StockAdjustmentResult.NO_CHANGE
                            : StockAdjustmentResult.VERSION_CONFLICT;
                }
            }
        }

        String updateSql =
                "UPDATE products "
              + "SET quantity = quantity + ?, version = version + 1 "
              + "WHERE product_id = ? AND version = ? "
              + "AND quantity + ? >= 0";

        try (PreparedStatement statement =
                     connection.prepareStatement(updateSql)) {

            statement.setInt(1, signedDelta);
            statement.setString(2, id);
            statement.setLong(3, expectedVersion);
            statement.setInt(4, signedDelta);

            if (statement.executeUpdate() == 1) {
                return StockAdjustmentResult.UPDATED;
            }
        }

        String checkSql =
                "SELECT quantity, version FROM products WHERE product_id = ?";

        try (PreparedStatement statement =
                     connection.prepareStatement(checkSql)) {

            statement.setString(1, id);

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return StockAdjustmentResult.NOT_FOUND;
                }

                long actualVersion = result.getLong("version");

                if (actualVersion != expectedVersion) {
                    return StockAdjustmentResult.VERSION_CONFLICT;
                }

                long resultingQuantity =
                        (long) result.getInt("quantity") + signedDelta;

                if (resultingQuantity < 0) {
                    return StockAdjustmentResult.INSUFFICIENT_STOCK;
                }

                // A zero-row update with matching version and sufficient
                // stock indicates an unexpected database condition.
                throw new SQLException(
                        "Stock update affected no row despite matching version.");
            }
        }
    }

    private static List<ProductRecord> queryList(
            ReadSession session, String sql) throws SQLException {

        List<ProductRecord> products = new ArrayList<ProductRecord>();

        try (PreparedStatement statement =
                     connection(session).prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {

            while (result.next()) {
                products.add(map(result));
            }
        }

        return products;
    }

    private static ProductRecord map(ResultSet result)
            throws SQLException {

        return new ProductRecord(
                result.getString("product_id"),
                result.getString("category_id"),
                result.getString("name"),
                result.getString("description"),
                result.getInt("quantity"),
                result.getBigDecimal("price"),
                result.getString("barcode"),
                result.getInt("threshold"),
                result.getInt("order_quantity"),
                result.getLong("version")
        );
    }

    private static Connection connection(ReadSession session)
            throws SQLException {

        if (session == null) {
            throw new IllegalArgumentException("Session is required.");
        }

        return session.getConnection();
    }

    private static String required(String value, String field) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(field + " is required.");
        }
        return value.trim();
    }
}