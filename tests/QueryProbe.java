import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;

/**
 * DEV UTILITY - runs a SELECT against the project SQLite database and
 * prints the rows, so a test script can assert on real data.
 *
 * <pre>
 *   java --class-path lib/sqlite-jdbc-3.55.0.0.jar tests/QueryProbe.java ^
 *        "SELECT id, username FROM users"
 * </pre>
 *
 * Output format (stable, so scripts can parse it):
 * <pre>
 *   COLS=id|username
 *   1|alice
 *   2|bob
 *   ROWS=2
 * </pre>
 *
 * <h2>Why only SELECT?</h2>
 * This is a test tool, not a DB client. Restricting it to read-only
 * statements means a typo in a test can never wipe the database.
 * For deliberate writes use a purpose-built probe like
 * {@code tests/ResetAdmins.java}.
 */
public class QueryProbe {

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("Usage: java --class-path lib/sqlite-jdbc-3.55.0.0.jar "
                    + "tests/QueryProbe.java \"SELECT ...\"");
            System.exit(2);
        }

        String sql = args[0].trim();
        String head = sql.toLowerCase();
        if (!(head.startsWith("select") || head.startsWith("pragma")
                || head.startsWith("with"))) {
            System.err.println("REFUSED: QueryProbe only runs read-only statements "
                    + "(SELECT / PRAGMA / WITH). Got: " + head.split("\\s+")[0]);
            System.exit(3);
        }

        Path db = Path.of(args.length > 1 ? args[1] : "database/polling.db");

        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db);
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {

            ResultSetMetaData md = rs.getMetaData();
            int n = md.getColumnCount();
            StringBuilder header = new StringBuilder("COLS=");
            for (int i = 1; i <= n; i++) {
                if (i > 1) {
                    header.append('|');
                }
                header.append(md.getColumnLabel(i));
            }
            System.out.println(header);

            int rows = 0;
            while (rs.next()) {
                StringBuilder line = new StringBuilder();
                for (int i = 1; i <= n; i++) {
                    if (i > 1) {
                        line.append('|');
                    }
                    Object v = rs.getObject(i);
                    line.append(v == null ? "<null>" : v);
                }
                System.out.println(line);
                rows++;
            }
            System.out.println("ROWS=" + rows);
        }
    }
}
