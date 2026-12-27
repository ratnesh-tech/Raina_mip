import java.sql.DriverManager;

/**
 * Temporary diagnostic: does the SQLite native library load?
 *
 * Run:
 *   java --class-path lib/sqlite-jdbc-3.55.0.0.jar tests/NativeProbe.java
 *   java -Dorg.sqlite.lib.path=lib/native -Dorg.sqlite.lib.name=sqlitejdbc.dll ^
 *        --class-path lib/sqlite-jdbc-3.55.0.0.jar tests/NativeProbe.java
 */
public class NativeProbe {
    public static void main(String[] args) throws Exception {
        System.out.println("org.sqlite.lib.path = "
                + System.getProperty("org.sqlite.lib.path"));
        try (var conn = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            try (var st = conn.createStatement();
                 var rs = st.executeQuery("select sqlite_version()")) {
                rs.next();
                System.out.println("CONNECTED OK, sqlite " + rs.getString(1));
            }
        }
    }
}
