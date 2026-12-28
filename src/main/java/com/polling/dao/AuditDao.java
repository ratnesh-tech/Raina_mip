package com.polling.dao;

import com.polling.util.DbConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * <b>DAO</b> - <code>audit_logs</code> table (FR-08, PRD table #6).
 *
 * <h2>Yeh table kaun sa hai jo "sirf insert" karta hai?</h2>
 * Audit log <b>append-only</b> hai: nayi entry kabhi update/delete nahi
 * hoti. Isliye is DAO me koi update/delete method hi nahi - API hi yeh
 * bata deti hai ki data immutable hai.
 *
 * <h2>actor_user_id XOR actor_admin_id</h2>
 * <ul>
 *   <li>Normal user ne kiya → <code>actor_user_id</code> bhara,
 *       <code>actor_admin_id</code> NULL</li>
 *   <li>Admin ne kiya → ulta</li>
 *   <li>System ne kiya (jaise startup) → dono NULL</li>
 * </ul>
 * Yeh dono ek saath bharna <b>kabhi nahi</b> - warna "kaun tha" ka
 * sawaal hi do jawab dega.
 *
 * <h2>IP address kyun?</h2>
 * Suspicious activity (Stage 12) ke liye "kis IP se aaya" pata hona
 * chahiye. Yahan hi record hota hai.
 */
public class AuditDao {

    /** Actions ke naam - string literals phailne nahi chahiye. */
    public static final String ACTION_ADMIN_LOGIN       = "ADMIN_LOGIN";
    public static final String ACTION_ADMIN_LOGIN_FAIL  = "ADMIN_LOGIN_FAILED";

    // FR-08 user-side events. Names match TC-15's expected action list
    // exactly - the test asserts on these strings in this order.
    public static final String ACTION_USER_REGISTER     = "USER_REGISTER";
    public static final String ACTION_LOGIN_SUCCESS     = "LOGIN_SUCCESS";
    public static final String ACTION_LOGIN_FAILED      = "LOGIN_FAILED";
    public static final String ACTION_LOGOUT            = "LOGOUT";
    public static final String ACTION_POLL_CREATED      = "POLL_CREATED";
    public static final String ACTION_POLL_UPDATED      = "POLL_UPDATED";
    public static final String ACTION_POLL_ACTIVATED    = "POLL_ACTIVATED";
    public static final String ACTION_POLL_DEACTIVATED  = "POLL_DEACTIVATED";
    public static final String ACTION_POLL_CLOSED       = "POLL_CLOSED";

    // FR-08 ki list me "Response submissions" aur "Duplicate submission
    // attempts" alag-alag items hain - isliye alag actions.
    // Naam TC-15 ke exact word se aaya hai: wahan "VOTE_SUBMITTED"
    // maanga gaya hai (shuru me yeh RESPONSE_SUBMITTED tha).
    public static final String ACTION_VOTE_SUBMITTED       = "VOTE_SUBMITTED";
    public static final String ACTION_DUPLICATE_SUBMISSION = "DUPLICATE_SUBMISSION";
    public static final String ACTION_VOTE_REJECTED        = "VOTE_REJECTED";

    // FR-07 / FR-08: "Integrity verification" ek alag logged activity hai.
    public static final String ACTION_INTEGRITY_VERIFIED   = "INTEGRITY_VERIFIED";
    public static final String ACTION_INTEGRITY_FAILED     = "INTEGRITY_FAILED";

    // FR-08: "Suspicious activity detection" - jab FR-09 ki koi row
    // suspicious_activities me likhi jaati hai, uska audit twin yeh
    // hota hai. Actor hamesha NULL: system ne detect kiya, kisi
    // user/admin ne nahi (wahi LOGIN_FAILED ka pattern hai).
    public static final String ACTION_SUSPICIOUS_DETECTED   = "SUSPICIOUS_DETECTED";

    /**
     * Ek audit entry likhta hai.
     *
     * <p><b>Failure par exception NAHI.</b> Audit log ka kaam hai
     * business operation ko rokna nahi. Agar audit write fail jaaye to
     * hum exception throw karke poll create nahi rokenge - sirf log me
     * note karenge. (Trade-off: audit me entry kho sakti hai. Production
     * me iske liye alag durable queue hoti hai.)</p>
     *
     * @param actorUserId    normal user ka id ya null
     * @param actorAdminId   admin ka id ya null
     * @param action         {@link AuditDao} ke ACTION_* constants me se
     * @param entityType     "poll", "user", ... ya null
     * @param entityId       us entity ki id ya null
     * @param details        free text (HTML nahi - plain text)
     * @param ipAddress      caller ka IP ya null
     */
    public void insert(Long actorUserId, Long actorAdminId, String action,
                       String entityType, Long entityId, String details,
                       String ipAddress) {

        final String sql = "INSERT INTO audit_logs "
                + "(actor_user_id, actor_admin_id, action, entity_type, "
                + " entity_id, details, ip_address) VALUES (?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            if (actorUserId == null) {
                ps.setNull(1, java.sql.Types.INTEGER);
            } else {
                ps.setLong(1, actorUserId);
            }
            if (actorAdminId == null) {
                ps.setNull(2, java.sql.Types.INTEGER);
            } else {
                ps.setLong(2, actorAdminId);
            }
            ps.setString(3, action);
            ps.setString(4, entityType);
            if (entityId == null) {
                ps.setNull(5, java.sql.Types.INTEGER);
            } else {
                ps.setLong(5, entityId);
            }
            ps.setString(6, details);
            ps.setString(7, ipAddress);

            ps.executeUpdate();

        } catch (SQLException e) {
            // Audit failure business ko nahi rokna. Sirf log me daalo.
            System.err.println("[AuditDao] FAILED to write audit log for action="
                    + action + ": " + e.getMessage());
        }
    }

    /**
     * Kitni baar koi action <b>exact</b> details ke saath hua, pichhle
     * N minute me (FR-09 repeated-failure detection).
     *
     * <p><code>details = ?</code> exact match hai, LIKE nahi - kyun ki
     * user-controlled identifier me <code>%</code>/<code>_</code> ho
     * sakte hain aur woh yahan wildcard ban jaate. Details string ko
     * {@link com.polling.service.AuditService#loginFailedDetails}
     * banata hai, aur detection usi function se banata hai - dono
     * taraf format kabhi nahi bikhta.</p>
     *
     * @param windowMinutes pichhle kitne minute count karne hain
     * @return matching rows ki sankhya (error par 0 - detection kam
     *         karegi, galat flag nahi)
     */
    public int countByActionAndDetailsSince(String action, String details,
                                            int windowMinutes) {
        final String sql = "SELECT COUNT(*) FROM audit_logs "
                + "WHERE action = ? AND details = ? "
                + "AND created_at >= datetime('now', ?)";
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, action);
            ps.setString(2, details);
            ps.setString(3, "-" + windowMinutes + " minutes");
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            System.err.println("[AuditDao] FAILED to count action=" + action
                    + ": " + e.getMessage());
            return 0;
        }
    }

    /**
     * Kisi action ki sabse nayi entry ka <code>created_at</code>.
     *
     * <p>Dashboard ko dikhana hai ki "integrity kab check ki thi" - aur
     * woh jaankari audit log me <b>pehle se</b> hai
     * ({@link #ACTION_INTEGRITY_VERIFIED}). Alag table banana bekaar
     * hota.</p>
     *
     * @return "yyyy-MM-dd HH:mm:ss" ya <code>null</code> agar aisi koi
     *         entry kabhi hui hi nahi
     */
    public String findLastCreatedAtByAction(String action) {
        final String sql = "SELECT created_at FROM audit_logs "
                + "WHERE action = ? ORDER BY id DESC LIMIT 1";
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, action);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        } catch (SQLException e) {
            System.err.println("[AuditDao] FAILED to read last action="
                    + action + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * Dashboard ke liye sabse nayi audit entries (FR-11 last bullet:
     * "Recent audit logs").
     *
     * <h2>Actor ka naam yahanhi se kyun</h2>
     * <code>audit_logs</code> me sirf <code>actor_user_id</code> /
     * <code>actor_admin_id</code> hain. Dashboard par "kaun" dikhane
     * ke liye dono tables se username <code>LEFT JOIN</code> se aata
     * hai; dono NULL ho to <b>"system"</b> (startup, detection) -
     * yahi wahi actor NULL wala pattern hai jo FR-08 me tay hua.
     *
     * <h2>Yahan exception swallow kyun NAHI</h2>
     * Is class ke write methods fail-silent hain (audit business ko
     * nahi rokta) aur counter methods 0 return karte hain (warning
     * dikhani zaroori nahi). Par dashboard ka case ulta hai: agar
     * read fail ho aur hum khaali list return karein, to admin ko
     * "koi audit log hi nahi" dikhega - jo galat hai. Isliye
     * SQLException throw hoti hai aur servlet error box dikhata hai.
     *
     * @param limit kitni nayi entries (<=0 ho to 10)
     * @return nayi se purani, {@code limit} tak rows
     */
    public java.util.List<Entry> findRecent(int limit)
            throws SQLException {

        int lim = limit <= 0 ? 10 : limit;

        final String sql = "SELECT a.created_at, a.action, a.details, "
                + "a.ip_address, "
                + "COALESCE(u.username, d.username, 'system') AS actor "
                + "FROM audit_logs a "
                + "LEFT JOIN users u ON u.id = a.actor_user_id "
                + "LEFT JOIN admins d ON d.id = a.actor_admin_id "
                + "ORDER BY a.id DESC LIMIT ?";

        java.util.List<Entry> out = new java.util.ArrayList<>();
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, lim);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Entry(
                            rs.getString("created_at"),
                            rs.getString("actor"),
                            rs.getString("action"),
                            rs.getString("details"),
                            rs.getString("ip_address")));
                }
            }
        }
        return out;
    }

    /**
     * Ek audit row dashboard ke liye. Sab <code>public final</code> -
     * read-only display data.
     */
    public static class Entry {
        public final String createdAt;
        /** Username, ya "system" jab actor dono NULL ho. */
        public final String actor;
        public final String action;
        public final String details;
        public final String ipAddress;

        Entry(String createdAt, String actor, String action,
              String details, String ipAddress) {
            this.createdAt = createdAt;
            this.actor = actor;
            this.action = action;
            this.details = details;
            this.ipAddress = ipAddress;
        }
    }
}
