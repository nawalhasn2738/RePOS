package sg.edu.nus.iss.se24_2ft.unit1.ca.service;

import java.security.MessageDigest;
import java.util.Arrays;
import org.bouncycastle.crypto.params.Argon2Parameters;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.StaffRepository.CredentialRecord;

/** Uses Bouncy Castle's maintained Argon2 implementation for existing credential records. */
public final class Argon2Credentials {
    private Argon2Credentials() { }

    public static boolean verify(CredentialRecord credential, String password) {
        if (!"ARGON2ID".equals(credential.algorithm()))
            throw new IllegalStateException("Unsupported staff credential algorithm.");
        byte[] actual = derive(password.toCharArray(), credential.salt(), credential.algorithmVersion(),
                credential.memoryKib(), credential.iterations(), credential.parallelism());
        try { return MessageDigest.isEqual(actual, credential.verifier()); }
        finally { Arrays.fill(actual, (byte) 0); }
    }

    public static byte[] derive(char[] password, byte[] salt, int version, int memory, int iterations, int parallelism) {
        try {
            Argon2Parameters settings = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(version).withMemoryAsKB(memory).withIterations(iterations)
                    .withParallelism(parallelism).withSalt(salt).build();
            Argon2BytesGenerator generator = new Argon2BytesGenerator();
            generator.init(settings);
            byte[] result = new byte[32];
            generator.generateBytes(password, result);
            return result;
        } finally { Arrays.fill(password, '\0'); }
    }
}
