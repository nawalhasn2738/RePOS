package sg.edu.nus.iss.se24_2ft.unit1.ca.bootstrap;

import java.nio.file.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.config.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.importer.LegacyDataImporter;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork;

/** Explicit CLI; reads source files without modifying them. */
public final class ImportLegacy {
    public static void main(String[] args) {
        try {
            if (args.length != 1) throw new IllegalArgumentException("Usage: ImportLegacy <legacy-data-directory>");
            String summary = new LegacyDataImporter(new UnitOfWork(new ConnectionFactory(DatabaseConfig.fromEnvironment())),
                    new JdbcCategoryRepository(), new JdbcProductRepository(), new JdbcMemberRepository(),
                    new JdbcDiscountRepository(), new JdbcVendorRepository(), new JdbcTransactionRepository())
                    .importDirectory(Paths.get(args[0]).toAbsolutePath().normalize());
            System.out.println("COMMITTED OR REPLAYED (replayed=true returns original reconciliation):");
            System.out.println(summary);
        } catch (Exception failure) {
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof LegacyDataImporter.ImportFailure) {
                    System.err.println("ROLLED BACK: counts below are attempted, not committed.");
                    System.err.println(cause.getMessage()); System.exit(1); return;
                }
                if (cause instanceof UnitOfWork.OutcomeUnknownException) {
                    System.err.println(cause.getMessage() + "; retry with the exact same source files.");
                    System.exit(1); return;
                }
            }
            System.err.println("Import did not complete. Check source files, REPOS_DB_* configuration, PostgreSQL and migrations. "
                    + "No automatic file fallback or overwrite is performed.");
            System.exit(1);
        }
    }
}
