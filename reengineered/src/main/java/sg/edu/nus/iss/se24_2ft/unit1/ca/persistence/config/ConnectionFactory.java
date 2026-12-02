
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
        java.util.Properties properties = new java.util.Properties();
        properties.setProperty("user", config.getUsername());
        properties.setProperty("password", config.getPassword());
        properties.setProperty("connectTimeout", "5");
        properties.setProperty("socketTimeout", "15");
        return DriverManager.getConnection(config.getUrl(), properties);
    }
}
