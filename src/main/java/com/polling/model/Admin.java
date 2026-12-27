package com.polling.model;

/**
 * Administrator entity - <code>admins</code> table ka Java representation.
 *
 * <h2>User se kya farq hai?</h2>
 * <ul>
 *   <li><b>admins</b> me email nahi hoti (PRD schema) - sirf username.</li>
 *   <li>Admin account <b>public registration se nahi banta</b>
 *       (PRD Section 4: "Admin accounts must not be created through
 *       unrestricted public registration"). Isliye is model ka koi
 *       RegisterServlet nahi hai - account startup par seed hota hai
 *       ({@link com.polling.util.AdminSeeder}).</li>
 *   <li>Role alag hota hai: <code>SessionUtil.ROLE_ADMIN</code>.</li>
 * </ul>
 *
 * <h2>Why a separate table and not a "role" column on users?</h2>
 * PRD explicitly lists <code>admins</code> as table #2. Alag table ka
 * practical faayda: admin ke columns kabhi user ke saath mix nahi hote,
 * aur ek query me user list me admin leak hone ka risk hi nahi.
 *
 * <h2>Security</h2>
 * Is class me sirf <b>hash</b> aur <b>salt</b> hai - plaintext password
 * kabhi field me nahi (PRD FR-01).
 */
public class Admin {

    private long id;
    private String username;
    private String passwordHash;   // PBKDF2 derived key (hex)
    private String salt;           // random 16 bytes (hex)
    private String fullName;
    private String createdAt;      // SQLite datetime('now')

    /** Default constructor - JDBC ResultSet se banane ke liye. */
    public Admin() {
    }

    /** Seeder ke liye - woh fields jo insert me jaate hain. */
    public Admin(String username, String passwordHash, String salt, String fullName) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.salt = salt;
        this.fullName = fullName;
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

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    /**
     * Debug ke liye - password hash aur salt kabhi include NAHI karte.
     * Log file leak ho sakti hai.
     */
    @Override
    public String toString() {
        return "Admin{id=" + id + ", username='" + username + "'}";
    }
}
