package sg.edu.nus.iss.se24_2ft.unit1.ca;

import sg.edu.nus.iss.se24_2ft.unit1.ca.bootstrap.StoreContext;
import sg.edu.nus.iss.se24_2ft.unit1.ca.bootstrap.StorePaths;
import sg.edu.nus.iss.se24_2ft.unit1.ca.gui.LoginPanel;
import sg.edu.nus.iss.se24_2ft.unit1.ca.gui.MainFrame;
import sg.edu.nus.iss.se24_2ft.unit1.ca.gui.StoreWindowFactory;
import sg.edu.nus.iss.se24_2ft.unit1.ca.storekeeper.StoreKeeperManager;

/** Launcher: preserve login-before-store-loading and the original default data directory. */
public class StoreApplication {
    public static void main(String[] args) {
        javax.swing.SwingUtilities.invokeLater(() -> {
            try { start(args); }
            catch (RuntimeException e) {
                System.err.println(e.getMessage());
                javax.swing.JOptionPane.showMessageDialog(null, e.getMessage(), "RePOS startup failed",
                        javax.swing.JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        });
    }

    private static void start(String[] args) {
        boolean legacy = StoreContext.legacyMode(args);
        StorePaths paths = StorePaths.workingDirectory();
        StoreContext database = legacy ? null : StoreContext.database(
                sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.config.DatabaseConfig.fromEnvironment());
        StoreKeeperManager staff = legacy ? new StoreKeeperManager(paths.storekeepers().toString()) : null;
        LoginPanel login = new LoginPanel() {
            @Override protected boolean login(String username, String password) {
                return legacy ? staff.login(username, password) : database.service().login(username, password);
            }
        };
        login.setVisible(true);
        if (!login.isSuccess()) System.exit(0);
        StoreContext context = legacy ? StoreContext.load(paths) : database;
        MainFrame frame = StoreWindowFactory.create(context);
        frame.setVisible(true);
    }
}
