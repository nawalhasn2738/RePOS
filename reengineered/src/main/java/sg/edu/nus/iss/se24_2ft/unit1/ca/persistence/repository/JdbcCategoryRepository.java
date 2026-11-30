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

public final class JdbcCategoryRepository implements CategoryRepository {

    @Override
    public Optional<CategoryRecord> findById(
            ReadSession session, String categoryId) throws SQLException {

        String sql = "SELECT category_id, name FROM categories WHERE category_id = ?";

        try (PreparedStatement statement =
                     connection(session).prepareStatement(sql)) {
            statement.setString(1, required(categoryId, "categoryId"));

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return Optional.empty();
                }
                return Optional.of(new CategoryRecord(
                        result.getString("category_id"),
                        result.getString("name")));
            }
        }
    }

    @Override
    public List<CategoryRecord> listAll(ReadSession session)
            throws SQLException {

        String sql = "SELECT category_id, name FROM categories ORDER BY category_id";
        List<CategoryRecord> categories = new ArrayList<CategoryRecord>();

        try (PreparedStatement statement =
                     connection(session).prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {

            while (result.next()) {
                categories.add(new CategoryRecord(
                        result.getString("category_id"),
                        result.getString("name")));
            }
        }
        return categories;
    }

    @Override
    public void insert(WriteSession session, NewCategory category)
            throws SQLException {

        if (category == null) {
            throw new IllegalArgumentException("Category is required.");
        }

        String sql = "INSERT INTO categories (category_id, name) VALUES (?, ?)";

        try (PreparedStatement statement =
                     connection(session).prepareStatement(sql)) {
            statement.setString(1, category.getId());
            statement.setString(2, category.getName());
            statement.executeUpdate();
        }
    }

    @Override
    public long reserveProductSequence(
            WriteSession session, String categoryId) throws SQLException {

        String sql =
                "INSERT INTO category_product_sequences (category_id, next_value) "
              + "VALUES (?, 1) "
              + "ON CONFLICT (category_id) DO UPDATE "
              + "SET next_value = category_product_sequences.next_value + 1 "
              + "RETURNING next_value";

        try (PreparedStatement statement =
                     connection(session).prepareStatement(sql)) {
            statement.setString(1, required(categoryId, "categoryId"));

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new SQLException("Could not reserve product sequence.");
                }
                return result.getLong("next_value");
            }
        }
    }

    private static Connection connection(ReadSession session)
            throws SQLException {
        if (session == null) {
            throw new IllegalArgumentException("Session is required.");
        }
        return session.getConnection();
    }

    private static String required(String value, String field) {
        return CategoryRepository.required(value, field);
    }
}
