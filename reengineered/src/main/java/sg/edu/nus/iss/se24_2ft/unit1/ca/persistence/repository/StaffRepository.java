package sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.ReadSession;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.UnitOfWork.WriteSession;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.Optional;

public interface StaffRepository {

    Optional<CredentialRecord> findCredentialByLogin(
            ReadSession session, StaffLogin login) throws SQLException;

    StaffIdentity insertProvisionedCredential(
            WriteSession session, ProvisionedCredential credential) throws SQLException;

    final class StaffLogin {
        private final String value;

        public StaffLogin(String value) {
            if (value == null || value.trim().isEmpty() || value.length() > 120) {
                throw new IllegalArgumentException("Invalid staff login");
            }
            this.value = value.trim();
        }

        public String value() {
            return value;
        }
    }

    final class StaffIdentity {
        private final long staffId;
        private final String loginName;

        public StaffIdentity(long staffId, String loginName) {
            if (staffId <= 0) throw new IllegalArgumentException("Invalid staff ID");
            if (loginName == null || loginName.trim().isEmpty()) {
                throw new IllegalArgumentException("Login name is required");
            }
            this.staffId = staffId;
            this.loginName = loginName;
        }

        public long staffId() { return staffId; }
        public String loginName() { return loginName; }
    }

    final class ProvisionedCredential {
        private final String loginName;
        private final String algorithm;
        private final int algorithmVersion;
        private final int memoryKib;
        private final int iterations;
        private final int parallelism;
        private final byte[] salt;
        private final byte[] verifier;

        public ProvisionedCredential(
                String loginName, String algorithm, int algorithmVersion,
                int memoryKib, int iterations, int parallelism,
                byte[] salt, byte[] verifier) {

            if (loginName == null || loginName.trim().isEmpty() || loginName.length() > 120)
                throw new IllegalArgumentException("Invalid login name");
            if (!"ARGON2ID".equals(algorithm))
                throw new IllegalArgumentException("Unsupported credential algorithm");
            if (algorithmVersion <= 0 || memoryKib <= 0 ||
                    iterations <= 0 || parallelism <= 0)
                throw new IllegalArgumentException("Invalid Argon2id metadata");
            if (salt == null || salt.length != 16)
                throw new IllegalArgumentException("Salt must be 16 bytes");
            if (verifier == null || verifier.length != 32)
                throw new IllegalArgumentException("Verifier must be 32 bytes");

            this.loginName = loginName.trim();
            this.algorithm = algorithm;
            this.algorithmVersion = algorithmVersion;
            this.memoryKib = memoryKib;
            this.iterations = iterations;
            this.parallelism = parallelism;
            this.salt = salt.clone();
            this.verifier = verifier.clone();
        }

        public String loginName() { return loginName; }
        public String algorithm() { return algorithm; }
        public int algorithmVersion() { return algorithmVersion; }
        public int memoryKib() { return memoryKib; }
        public int iterations() { return iterations; }
        public int parallelism() { return parallelism; }
        public byte[] salt() { return salt.clone(); }
        public byte[] verifier() { return verifier.clone(); }
    }

    final class CredentialRecord {
        private final long staffId;
        private final String loginName;
        private final String algorithm;
        private final int algorithmVersion;
        private final int memoryKib;
        private final int iterations;
        private final int parallelism;
        private final byte[] salt;
        private final byte[] verifier;

        public CredentialRecord(
                long staffId, String loginName, String algorithm,
                int algorithmVersion, int memoryKib, int iterations,
                int parallelism, byte[] salt, byte[] verifier) {

            if (staffId <= 0) throw new IllegalArgumentException("Invalid staff ID");
            this.staffId = staffId;
            this.loginName = loginName;
            this.algorithm = algorithm;
            this.algorithmVersion = algorithmVersion;
            this.memoryKib = memoryKib;
            this.iterations = iterations;
            this.parallelism = parallelism;
            this.salt = salt.clone();
            this.verifier = verifier.clone();
        }

        public long staffId() { return staffId; }
        public String loginName() { return loginName; }
        public String algorithm() { return algorithm; }
        public int algorithmVersion() { return algorithmVersion; }
        public int memoryKib() { return memoryKib; }
        public int iterations() { return iterations; }
        public int parallelism() { return parallelism; }
        public byte[] salt() { return salt.clone(); }
        public byte[] verifier() { return verifier.clone(); }
    }
}