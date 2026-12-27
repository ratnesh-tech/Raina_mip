package com.polling.model;

import java.time.Instant;

/**
 * User entity - <code>users</code> table ka Java representation.
 *
 * <h2>Yeh kya hai?</h2>
 * Ek "Plain Old Java Object" (POJO): sirf data rakhti hai, koi database
 * logic nahi. DAO layer isse read/write karti hai, Service layer ispar
 * rules lagati hai, Servlet isse browser ko bhejta hai.
 *
 * <h2>Why no password field?</h2>
 * Is class me sirf <b>hash</b> aur <b>salt</b> hai - kabhi plaintext
 * password nahi. Agar object log ho jaye to bhi password safe rehta hai.
 */
public class User {

    public static final String STATUS_ACTIVE    = "ACTIVE";
    public static final String STATUS_SUSPENDED = "SUSPENDED";

    private long id;
    private String username;
    private String email;
    private String passwordHash;   // PBKDF2 derived key (hex)
    private String salt;           // random 16 bytes (hex)
    private String status;
    private String createdAt;      // SQLite datetime('now') -> "YYYY-MM-DD HH:MM:SS"

    /** Default constructor - JDBC ResultSet se banane ke liye. */
    public User() {
    }

    /** Sirf woh fields jo registration me bharte hain. */
    public User(String username, String email, String passwordHash, String salt) {
        this.username = username;
        this.email = email;
        this.passwordHash = passwordHash;
        this.salt = salt;
        this.status = STATUS_ACTIVE;
    }

    /* ---------- getters / setters ---------- */

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getSalt() {
        return salt;
    }

    public void setSalt(String salt) {
        this.salt = salt;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    public boolean isActive() {
        return STATUS_ACTIVE.equals(status);
    }

    /** Registration time (epoch seconds) - audit log ke liye. */
    public Instant createdInstant() {
        return Instant.now();
    }

    /**
     * Debug ke liye - password hash kabhi include NAHI karte.
     * Agar isme hash daal diya to log file leak ho sakti hai.
     */
    @Override
    public String toString() {
        return "User{id=" + id + ", username='" + username + "', email='" + email
                + "', status='" + status + "'}";
    }
}
