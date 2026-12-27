package com.polling.dao;

import com.polling.model.Admin;
import com.polling.util.DbConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * <b>DAO Layer</b> - Data Access Object for the <code>admins</code> table.
 *
 * <h2>Sirf SQL</h2>
 * Yahan koi password hashing nahi, koi session logic nahi - wahi rule jo
 * {@link UserDao} par lagta hai. PreparedStatement <b>hamesha</b>
 * (SQL injection rokne ke liye).
 *
 * <h2>Yahan 3 methods hain, kyun?</h2>
 * <ul>
 *   <li>{@link #countAll()} - startup par check: kya admin pehle se hai?</li>
 *   <li>{@link #insert(Admin)} - pehli baar account seed karne ke liye</li>
 *   <li>{@link #findByUsername(String)} - login verify karne ke liye</li>
 * </ul>
 * Isse zyada methods Stage 14 (dashboard) me add honge.
 */
public class AdminDao {

    /**
     * Kitne admin accounts hain.
     *
     * <p>Yeh "seed kab karna hai" decide karta hai. Agar count &gt; 0 ho
     * to hum <b>kabhi</b> dobara seed nahi karte - warna har restart par
     * default password wapas aa jaata (serious security hole).</p>
     */
    public long countAll() throws SQLException {
        final String sql = "SELECT COUNT(*) AS c FROM admins";
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong("c") : 0L;
        }
    }

    /**
     * Username se admin dhundhta hai (login ke liye).
     *
     * @return admin ya <code>null</code> agar nahi mila
     */
    public Admin findByUsername(String username) throws SQLException {
        final String sql = "SELECT id, username, password_hash, salt, "
                         + "full_name, created_at FROM admins WHERE username = ?";
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        }
    }

    /**
     * Naya admin insert karta hai (sirf {@link com.polling.util.AdminSeeder}).
     *
     * @return saved admin (id populated)
     * @throws DuplicateAdminException agar username pehle se hai
     */
    public Admin insert(Admin admin) throws SQLException, DuplicateAdminException {
        final String sql = "INSERT INTO admins (username, password_hash, salt, full_name) "
                         + "VALUES (?, ?, ?, ?)";

        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setString(1, admin.getUsername());
            ps.setString(2, admin.getPasswordHash());
            ps.setString(3, admin.getSalt());
            ps.setString(4, admin.getFullName());

            try {
                ps.executeUpdate();
            } catch (SQLException e) {
                if (e.getMessage() != null
                        && e.getMessage().toLowerCase().contains("unique constraint")) {
                    throw new DuplicateAdminException(
                            "That admin username already exists.", e);
                }
                throw e;
            }

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    admin.setId(keys.getLong(1));
                }
            }
        }
        return admin;
    }

    /** ResultSet row -> Admin mapping (manual "ORM"). */
    private Admin map(ResultSet rs) throws SQLException {
        Admin a = new Admin();
        a.setId(rs.getLong("id"));
        a.setUsername(rs.getString("username"));
        a.setPasswordHash(rs.getString("password_hash"));
        a.setSalt(rs.getString("salt"));
        a.setFullName(rs.getString("full_name"));
        a.setCreatedAt(rs.getString("created_at"));
        return a;
    }

    /** Custom exception - Service ko bina SQL details ke pata chalta hai. */
    public static class DuplicateAdminException extends Exception {
        private static final long serialVersionUID = 1L;

        public DuplicateAdminException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
