
package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.config;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;

/**
 * Creates connections to the PostgreSQL database.
 */
public final class ConnectionFactory {

    private final DatabaseConfig config;

    public ConnectionFactory(DatabaseConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    public Connection getConnection() throws SQLException {
        return DriverManager.getConnection(
            config.getUrl(),
            config.getUsername(),
            config.getPassword()
        );
    }
}
