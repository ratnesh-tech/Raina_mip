package com.polling.dao;

import com.polling.model.SuspiciousActivity;
import com.polling.util.DbConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * <b>DAO</b> - <code>suspicious_activities</code> (FR-09).
 *
 * <h2>Failure par chup rehna zaroori hai</h2>
 * Yeh insert <b>request ko nahi rokna</b> chahta. Sochiye: user ne vote
 * kiya, galat option bheja, humne suspicious activity likhne ki koshish
 * ki aur woh DB error de - kya vote reject ho jaana chahiye? Nahi.
 * Isliye yahan exception throw nahi hota, sirf log hota hai.
 *
 * <p>Yeh ek <b>deliberate trade-off</b> hai: suspicious log me entry
 * kho sakti hai, lekin user ka kaam nahi rukta. Production me iske liye
 * alag durable queue hoti hai.</p>
 *
 * <h2>Stage 8/9 me kya hai vs Stage 12 me kya aayega</h2>
 * Abhi keval <b>raw rows</b> likhna (kyunki TC-11/TC-12 seedha row
 * maangte hain). Stage 12 me aayega:
 * <ul>
 *   <li>threshold - "ek IP se N failed attempts = HIGH severity"</li>
 *   <li>repeated failed login detection</li>
 *   <li>admin review + resolve workflow</li>
 * </ul>
 */
public class SuspiciousActivityDao {

    private static final Logger LOG =
            Logger.getLogger(SuspiciousActivityDao.class.getName());

    /**
     * Ek suspicious activity record karta hai.
     *
     * <p><b>Kabhi exception nahi throw karta.</b> Failure sirf log me.</p>
     *
     * @return saved row ka id, ya <code>-1</code> agar insert fail hua
     */
    public long insert(SuspiciousActivity a) {
        final String sql = "INSERT INTO suspicious_activities "
                + "(actor_user_id, actor_admin_id, activity_type, description, "
                + " severity, ip_address, resolved) VALUES (?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql,
                     Statement.RETURN_GENERATED_KEYS)) {

            if (a.getActorUserId() == null) {
                ps.setNull(1, java.sql.Types.INTEGER);
            } else {
                ps.setLong(1, a.getActorUserId());
            }
            if (a.getActorAdminId() == null) {
                ps.setNull(2, java.sql.Types.INTEGER);
            } else {
                ps.setLong(2, a.getActorAdminId());
            }
            ps.setString(3, a.getActivityType());
            ps.setString(4, a.getDescription());
            ps.setString(5, a.getSeverity());
            ps.setString(6, a.getIpAddress());
            ps.setInt(7, a.getResolved());

            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
            return -1;

        } catch (SQLException e) {
            LOG.log(Level.WARNING,
                    "Could not record suspicious activity type="
                            + a.getActivityType(), e);
            return -1;
        }
    }

    /**
     * Kitni rows hain kisi type ki - test aur Stage 12 ke threshold ke
     * liye.
     */
    public int countByType(String activityType) {
        final String sql = "SELECT COUNT(*) FROM suspicious_activities "
                + "WHERE activity_type = ?";
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, activityType);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "COUNT failed for " + activityType, e);
            return -1;
        }
    }

    /**
     * Window ke andar kitni rows hain jinka description kisi prefix se
     * shuru hoti hai (FR-09: ek identifier par ek window me EK hi
     * flag).
     *
     * <p><b>Ek flag per window per identifier</b> - warna attacker
     * threshold ke baad har attempt par table bhar deta. Prefix match
     * <code>LIKE</code> ki jagah <code>substr(...) = ?</code> hai,
     * kyunki identifier user-controlled hai aur usme <code>%</code> se
     * wildcard injection ho jaati.</p>
     *
     * @param descriptionPrefix description ka woh hissa jo fix hai
     *        (jaise <code>identifier=alice</code>)
     * @param windowMinutes      pichhle kitne minute me
     */
    public int countRecentByTypeAndPrefix(String activityType,
                                          String descriptionPrefix,
                                          int windowMinutes) {
        final String sql = "SELECT COUNT(*) FROM suspicious_activities "
                + "WHERE activity_type = ? "
                + "AND substr(description, 1, length(?)) = ? "
                + "AND created_at >= datetime('now', ?)";
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, activityType);
            ps.setString(2, descriptionPrefix);
            ps.setString(3, descriptionPrefix);
            ps.setString(4, "-" + windowMinutes + " minutes");
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "COUNT(prefix) failed for " + activityType,
                    e);
            return 0;
        }
    }
}
