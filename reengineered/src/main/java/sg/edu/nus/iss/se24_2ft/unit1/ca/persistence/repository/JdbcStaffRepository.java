package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.ReadSession;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.WriteSession;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

public final class JdbcStaffRepository implements StaffRepository {

    @Override
    public Optional<CredentialRecord> findCredentialByLogin(
            ReadSession session, StaffLogin login) throws SQLException {

        if (login == null) {
            throw new IllegalArgumentException("Staff login is required.");
        }

        String sql =
                "SELECT staff_id, login_name, algorithm, algorithm_version, " +
                "memory_kib, iterations, parallelism, salt, verifier " +
                "FROM staff_credentials WHERE login_name = ?";

        try (PreparedStatement ps = connection(session).prepareStatement(sql)) {
            ps.setString(1, login.value());

            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }

                CredentialRecord record = new CredentialRecord(
                        rs.getLong("staff_id"),
                        rs.getString("login_name"),
                        rs.getString("algorithm"),
                        rs.getInt("algorithm_version"),
                        rs.getInt("memory_kib"),
                        rs.getInt("iterations"),
                        rs.getInt("parallelism"),
                        rs.getBytes("salt"),
                        rs.getBytes("verifier")
                );

                return Optional.of(record);
            }
        }
    }

    @Override
    public StaffIdentity insertProvisionedCredential(
            WriteSession session, ProvisionedCredential credential)
            throws SQLException {

        if (credential == null) {
            throw new IllegalArgumentException("Credential is required.");
        }

        String sql =
                "INSERT INTO staff_credentials " +
                "(login_name, algorithm, algorithm_version, memory_kib, " +
                "iterations, parallelism, salt, verifier) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?) " +
                "RETURNING staff_id, login_name";

        try (PreparedStatement ps = connection(session).prepareStatement(sql)) {
            ps.setString(1, credential.loginName());
            ps.setString(2, credential.algorithm());
            ps.setInt(3, credential.algorithmVersion());
            ps.setInt(4, credential.memoryKib());
            ps.setInt(5, credential.iterations());
            ps.setInt(6, credential.parallelism());
            ps.setBytes(7, credential.salt());
            ps.setBytes(8, credential.verifier());

            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException(
                            "Staff credential insert returned no identity.");
                }

                return new StaffIdentity(
                        rs.getLong("staff_id"),
                        rs.getString("login_name")
                );
            }
        }
    }

    private static Connection connection(ReadSession session)
            throws SQLException {
        if (session == null || session.getConnection() == null) {
            throw new IllegalArgumentException("Database session is required.");
        }
        return session.getConnection();
    }
}