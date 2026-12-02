package sg.edu.nus.iss.se24_2ft.unit1.ca.bootstrap;

import java.io.Console;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.UUID;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.config.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork;
import sg.edu.nus.iss.se24_2ft.unit1.ca.service.Argon2Credentials;

/** Explicit administrator setup; never imports legacy plaintext credentials. */
public final class ProvisionStaff {
    public static void main(String[] args) {
        if (args.length != 1) throw new IllegalArgumentException("Supply one staff login name.");
        Console console = System.console();
        if (console == null) throw new IllegalStateException("Run provisioning in an interactive terminal to enter the password securely.");
        char[] password = console.readPassword("New staff password: ");
        char[] confirmation = console.readPassword("Confirm password: ");
        try {
            if (password == null || password.length == 0 || !Arrays.equals(password, confirmation))
                throw new IllegalArgumentException("Passwords must be nonempty and match.");
            byte[] salt = new byte[16]; new SecureRandom().nextBytes(salt);
            byte[] verifier = Argon2Credentials.derive(password, salt, 19, 19456, 2, 1);
            StaffRepository.ProvisionedCredential credential = new StaffRepository.ProvisionedCredential(
                    args[0], "ARGON2ID", 19, 19456, 2, 1, salt, verifier);
            Arrays.fill(verifier, (byte) 0);
            UnitOfWork work = new UnitOfWork(new ConnectionFactory(DatabaseConfig.fromEnvironment()));
            UUID id = UUID.randomUUID();
            byte[] fingerprint;
            try { fingerprint = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(id.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
            catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
            work.write(new UnitOfWork.CommandEnvelope(id, "PROVISION_STAFF", fingerprint), session -> {
                new JdbcStaffRepository().insertProvisionedCredential(session, credential);
                return new UnitOfWork.MutationReceipt("{}");
            });
            System.out.println("Staff account provisioned in PostgreSQL.");
        } finally {
            if (password != null) Arrays.fill(password, '\0');
            if (confirmation != null) Arrays.fill(confirmation, '\0');
        }
    }
}
