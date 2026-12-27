package com.polling.util;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * SQLite se connection dene wali single utility class.
 *
 * <h2>Yeh class kya karti hai (simple English)</h2>
 * <ol>
 *   <li>Decide karti hai ki database file <b>kahan</b> rakhi jaye.</li>
 *   <li>Har call par naya {@link Connection} return karti hai.</li>
 *   <li>Har connection par <b>foreign keys ON</b> karti hai
 *       (SQLite by default OFF rakhta hai - yeh ek classic trap hai).</li>
 * </ol>
 *
 * <h2>Connection kahan se aata hai?</h2>
 * DriverManager JDBC ka entry point hai. sqlite-jdbc JAR me
 * <code>org.sqlite.JDBC</code> driver apne aap ko register karta hai
 * (auto-loading via SPI), isliye hume Class.forName() ki zaroorat nahi.
 *
 * <h2>Why a new Connection every time?</h2>
 * Servlet containers me connection ko share karna dangerous hai
 * (thread-safety). Chhote project me per-operation connection theek hai.
 * Connection pool (HikariCP) ek "future improvement" hai.
 */
public final class DbConnection {

    /** Database file ka absolute path - ek hi baar resolve hota hai. */
    private static final String DB_PATH = resolveDbPath();

    /** JDBC URL format: jdbc:sqlite:<absolute path> */
    private static final String URL = "jdbc:sqlite:" + DB_PATH;

    static {
        // ============================================================
        //  Driver ko EXPLICITLY register karna zaroori hai.
        //
        //  JDBC4 drivers apne aap register hote hain (META-INF/services
        //  ke through) - lekin Tomcat me ye kabhi kabhi fail hota hai:
        //  DriverManager apni static initializer me ek BAAR scan karta
        //  hai. Agar us waqt TCCL (thread context class loader) me hamara
        //  webapp JAR na ho, to driver kabhi register hi nahi hota aur
        //  error aata hai:
        //      "No suitable driver found for jdbc:sqlite:..."
        //
        //  Class.forName() org.sqlite.JDBC ke static block ko chalata
        //  hai, jo khud DriverManager.registerDriver() call karta hai.
        //  Ye hamesha kaam karta hai - classloader order se independent.
        // ============================================================
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new ExceptionInInitializerError(
                    "sqlite-jdbc JAR missing from WEB-INF/lib: " + e.getMessage());
        }
    }

    /** Private constructor - utility class hai, instance nahi banna chahiye. */
    private DbConnection() {
    }

    /**
     * Naya SQLite connection return karta hai.
     *
     * <p><b>Important PRAGMAs:</b></p>
     * <ul>
     *   <li><code>foreign_keys = ON</code> - warna ON DELETE CASCADE
     *       aur REFERENCES ka koi asar nahi hoga (orphan rows banenge).</li>
     *   <li><code>busy_timeout = 5000</code> - agar do thread ek saath
     *       likh rahe hon to 5 second tak wait karega, warna
     *       "database is locked" error turant aa jayega.</li>
     * </ul>
     *
     * @return open Connection - caller ko <b>close</b> karna hota hai
     * @throws SQLException agar file open na ho sake
     */
    public static Connection get() throws SQLException {
        Connection conn = DriverManager.getConnection(URL);
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON");
            st.execute("PRAGMA busy_timeout = 5000");
        }
        return conn;
    }

    /** @return database file ka absolute path (string form) */
    public static String getDbPath() {
        return DB_PATH;
    }

    /**
     * Decide karta hai database file kahan rakhi jaye.
     *
     * <p>Priority:</p>
     <ol>
     *   <li>System property <code>polling.db.path</code></li>
     *   <li>Environment variable <code>POLLING_DB_PATH</code></li>
     *   <li>Project root ke andar <code>database/polling.db</code>
     *       (catalina.home se project root nikalte hain:
     *       <code>C:\...\tools\apache-tomcat-10.1.63</code> &rarr; upar 2 level
     *       &rarr; project root)</li>
     *   <li>Fallback: <code>catalina.base/data/polling.db</code></li>
     * </ol>
     */
    private static String resolveDbPath() {
        // 1) System property
        String prop = System.getProperty("polling.db.path");
        if (prop != null && !prop.isBlank()) {
            return ensureParent(Paths.get(prop)).toAbsolutePath().toString();
        }

        // 2) Environment variable
        String env = System.getenv("POLLING_DB_PATH");
        if (env != null && !env.isBlank()) {
            return ensureParent(Paths.get(env)).toAbsolutePath().toString();
        }

        // 3) Project root derive karo (Tomcat hamare project ke andar hi hai)
        String catalinaHome = System.getProperty("catalina.home");
        if (catalinaHome != null) {
            Path home = Paths.get(catalinaHome).toAbsolutePath();
            Path parent = home.getParent();          // ...\tools
            if (parent != null && parent.getParent() != null) {
                Path projectRoot = parent.getParent();   // C:\Raina_MIP
                Path db = projectRoot.resolve("database").resolve("polling.db");
                if (Files.isDirectory(projectRoot)) {
                    return ensureParent(db).toString();
                }
            }
        }

        // 4) Fallback
        String base = System.getProperty("catalina.base", ".");
        return ensureParent(Paths.get(base).resolve("data").resolve("polling.db"))
                .toAbsolutePath().toString();
    }

    /** Parent folder exist karta hai to theek, warna bana do. */
    private static Path ensureParent(Path file) {
        Path parent = file.getParent();
        if (parent != null && !Files.isDirectory(parent)) {
            try {
                Files.createDirectories(parent);
            } catch (Exception e) {
                // Fallback: java.io.tmpdir use karo
                Path fallback = Paths.get(System.getProperty("java.io.tmpdir"),
                                          "polling.db");
                return fallback;
            }
        }
        return file;
    }
}
