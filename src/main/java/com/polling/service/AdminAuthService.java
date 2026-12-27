package com.polling.service;

import com.polling.dao.AdminDao;
import com.polling.model.Admin;
import com.polling.util.PasswordUtil;
import com.polling.util.Validation;

import java.sql.SQLException;
import java.util.List;

/**
 * <b>FR-03: Admin Authentication</b> - alag admin login.
 *
 * <h2>User login se kya same hai, kya nahi?</h2>
 * <table border="1">
 *   <tr><th></th><th>User</th><th>Admin</th></tr>
 *   <tr><td>Table</td><td>users</td><td>admins</td></tr>
 *   <tr><td>Login page</td><td>/login</td><td>/admin/login</td></tr>
 *   <tr><td>Identifier</td><td>email ya username</td><td>sirf username</td></tr>
 *   <tr><td>Hashing</td><td colspan="2">PBKDF2, 120k iterations - SAME</td></tr>
 *   <tr><td>Session role</td><td>USER</td><td>ADMIN</td></tr>
 * </table>
 *
 * <h2>Timing attack defence (same as AuthService)</h2>
 * Agar username exist hi nahi karta, tab bhi hum ek <b>dummy PBKDF2
 * verify</b> chalate hain. Warna attacker login ke response time se
 * jaan sakta tha ki kaunse admin accounts asli hain.
 *
 * <h2>Brute-force note</h2>
 * Abhi sirf constant message dikhate hain. Repeated failures ko
 * <b>suspicious activity</b> me record karna Stage 12 ka kaam hai -
 * yahan uska hook chhod diya gaya hai.
 */
public class AdminAuthService {

    private final AdminDao adminDao;

    public AdminAuthService() {
        this.adminDao = new AdminDao();
    }

    /** Test ke liye - DAO inject kar sakte ho. */
    public AdminAuthService(AdminDao adminDao) {
        this.adminDao = adminDao;
    }

    /**
     * Admin credentials verify karta hai.
     *
     * @param username admin ka username (case-sensitive, PRD schema UNIQUE)
     * @param password plain password (sirf is method tak mehbood)
     * @return Admin agar sab sahi hai, warna <code>null</code>
     * @throws SQLException DB problem
     */
    public Admin login(String username, String password) throws SQLException {
        List<String> errors = Validation.login(username, password);
        if (!errors.isEmpty()) {
            return null;   // blank form = failed attempt
        }

        String name = Validation.trim(username);
        Admin admin = adminDao.findByUsername(name);

        if (admin == null) {
            // Dummy verify - same time, warna "username exists?" leak ho jaata
            try {
                PasswordUtil.verify(password, "0".repeat(64), "0".repeat(32));
            } catch (Exception ignored) {
                // ignore - sirf time waste karne ke liye
            }
            return null;
        }

        if (!PasswordUtil.verify(password, admin.getPasswordHash(), admin.getSalt())) {
            return null;
        }

        // Admin table me status column nahi hai (PRD schema) - isliye
        // yahan koi suspended-check nahi. Future me column add ho to yahan.
        return admin;
    }
}
