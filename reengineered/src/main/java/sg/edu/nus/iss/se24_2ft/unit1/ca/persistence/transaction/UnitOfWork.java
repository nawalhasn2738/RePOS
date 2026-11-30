package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.config.ConnectionFactory;

import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Objects;
import java.util.UUID;

/**
 * Owns database connections and transaction boundaries.
 * Repository methods must never commit independently.
 */
public final class UnitOfWork {

    private static final int ISOLATION =
            Connection.TRANSACTION_READ_COMMITTED;

    private final ConnectionFactory connectionFactory;

    public UnitOfWork(ConnectionFactory connectionFactory) {
        this.connectionFactory =
                Objects.requireNonNull(connectionFactory, "connectionFactory");
    }

    @FunctionalInterface
    public interface ReadWork<T> {
        T execute(ReadSession session) throws Exception;
    }

    @FunctionalInterface
    public interface WriteWork {
        MutationReceipt execute(WriteSession session) throws Exception;
    }

    public static class ReadSession {
        private final Connection connection;

        private ReadSession(Connection connection) {
            this.connection = connection;
        }

        public Connection getConnection() throws SQLException {
            if (connection.isClosed()) {
                throw new SQLException("Session is already closed.");
            }
            return connection;
        }
    }

    public static final class WriteSession extends ReadSession {
        private WriteSession(Connection connection) {
            super(connection);
        }
    }

    public static final class CommandEnvelope {
        private final UUID commandId;
        private final String commandType;
        private final byte[] fingerprint;

        public CommandEnvelope(
                UUID commandId,
                String commandType,
                byte[] fingerprint) {

            this.commandId =
                    Objects.requireNonNull(commandId, "commandId");

            if (commandType == null || commandType.trim().isEmpty()) {
                throw new IllegalArgumentException(
                        "Command type is required.");
            }

            if (fingerprint == null || fingerprint.length != 32) {
                throw new IllegalArgumentException(
                        "SHA-256 fingerprint must contain 32 bytes.");
            }

            this.commandType = commandType;
            this.fingerprint = fingerprint.clone();
        }

        public UUID getCommandId() {
            return commandId;
        }

        public String getCommandType() {
            return commandType;
        }

        public byte[] getFingerprint() {
            return fingerprint.clone();
        }
    }

    public static final class MutationReceipt {
        private final String json;

        public MutationReceipt(String json) {
            if (json == null || json.trim().isEmpty()) {
                throw new IllegalArgumentException(
                        "Committed receipt JSON is required.");
            }

            this.json = json;
        }

        public String getJson() {
            return json;
        }
    }

    public static final class CommittedReceipt {
        private final UUID commandId;
        private final String commandType;
        private final byte[] fingerprint;
        private final String json;
        private final Timestamp committedAt;

        private CommittedReceipt(
                UUID commandId,
                String commandType,
                byte[] fingerprint,
                String json,
                Timestamp committedAt) {

            this.commandId = commandId;
            this.commandType = commandType;
            this.fingerprint = fingerprint.clone();
            this.json = json;
            this.committedAt = committedAt == null
                    ? null : new Timestamp(committedAt.getTime());
        }

        public UUID getCommandId() {
            return commandId;
        }

        public String getCommandType() {
            return commandType;
        }

        public byte[] getFingerprint() {
            return fingerprint.clone();
        }

        public String getJson() {
            return json;
        }

        public Timestamp getCommittedAt() {
            return committedAt == null
                    ? null : new Timestamp(committedAt.getTime());
        }
    }

    public enum CommitStatus {
        COMMITTED,
        NOT_RECORDED,
        UNKNOWN
    }

    public static final class CommitLookup {
        private final CommitStatus status;
        private final CommittedReceipt receipt;

        private CommitLookup(
                CommitStatus status,
                CommittedReceipt receipt) {
            this.status = status;
            this.receipt = receipt;
        }

        public CommitStatus getStatus() {
            return status;
        }

        public CommittedReceipt getReceipt() {
            return receipt;
        }
    }

    public static class PersistenceException extends RuntimeException {
        public PersistenceException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static final class DuplicateCommandException
            extends PersistenceException {

        public DuplicateCommandException(String message) {
            super(message, null);
        }
    }

    public static final class OutcomeUnknownException
            extends PersistenceException {

        private final UUID commandId;

        public OutcomeUnknownException(UUID commandId, Throwable cause) {
            super("Commit outcome is unknown. Reconcile using command ID: "
                    + commandId, cause);
            this.commandId = commandId;
        }

        public UUID getCommandId() {
            return commandId;
        }
    }

    public <T> T read(ReadWork<T> work) {
        Objects.requireNonNull(work, "work");

        try (Connection connection =
                     connectionFactory.getConnection()) {

            configure(connection);

            try {
                T result = work.execute(new ReadSession(connection));
                connection.commit();
                return result;
            } catch (Exception exception) {
                rollback(connection, exception);
                throw new PersistenceException(
                        "Read operation failed.", exception);
            }

        } catch (SQLException exception) {
            throw new PersistenceException(
                    "Could not access the database.", exception);
        }
    }

    public CommittedReceipt write(
            CommandEnvelope command,
            WriteWork work) {

        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(work, "work");

        Connection connection = null;

        try {
            connection = connectionFactory.getConnection();
            configure(connection);

            CommittedReceipt previous =
                    findReceipt(connection, command.getCommandId());

            if (previous != null) {
                connection.commit();
                verifySameCommand(command, previous);
                return previous;
            }

            MutationReceipt mutation =
                    work.execute(new WriteSession(connection));

            if (mutation == null) {
                throw new IllegalStateException(
                        "Write callback returned no mutation receipt.");
            }

            try {
                insertReceipt(connection, command, mutation);
            } catch (SQLException exception) {
                if (!"23505".equals(exception.getSQLState())) {
                    throw exception;
                }

                rollback(connection, exception);
                closeConnection(connection);
                connection = null;

                CommitLookup lookup =
                        lookupCommit(command.getCommandId());

                if (lookup.getStatus() == CommitStatus.COMMITTED) {
                    verifySameCommand(command, lookup.getReceipt());
                    return lookup.getReceipt();
                }

                throw new PersistenceException(
                        "Duplicate command receipt could not be reconciled.",
                        exception);
            }

            try {
                connection.commit();
            } catch (SQLException commitFailure) {
                throw new OutcomeUnknownException(
                        command.getCommandId(), commitFailure);
            }

            return new CommittedReceipt(
                    command.getCommandId(),
                    command.getCommandType(),
                    command.getFingerprint(),
                    mutation.getJson(),
                    null
            );

        } catch (OutcomeUnknownException exception) {
            throw exception;

        } catch (DuplicateCommandException exception) {
            rollbackIfOpen(connection, exception);
            throw exception;

        } catch (Exception exception) {
            rollbackIfOpen(connection, exception);
            throw new PersistenceException(
                    "Write operation failed and was rolled back.",
                    exception);

        } finally {
            closeConnection(connection);
        }
    }

    public CommitLookup lookupCommit(UUID commandId) {
        Objects.requireNonNull(commandId, "commandId");

        try (Connection connection =
                     connectionFactory.getConnection()) {

            configure(connection);

            CommittedReceipt receipt =
                    findReceipt(connection, commandId);

            connection.commit();

            if (receipt == null) {
                return new CommitLookup(
                        CommitStatus.NOT_RECORDED, null);
            }

            return new CommitLookup(
                    CommitStatus.COMMITTED, receipt);

        } catch (SQLException exception) {
            return new CommitLookup(CommitStatus.UNKNOWN, null);
        }
    }

    private static void configure(Connection connection)
            throws SQLException {

        connection.setAutoCommit(false);
        connection.setTransactionIsolation(ISOLATION);
    }

    private static CommittedReceipt findReceipt(
            Connection connection,
            UUID commandId) throws SQLException {

        String sql =
                "SELECT command_id, command_type, request_fingerprint, "
              + "committed_receipt::text, committed_at "
              + "FROM command_receipts WHERE command_id = ?";

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setObject(1, commandId);

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return null;
                }

                return new CommittedReceipt(
                        result.getObject("command_id", UUID.class),
                        result.getString("command_type"),
                        result.getBytes("request_fingerprint"),
                        result.getString("committed_receipt"),
                        result.getTimestamp("committed_at")
                );
            }
        }
    }

    private static void insertReceipt(
            Connection connection,
            CommandEnvelope command,
            MutationReceipt receipt) throws SQLException {

        String sql =
                "INSERT INTO command_receipts "
              + "(command_id, command_type, request_fingerprint, "
              + "committed_receipt) VALUES (?, ?, ?, ?::jsonb)";

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setObject(1, command.getCommandId());
            statement.setString(2, command.getCommandType());
            statement.setBytes(3, command.getFingerprint());
            statement.setString(4, receipt.getJson());
            statement.executeUpdate();
        }
    }

    private static void verifySameCommand(
            CommandEnvelope command,
            CommittedReceipt receipt) {

        if (!command.getCommandType().equals(receipt.getCommandType())
                || !MessageDigest.isEqual(
                        command.getFingerprint(),
                        receipt.getFingerprint())) {

            throw new DuplicateCommandException(
                    "Command ID was already used with a different request.");
        }
    }

    private static void rollback(
            Connection connection,
            Exception original) {

        try {
            connection.rollback();
        } catch (SQLException rollbackFailure) {
            original.addSuppressed(rollbackFailure);
        }
    }

    private static void rollbackIfOpen(
            Connection connection,
            Exception original) {

        if (connection != null) {
            rollback(connection, original);
        }
    }

    private static void closeConnection(Connection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // Preserve the primary operation result or failure.
            }
        }
    }
}
