package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.ReadSession;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.WriteSession;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

public interface VendorRepository {

    long insert(WriteSession session, String name, String description)
            throws SQLException;

    void linkToCategory(
            WriteSession session, long vendorId, String categoryId)
            throws SQLException;

    Optional<VendorRecord> findById(
            ReadSession session, long vendorId) throws SQLException;

    List<VendorRecord> listByCategory(
            ReadSession session, String categoryId) throws SQLException;

    final class VendorRecord {
        private final long id;
        private final String name;
        private final String description;
        private final List<String> categoryIds;

        public VendorRecord(
                long id, String name, String description,
                List<String> categoryIds) {
            if (id <= 0) {
                throw new IllegalArgumentException("Vendor ID must be positive.");
            }
            this.id = id;
            this.name = required(name, "name");
            this.description = description;
            this.categoryIds = Collections.unmodifiableList(
                    new ArrayList<String>(categoryIds));
        }

        public long getId() { return id; }
        public String getName() { return name; }
        public String getDescription() { return description; }
        public List<String> getCategoryIds() { return categoryIds; }
    }

    static String required(String value, String field) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(field + " is required.");
        }
        return value.trim();
    }
}