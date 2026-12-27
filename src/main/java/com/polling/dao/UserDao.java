package com.polling.dao;

import com.polling.model.User;
import com.polling.util.DbConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * <b>DAO Layer</b> - Data Access Object for the <code>users</code> table.
 *
 * <h2>Yeh layer kya karti hai</h2>
 * <b>Sirf SQL.</b> Yahan koi business rule nahi, koi password hashing nahi,
 * koi session handling nahi. Bas: INSERT, SELECT, UPDATE.
 *
 * <h2>Golden rule: PreparedStatement, hamesha</h2>
 * <pre>
 *   // GALAT - SQL injection
 *   "SELECT * FROM users WHERE email = '" + email + "'"
 *   // email = x' OR '1'='1   ->  poora table nikal gaya
 *
 *   // SAHI - value query ka hissa NAHI banti
 *   "SELECT * FROM users WHERE email = ?"   +  ps.setString(1, email)
 * </pre>
 * Driver value ko alag bhejta hai - DB ko pata hi nahi chalta ki wo data hai.
 *
 * <h2>Connection kahan se?</h2>
 * Har method apna connection banata hai aur <b>try-with-resources</b> me
 * close karta hai. Leak hone ka sawal hi nahi.
 */
public class UserDao {

    /**
     * Naya user insert karta hai.
     *
     * <p>Duplicate email/username par SQLite <code>UNIQUE constraint</code>
     * exception dega - hum usse catch karke meaningful message return
     * karte hain (user ko SQL error dikhana = bad practice).</p>
     *
     * @return saved user (id populated)
     * @throws SQLException agar DB error aaye
     * @throws DuplicateUserException agar email/username pehle se hai
     */
    public User insert(User user) throws SQLException, DuplicateUserException {
        final String sql = "INSERT INTO users (username, email, password_hash, salt, status) "
                         + "VALUES (?, ?, ?, ?, ?)";

        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setString(1, user.getUsername());
            ps.setString(2, user.getEmail());
            ps.setString(3, user.getPasswordHash());
            ps.setString(4, user.getSalt());
            ps.setString(5, user.getStatus());

            try {
                ps.executeUpdate();
            } catch (SQLException e) {
                if (isUniqueViolation(e)) {
                    throw new DuplicateUserException(
                            "That username or email is already registered.", e);
                }
                throw e;
            }

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    user.setId(keys.getLong(1));
                }
            }
        }
        return user;
    }

    /**
     * Email se user dhundhta hai (login ke liye).
     *
     * @return user ya <code>null</code> agar nahi mila
     */
    public User findByEmail(String email) throws SQLException {
        final String sql = "SELECT id, username, email, password_hash, salt, status, created_at "
                         + "FROM users WHERE email = ?";
        return queryOne(sql, email);
    }

    /**
     * Username se user dhundhta hai (login "ya username se" ke liye).
     */
    public User findByUsername(String username) throws SQLException {
        final String sql = "SELECT id, username, email, password_hash, salt, status, created_at "
                         + "FROM users WHERE username = ?";
        return queryOne(sql, username);
    }

    /** Common SELECT helper - dono find methods isi ko use karte hain. */
    private User queryOne(String sql, String value) throws SQLException {
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, value);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        }
    }

    /**
     * ResultSet row -> User object mapping.
     *
     * <p><b>Yehi "ORM" ka kaam hai</b> - hum manually kar rahe hain kyunki
     * Hibernate/JPA allowed nahi hai (PRD stack).</p>
     */
    private User map(ResultSet rs) throws SQLException {
        User u = new User();
        u.setId(rs.getLong("id"));
        u.setUsername(rs.getString("username"));
        u.setEmail(rs.getString("email"));
        u.setPasswordHash(rs.getString("password_hash"));
        u.setSalt(rs.getString("salt"));
        u.setStatus(rs.getString("status"));
        u.setCreatedAt(rs.getString("created_at"));
        return u;
    }

    /** Dashboard ke liye total users count (Stage 14). */
    public long countAll() throws SQLException {
        final String sql = "SELECT COUNT(*) AS c FROM users";
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong("c") : 0L;
        }
    }

    /**
     * SQLite UNIQUE error pehchano.
     *
     * <p>Driver message me table+column aa jaata hai:
     * <code>UNIQUE constraint failed: users.email</code>. Hum exact match
     * ki bajaye <code>contains</code> use karte hain taaki driver version
     * badalne par bhi kaam kare.</p>
     */
    private static boolean isUniqueViolation(SQLException e) {
        String msg = e.getMessage();
        return msg != null && msg.toLowerCase().contains("unique constraint");
    }

    /**
     * Custom exception - isse Service layer bina SQL details ke samajh
     * sakta hai ki "user already exists" wala case hai.
     */
    public static class DuplicateUserException extends Exception {
        private static final long serialVersionUID = 1L;

        public DuplicateUserException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
