
package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.config;

/**
 * Holds PostgreSQL connection settings.
 * Credentials are read from environment variables, not source code.
 */
public final class DatabaseConfig {

    private final String url;
    private final String username;
    private final String password;

    public DatabaseConfig(String url, String username, String password) {
        if (url == null || url.trim().isEmpty()) {
            throw new IllegalArgumentException("Database URL is required.");
        }

        if (username == null || username.trim().isEmpty()) {
            throw new IllegalArgumentException("Database username is required.");
        }

        if (password == null || password.isEmpty()) {
            throw new IllegalArgumentException("Database password is required.");
        }

        this.url = url;
        this.username = username;
        this.password = password;
    }

    public static DatabaseConfig fromEnvironment() {
        String url = System.getenv("REPOS_DB_URL");
        String username = System.getenv("REPOS_DB_USER");
        String password = System.getenv("REPOS_DB_PASSWORD");

        if (url == null || url.trim().isEmpty() || username == null || username.trim().isEmpty()
                || password == null || password.isEmpty())
            throw new IllegalArgumentException("Set REPOS_DB_URL, REPOS_DB_USER and REPOS_DB_PASSWORD for PostgreSQL mode. "
                    + "Use --legacy only to explicitly select file storage.");

        return new DatabaseConfig(url, username, password);
    }

    public String getUrl() {
        return url;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }
}
