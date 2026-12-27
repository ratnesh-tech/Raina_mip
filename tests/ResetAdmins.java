import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

/**
 * DEV UTILITY - deletes every row from the <code>admins</code> table.
 *
 * <h2>Kab use karna hai</h2>
 * Agar aap admin ka password bhool gaye (ya seed ne password file likhne
 * se pehle hi fail kar diya tha), to DB me ek aisa admin hota hai jiska
 * password kisi ko pata nahi. AdminSeeder tab tak dobara seed nahi karta
 * jab tak table khali na ho - yeh tool table khali karta hai.
 *
 * <pre>
 *   java --class-path lib/sqlite-jdbc-3.55.0.0.jar tests/ResetAdmins.java
 * </pre>
 *
 * Uske baad Tomcat restart karo - AdminSeeder naya account bana dega aur
 * password <code>database/admin-credentials.txt</code> me likh dega.
 *
 * <p><b>Yeh file deliberately dangerous hai</b> - isliye ye tests/ me hai,
 * production code me nahi. Sirf dev use.</p>
 */
public class ResetAdmins {
    public static void main(String[] args) throws Exception {
        Path db = Path.of(args.length > 0 ? args[0] : "database/polling.db");
        System.out.println("DB = " + db.toAbsolutePath());

        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db);
             Statement st = c.createStatement()) {
            int before;
            try (var rs = st.executeQuery("SELECT COUNT(*) FROM admins")) {
                rs.next();
                before = rs.getInt(1);
            }
            st.executeUpdate("DELETE FROM admins");
            System.out.println("Deleted " + before + " admin row(s). Table is now empty.");
            System.out.println("Restart Tomcat so AdminSeeder can run again.");
        }
    }
}
