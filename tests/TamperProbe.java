import com.polling.util.HashUtil;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

/**
 * DEV/TEST UTILITY - deliberately writes to the database, so an
 * acceptance test can reproduce TC-14 without a human and without a GUI
 * database browser.
 *
 * <pre>
 *   java --class-path "lib\sqlite-jdbc-3.55.0.0.jar;build\classes" ^
 *        tests\TamperProbe.java tamper &lt;responseId&gt; &lt;newOptionId&gt;
 *   java --class-path "lib\sqlite-jdbc-3.55.0.0.jar;build\classes" ^
 *        tests\TamperProbe.java repair
 * </pre>
 *
 * <h2>Why this exists</h2>
 * {@code QueryProbe} is read-only on purpose - a typo there can never
 * wipe the project. TC-14 needs the opposite: it must change one row's
 * {@code option_id} while leaving {@code response_hash} untouched, which
 * is exactly what editing the file in a GUI database browser does, and
 * then prove the application notices.
 *
 * <h2>DO NOT run `repair` against anything you care about</h2>
 * {@code repair} rewrites {@code response_hash} so it matches the
 * current column values. That is useful only to return a test database
 * to a known-good state after a tamper run - in production it would
 * <b>destroy the evidence of tampering</b>, which is precisely what
 * FR-07 exists to preserve. This is a test fixture tool, nothing more.
 */
public class TamperProbe {

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            usage();
        }

        String mode = args[0];
        Path db = Path.of("database/polling.db");

        switch (mode) {
            case "tamper":
                if (args.length < 3) {
                    usage();
                }
                tamper(db, Long.parseLong(args[1]), Long.parseLong(args[2]));
                break;

            case "restore":
                if (args.length < 3) {
                    usage();
                }
                restore(db, Long.parseLong(args[1]), Long.parseLong(args[2]));
                break;

            case "repair":
                if (args.length >= 2) {
                    db = Path.of(args[1]);
                }
                repair(db);
                break;

            default:
                usage();
        }
    }

    /**
     * Put {@code option_id} back. {@code response_hash} was never
     * touched by {@link #tamper}, so undoing the one changed column is
     * enough to make the row self-consistent again.
     *
     * <p>Called at the end of the test so a run leaves the database
     * exactly as it found it - otherwise the next run's TC-13 would
     * start with a known-bad row and fail for the wrong reason.</p>
     */
    private static void restore(Path db, long responseId, long optionId)
            throws Exception {

        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db);
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE responses SET option_id = ? WHERE id = ?")) {
            ps.setLong(1, optionId);
            ps.setLong(2, responseId);
            int n = ps.executeUpdate();
            System.out.println("RESTORED=" + n);
        }
    }

    /**
     * Change one row's {@code option_id} and leave {@code response_hash}
     * alone - the stored hash now describes data that no longer exists.
     *
     * <p>{@code integrity_ok} is reset to 1 on purpose: a real hand edit
     * in a database browser would not know to clear it, so the test must
     * start from "the app currently believes this row is fine".</p>
     */
    private static void tamper(Path db, long responseId, long newOptionId)
            throws Exception {

        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db);
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE responses SET option_id = ?, integrity_ok = 1 "
                             + "WHERE id = ?")) {
            ps.setLong(1, newOptionId);
            ps.setLong(2, responseId);
            int n = ps.executeUpdate();
            System.out.println("TAMPERED=" + n);
        }
    }

    /**
     * Return every row to a self-consistent state by recomputing its
     * hash from the current column values.
     *
     * <p>Used at test setup so a previous run that crashed mid-tamper
     * cannot make TC-13 ("all responses verified") fail for the wrong
     * reason.</p>
     */
    private static void repair(Path db) throws Exception {
        final String select = "SELECT id, user_id, poll_id, option_id, "
                + "vote_choice, created_at, response_hash, integrity_ok "
                + "FROM responses";

        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db);
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(select)) {

            int repaired = 0;
            while (rs.next()) {
                long id = rs.getLong(1);
                long userId = rs.getLong(2);
                long pollId = rs.getLong(3);
                long optionId = rs.getLong(4);
                String choice = rs.getString(5);
                String createdAt = rs.getString(6);
                String stored = rs.getString(7);
                int integrityOk = rs.getInt(8);

                String calc = HashUtil.responseHash(userId, pollId, optionId,
                        choice, createdAt);

                // Two separate things can be wrong: the hash no longer
                // describes the columns, or the flag is stale. Fix both.
                boolean hashBad = !calc.equals(stored);
                boolean flagStale = integrityOk != 1;
                if (!hashBad && !flagStale) {
                    continue;
                }

                try (PreparedStatement up = c.prepareStatement(
                        "UPDATE responses SET response_hash = ?, integrity_ok = 1 "
                                + "WHERE id = ?")) {
                    up.setString(1, calc);
                    up.setLong(2, id);
                    up.executeUpdate();
                }
                repaired++;
            }
            System.out.println("REPAIRED=" + repaired);
        }
    }

    private static void usage() {
        System.err.println("Usage:");
        System.err.println("  java --class-path \"lib\\sqlite-jdbc-3.55.0.0.jar;build\\classes\" "
                + "tests\\TamperProbe.java tamper <responseId> <newOptionId>");
        System.err.println("  java --class-path \"lib\\sqlite-jdbc-3.55.0.0.jar;build\\classes\" "
                + "tests\\TamperProbe.java restore <responseId> <optionId>");
        System.err.println("  java --class-path \"lib\\sqlite-jdbc-3.55.0.0.jar;build\\classes\" "
                + "tests\\TamperProbe.java repair [dbPath]");
        System.exit(2);
    }
}
