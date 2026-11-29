package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.ReadSession;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.WriteSession;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public interface CategoryRepository {

    Optional<CategoryRecord> findById(
            ReadSession session, String categoryId) throws SQLException;

    List<CategoryRecord> listAll(ReadSession session) throws SQLException;

    void insert(WriteSession session, NewCategory category)
            throws SQLException;

    long reserveProductSequence(
            WriteSession session, String categoryId) throws SQLException;

    final class NewCategory {
        private final String id;
        private final String name;

        public NewCategory(String id, String name) {
            this.id = required(id, "id");
            this.name = required(name, "name");
        }

        public String getId() { return id; }
        public String getName() { return name; }
    }

    final class CategoryRecord {
        private final String id;
        private final String name;

        public CategoryRecord(String id, String name) {
            this.id = id;
            this.name = name;
        }

        public String getId() { return id; }
        public String getName() { return name; }
    }

    static String required(String value, String field) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(field + " is required.");
        }
        return value.trim();
    }
}
