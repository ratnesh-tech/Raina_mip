package com.polling.dao;

import com.polling.util.DbConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * <b>DAO</b> - dashboard counters (FR-11).
 *
 * <h2>Ek hi query, chhe counts</h2>
 * Dashboard har page load par 6 alag <code>COUNT(*)</code> nahi
 * bhejta. Sub-selects ek row me sab le aate hain:
 * <pre>
 *   SELECT (SELECT COUNT(*) FROM users) ...
 *          (SELECT COUNT(*) FROM polls WHERE status='ACTIVE') ...
 * </pre>
 * Yeh PRD ka "Avoid unnecessary database operations" (Performance
 * section) hai: 6 round-trips ki jagah 1.
 *
 * <h2>Kaunse users count hote hain?</h2>
 * <code>users</code> table me sirf normal registered users hain.
 * Admin ek alag <code>admins</code> table me hai (seeded, no public
 * registration) - woh "total registered users" me <b>nahi</b> aata,
 * jaise FR-11 bhi nahi maangta.
 *
 * <h2>Poll counts ke beech ka farq</h2>
 * <pre>
 *   total = active + closed + draft
 * </pre>
 * DRAFT polls FR-11 ke dashboard par nahi dikhte (publish nahi hue),
 * par total me hain - isliye teeno alag se dikhate hain taaki
 * admin ko inconsistency dikhe na.
 */
public class DashboardDao {

    /**
     * FR-11 ke chhe counters ek saath.
     *
     * @return kabhi <code>null</code> nahi - row hamesha banti hai
     *         (har sub-select COUNT hai, koi row khali nahi)
     */
    public Counts counts() throws SQLException {
        final String sql = "SELECT "
                + "(SELECT COUNT(*) FROM users) AS total_users, "
                + "(SELECT COUNT(*) FROM polls) AS total_polls, "
                + "(SELECT COUNT(*) FROM polls WHERE status = 'ACTIVE') AS active_polls, "
                + "(SELECT COUNT(*) FROM polls WHERE status = 'CLOSED') AS closed_polls, "
                + "(SELECT COUNT(*) FROM responses) AS total_responses, "
                + "(SELECT COUNT(*) FROM suspicious_activities) AS suspicious_count";

        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            if (rs.next()) {
                return new Counts(
                        rs.getInt("total_users"),
                        rs.getInt("total_polls"),
                        rs.getInt("active_polls"),
                        rs.getInt("closed_polls"),
                        rs.getInt("total_responses"),
                        rs.getInt("suspicious_count"));
            }
            // COUNT sub-selects hamesha ek row dete hain - yahan pahunchna
            // impossible hai, par null return karke NPE aage na failaaye.
            return new Counts(0, 0, 0, 0, 0, 0);
        }
    }

    /** FR-11 ke chhe numbers. Deh ke liye simple value object. */
    public static class Counts {
        public final int totalUsers;
        public final int totalPolls;
        public final int activePolls;
        public final int closedPolls;
        public final int totalResponses;
        public final int suspiciousCount;

        Counts(int totalUsers, int totalPolls, int activePolls,
               int closedPolls, int totalResponses, int suspiciousCount) {
            this.totalUsers = totalUsers;
            this.totalPolls = totalPolls;
            this.activePolls = activePolls;
            this.closedPolls = closedPolls;
            this.totalResponses = totalResponses;
            this.suspiciousCount = suspiciousCount;
        }
    }
}
