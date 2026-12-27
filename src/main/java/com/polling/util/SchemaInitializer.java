package com.polling.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Application start par <code>database/schema.sql</code> execute karta hai.
 *
 * <h2>Kyun zaroori?</h2>
 * SQLite ek file-based database hai - usme "CREATE DATABASE" jaisa kuch nahi.
 * Pehli baar app chalao to tables honi hi nahi. Yeh class tables bana deti hai.
 *
 * <h2>Idempotent kaise hai?</h2>
 * Schema me <code>IF NOT EXISTS</code> likha hai, aur yeh class
 * <code>synchronized</code> + <code>initialized</code> flag use karti hai,
 * isliye dobara chalane par kuch nahi bigadta.
 *
 * <h2>Transaction kyun?</h2>
 * Agar beech me 4th statement fail ho jaye, to pehli 3 tables
 * <b>orphan</b> na bachein. Ya to sab bano ya kuch nahi.
 * (SQLite me DDL transactional hai - yeh MySQL se alag baat hai.)
 */
public final class SchemaInitializer {

    /** Ek hi baar chale - double-click se dobara nahi. */
    private static boolean initialized = false;

    private SchemaInitializer() {
    }

    /**
     * Schema lagata hai. Pehli call par tables banati hai.
     * Safe hai multiple threads se call karna (synchronized).
     *
     * @throws IOException   schema.sql read na ho sake
     * @throws SQLException  SQL execute na ho sake
     */
    public static synchronized void init() throws IOException, SQLException {
        if (initialized) {
            return;
        }

        Path schemaFile = resolveSchemaFile();
        if (!Files.isRegularFile(schemaFile)) {
            throw new IOException("schema.sql nahi mili: " + schemaFile);
        }

        String sql = Files.readString(schemaFile, StandardCharsets.UTF_8);
        List<String> statements = splitStatements(sql);

        try (Connection conn = DbConnection.get()) {
            // Transaction: ya to sab ya kuch nahi
            conn.setAutoCommit(false);
            try (Statement st = conn.createStatement()) {
                for (String s : statements) {
                    st.execute(s);
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        }

        initialized = true;
        System.out.println("[SchemaInitializer] OK - " + statements.size()
                + " statements executed -> " + DbConnection.getDbPath());
    }

    /**
     * Schema SQL ko individual statements me todta hai.
     *
     * <p><b>Kyun?</b> JDBC ka <code>Statement.execute()</code> har driver me
     * multi-statement support ka guarantee nahi deta. Hum khud split karte hain
     * - zyada safe aur samajhne me aasan.</p>
     *
     * <p>Trick: pehle <code>--</code> comments hata do, phir <code>;</code> par
     * split karo. Humari schema me koi string literal me <code>;</code> nahi hai,
     * isliye yeh simple approach kaafi hai.</p>
     */
    static List<String> splitStatements(String sql) {
        List<String> out = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        for (String rawLine : sql.split("\r?\n")) {
            String line = rawLine;
            int comment = line.indexOf("--");
            if (comment >= 0) {
                line = line.substring(0, comment);
            }
            line = line.trim();
            if (line.isEmpty()) {
                continue;
            }
            current.append(line).append('\n');

            if (line.endsWith(";")) {
                String stmt = current.toString().trim();
                // trailing ; hata do
                if (stmt.endsWith(";")) {
                    stmt = stmt.substring(0, stmt.length() - 1).trim();
                }
                if (!stmt.isEmpty()) {
                    out.add(stmt);
                }
                current.setLength(0);
            }
        }

        String tail = current.toString().trim();
        if (!tail.isEmpty()) {
            out.add(tail);
        }
        return out;
    }

    /**
     * schema.sql ka path nikaalta hai - same logic as DbConnection
     * (project root / database / schema.sql).
     */
    private static Path resolveSchemaFile() {
        String prop = System.getProperty("polling.schema.path");
        if (prop != null && !prop.isBlank()) {
            return Paths.get(prop);
        }
        String catalinaHome = System.getProperty("catalina.home");
        if (catalinaHome != null) {
            Path home = Paths.get(catalinaHome).toAbsolutePath();
            Path parent = home.getParent();
            if (parent != null && parent.getParent() != null) {
                Path candidate = parent.getParent()
                        .resolve("database").resolve("schema.sql");
                if (Files.isRegularFile(candidate)) {
                    return candidate;
                }
            }
        }
        // Fallback: current working directory
        return Paths.get("database", "schema.sql").toAbsolutePath();
    }
}
