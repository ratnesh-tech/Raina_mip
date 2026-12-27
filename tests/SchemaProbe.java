import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Prints every table in the project SQLite database.
 *
 * Run:
 *   java --class-path lib/sqlite-jdbc-3.55.0.0.jar tests/SchemaProbe.java
 */
public class SchemaProbe {
    public static void main(String[] args) throws Exception {
        Path db = Path.of(args.length > 0 ? args[0] : "database/polling.db");
        System.out.println("DB = " + db.toAbsolutePath());

        String expected = "users,admins,polls,poll_options,responses,"
                        + "audit_logs,suspicious_activities";

        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db);
             Statement st = c.createStatement()) {

            List<String> tables = new ArrayList<>();
            try (ResultSet rs = st.executeQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' "
                  + "AND name NOT LIKE 'sqlite_%' ORDER BY name")) {
                while (rs.next()) {
                    tables.add(rs.getString(1));
                }
            }

            System.out.println("Tables found (" + tables.size() + "): " + String.join(", ", tables));

            for (String t : tables) {
                try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM \"" + t + "\"")) {
                    rs.next();
                    System.out.printf("  %-24s rows=%d%n", t, rs.getLong(1));
                }
            }

            boolean ok = true;
            for (String want : expected.split(",")) {
                if (!tables.contains(want)) {
                    System.out.println("MISSING: " + want);
                    ok = false;
                }
            }
            System.out.println(ok && tables.size() == 7
                    ? "RESULT: PASS - all 7 required tables present"
                    : "RESULT: FAIL");
        }
    }
}
