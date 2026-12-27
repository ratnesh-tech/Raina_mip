package com.polling.util;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.spec.KeySpec;
import java.util.Base64;

/**
 * Password hashing with <b>PBKDF2-With-HMAC-SHA256</b> (PRD FR-01).
 *
 * <h2>Concept - why not plain SHA-256?</h2>
 * SHA-256 <i>fast</i> hai: GPU 10 billion hash/second kar sakta hai. Agar hum
 * sirf SHA-256 lagayein to attacker 1000 common passwords per second nahi,
 * <b>billion</b> per second try kar sakta hai.
 *
 * PBKDF2 ko <i>jaan boojh kar slow</i> banaya gaya hai:
 * <pre>
 *   derivedKey = PBKDF2(password, salt, iterations=120000, keyLength=256)
 * </pre>
 * <ul>
 *   <li><b>Salt</b> (16 random bytes, per user) -> do users ka same password
 *       bhi alag hash deta hai. Rainbow table attack fail.</li>
 *   <li><b>120,000 iterations</b> -> har guess ~100ms leta hai, brute-force
 *       mehnga ho jaata hai.</li>
 *   <li><b>HMAC-SHA256</b> -> hash function ke andar HMAC, standard PRF.</li>
 * </ul>
 *
 * <h2>Storage format</h2>
 * <ul>
 *   <li><code>salt</code>      = hex of 16 random bytes (32 chars)</li>
 *   <li><code>password_hash</code> = hex of 32-byte derived key (64 chars)</li>
 * </ul>
 * Hex use kiya hai kyunki SQLite me readable aur copy-paste easy rehta hai.
 */
public final class PasswordUtil {

    /** Iteration count. Zyada = stronger but slower. 120k = modern recommendation. */
    public static final int ITERATIONS = 120_000;

    /** Derived key length in bits. */
    public static final int KEY_LENGTH_BITS = 256;

    /** Salt length in bytes. 16 bytes = 128 bits = plenty. */
    public static final int SALT_BYTES = 16;

    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";

    /** SecureRandom CSPRNG hai - predictability nahi. */
    private static final SecureRandom RNG = new SecureRandom();

    private PasswordUtil() {
    }

    /**
     * Naya salt + hash banata hai.
     *
     * @param password user ka plain password (sirf is method tak mehbood)
     * @return String[2] = { passwordHashHex, saltHex }
     * @throws Exception algorithm available na ho
     */
    public static String[] createHash(String password) throws Exception {
        byte[] salt = new byte[SALT_BYTES];
        RNG.nextBytes(salt);
        byte[] hash = derive(password, salt);
        return new String[] { toHex(hash), toHex(salt) };
    }

    /**
     * Verify karta hai ki password hash se match karta hai ya nahi.
     *
     * <p><b>Constant-time comparison:</b> {@link MessageDigest#isEqual} use
     * kiya hai, <code>String.equals</code> nahi. Kyunki equals pehle character
     * par hi false de sakta hai, attacker character-by-character guess kar
     * sakta hai (timing attack). isEqual hamesha poora compare karta hai.</p>
     *
     * @return true agar password sahi hai
     */
    public static boolean verify(String password, String hashHex, String saltHex) {
        if (password == null || hashHex == null || saltHex == null) {
            return false;
        }
        try {
            byte[] salt = fromHex(saltHex);
            byte[] expected = fromHex(hashHex);
            byte[] actual = derive(password, salt);
            return MessageDigest.isEqual(expected, actual);
        } catch (Exception e) {
            // Corrupt data -> login fail, exception browser ko kabhi nahi jaati.
            return false;
        }
    }

    /**
     * Asli PBKDF2 calculation.
     *
     * @throws Exception agar password null ho ya factory available na ho
     */
    private static byte[] derive(String password, byte[] salt) throws Exception {
        if (password == null) {
            throw new IllegalArgumentException("password must not be null");
        }
        KeySpec spec = new PBEKeySpec(password.toCharArray(), salt,
                                      ITERATIONS, KEY_LENGTH_BITS);
        SecretKeyFactory factory = SecretKeyFactory.getInstance(ALGORITHM);
        return factory.generateSecret(spec).getEncoded();
    }

    /* ---------- helpers ---------- */

    public static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    public static byte[] fromHex(String hex) {
        int len = hex.length();
        if (len % 2 != 0) {
            throw new IllegalArgumentException("odd-length hex string");
        }
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            out[i / 2] = (byte) ((Character.digit(hex.charAt(i), 16) << 4)
                               + Character.digit(hex.charAt(i + 1), 16));
        }
        return out;
    }

    /**
     * Random URL-safe token (CSRF, session nonce aadi ke liye).
     *
     * @param numBytes token kitne random bytes ka ho
     * @return Base64URL encoded string (padding ke bina)
     */
    public static String randomToken(int numBytes) {
        byte[] buf = new byte[numBytes];
        RNG.nextBytes(buf);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
    }
}
