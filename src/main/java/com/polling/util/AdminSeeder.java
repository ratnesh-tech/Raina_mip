package com.polling.util;

import com.polling.dao.AdminDao;
import com.polling.model.Admin;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.SQLException;

/**
 * <b>FR-03: "Admin accounts must not be created through unrestricted
 * public registration."</b>
 *
 * <h2>Problem</h2>
 * Admin account banane ka koi public form nahi hona chahiye (PRD Section 4).
 * Lekin pehli baar app chalane ke liye ek admin to chahiye hi.
 *
 * <h2>Solution: startup seeding</h2>
 * <pre>
 *   AppContextListener.contextInitialized()
 *        └── AdminSeeder.seed()
 *              ├── admins table khali hai?  --nahi--> kuch mat karo
 *              └── haan ──> password lo, PBKDF2 hash banao, INSERT
 * </pre>
 *
 * <h2>Password kahan se aata hai? (priority)</h2>
 * <ol>
 *   <li>Environment variable <code>POLLING_ADMIN_PASSWORD</code> - production
 *       / mentor demo ke liye. <b>Sabse safe.</b></li>
 *   <li>Agar set nahi hai to ek <b>random 16-char password</b> generate
 *       hota hai aur <code>database/admin-credentials.txt</code> me likha
 *       jaata hai (repo me <b>gitignored</b> hai - .gitignore dekho).</li>
 * </ol>
 *
 * <h2>Kyun file me likh rahe hain?</h2>
 * Agar password sirf console par print ho aur console band ho jaaye, to
 * admin <b>hamesha ke liye lock out</b> ho jaata (DB me sirf hash hai).
 * File dev convenience hai; production me env var / secret manager use
 * hota hai. File ko <b>commit kabhi mat karna</b>.
 *
 * <h2>Idempotent</h2>
 * Agar ek se zyada admin already hain to yeh kuch nahi karta. Isliye
 * restart par password regenerate nahi hota.
 */
public final class AdminSeeder {

    /**
     * JUL logger - <b>yeh System.out kyun nahi</b>: Tomcat webapp ka
     * System.out sirf console par jaata hai (jo service/hidden window me
     * gayab ho jaata hai). JUL root handler se yeh message
     * <code>logs/catalina.YYYY-MM-DD.log</code> me dikhta hai - wahi jagah
     * jahan hum bug dhundhte hain.
     */
    private static final java.util.logging.Logger LOG =
            java.util.logging.Logger.getLogger(AdminSeeder.class.getName());

    /** Default username (env var POLLING_ADMIN_USER se badal sakte hain). */
    public static final String DEFAULT_USERNAME = "admin";

    /** Gitignored credentials file - sirf pehli baar banti hai. */
    static final Path CREDENTIALS_FILE = resolveCredentialsFile();

    private AdminSeeder() {
    }

    /**
     * Credentials file ko <b>database folder ke andar</b> rakhta hai.
     *
     * <h2>Yahan relative path kyun NAHI (bug jo kabhi hua)</h2>
     * Pehle yeh <code>Paths.get("database", ...)</code> tha - relative to
     * <i>process working directory</i>. Tomcat ki working directory
     * <code>C:\Windows\system32</code> hoti hai, to file wahan banane ki
     * koshish karti thi aur <b>AccessDeniedException</b> aata tha. Admin
     * table me row ban chuki hoti thi lekin password kisi ko pata nahi -
     * exactly the lock-out this class is supposed to prevent.
     *
     * <p>Ab hum {@link DbConnection#getDbPath()} se folder nikaalte hain -
     * wahi absolute, already-verified jagah jahan polling.db bhi hai.
     * Working directory se koi farq nahi padta.</p>
     */
    private static Path resolveCredentialsFile() {
        Path db = Paths.get(DbConnection.getDbPath());
        Path dir = db.getParent();
        if (dir == null) {
            dir = Paths.get(".");
        }
        return dir.resolve("admin-credentials.txt");
    }

    /**
     * Startup par call hoti hai. Kabhi exception throw nahi karti -
     * admin seed fail hona app ko rokna nahi chahiye (user login chalta
     * rahega). Problem sirf log me jaati hai.
     */
    public static void seed() {
        try {
            doSeed();
        } catch (Exception e) {
            // Admin kaam nahi kar raha - yeh SILENT nahi hona chahiye.
            // Logger file me jaata hai, console gayab ho jaata hai.
            LOG.severe("[AdminSeeder] Could not seed admin account: " + e);
            e.printStackTrace();
        }
    }

    private static void doSeed() throws Exception {
        AdminDao dao = new AdminDao();

        if (dao.countAll() > 0) {
            // Pehle se admin hain - DObara mat banao (password reset ho jaata)
            LOG.info("[AdminSeeder] Admin account already present - skipped");
            return;
        }

        String username = env("POLLING_ADMIN_USER");
        if (username == null || username.isBlank()) {
            username = DEFAULT_USERNAME;
        }
        username = username.trim();

        String password = env("POLLING_ADMIN_PASSWORD");
        boolean generated = false;
        if (password == null || password.isBlank()) {
            // 16 random URL-safe chars -> ~96 bits entropy
            password = PasswordUtil.randomToken(16);
            generated = true;
        }

        // ============================================================
        //  FILE PEHLE, INSERT BAAD ME.
        //
        //  Agar password khud generate hua hai aur hum use kahin save na
        //  kar sakein, to INSERT karke fayda nahi - DB me sirf hash hai,
        //  password kisi ko pata nahi chalega aur admin hamesha ke liye
        //  lock ho jaayega. Isliye: file likhi nahi ja saki to seed hi
        //  mat karo (exception seed() catch karke log me bhej degi).
        // ============================================================
        if (generated) {
            writeCredentialsFile(username, password);
        }

        String[] hashAndSalt = PasswordUtil.createHash(password);
        Admin admin = new Admin(username, hashAndSalt[0], hashAndSalt[1],
                "System Administrator");
        dao.insert(admin);

        LOG.info("[AdminSeeder] Created admin '" + username + "' (id="
                + admin.getId() + ")");

        if (generated) {
            LOG.info("[AdminSeeder] Password written to "
                    + CREDENTIALS_FILE.toAbsolutePath()
                    + "  (this file is gitignored - do not commit it)");
        } else {
            LOG.info("[AdminSeeder] Password taken from POLLING_ADMIN_PASSWORD");
        }
    }

    /**
     * Password ko file me likhta hai taaki developer baad me login kar sake.
     *
     * <p><b>Plaintext file = risk.</b> Isliye:</p>
     * <ul>
     *   <li>File sirf <b>tabhi</b> banti hai jab password khud generate
     *       hua ho (env var wale case me file nahi banti - password pehle
     *       se known hai).</li>
     *   <li>File Windows ke current-user ACL ke saath banti hai.</li>
     *   <li>Content me saaf warning likhi hai.</li>
     * </ul>
     */
    private static void writeCredentialsFile(String username, String password)
            throws Exception {
        Path parent = CREDENTIALS_FILE.getParent();
        if (parent != null && !Files.isDirectory(parent)) {
            Files.createDirectories(parent);
        }
        String body = """
                # GENERATED BY AdminSeeder - FIRST ADMIN LOGIN CREDENTIALS
                #
                # This file is in .gitignore. NEVER commit it and NEVER share it.
                # Delete it after you have logged in once and changed the password.
                #
                # In production, set the POLLING_ADMIN_PASSWORD environment
                # variable instead of relying on this file.
                username=%s
                password=%s
                """.formatted(username, password);
        Files.writeString(CREDENTIALS_FILE, body, StandardCharsets.UTF_8);
    }

    /** Environment variable padhta hai (blank ho to null). */
    private static String env(String name) {
        String v = System.getenv(name);
        return (v == null || v.isBlank()) ? null : v;
    }

    /** Test ke liye - file path dikhane ke liye. */
    public static String credentialsFilePath() {
        return CREDENTIALS_FILE.toAbsolutePath().toString();
    }

    /** Test helper: kitne admin hain (seed ka result verify karne ke liye). */
    public static long adminCount() throws SQLException {
        return new AdminDao().countAll();
    }
}
