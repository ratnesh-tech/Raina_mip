package com.polling.service;

import com.polling.dao.UserDao;
import com.polling.dao.UserDao.DuplicateUserException;
import com.polling.model.User;
import com.polling.util.PasswordUtil;
import com.polling.util.Validation;

import java.sql.SQLException;
import java.util.List;

/**
 * <b>Service Layer</b> - business logic aur security checks.
 *
 * <h2>Layer ka farq (viva question)</h2>
 * <ul>
 *   <li><b>Servlet</b> - HTTP padhta hai, session set karta hai, page
 *       bhejta hai. <i>Traffic policeman.</i></li>
 *   <li><b>Service</b> - rules lagata hai: validate, hash, duplicate check.
 *       <i>Judge.</i></li>
 *   <li><b>DAO</b> - sirf SQL. <i>Clerk.</i></li>
 * </ul>
 * Iska faayda: ek hi Service ko Servlet <b>aur</b> test dono use kar sakte
 * hain. Business rule badalna ho to sirf yahan badlo.
 *
 * <h2>Authentication ka flow</h2>
 * <pre>
 *   register():  validate -> duplicate check -> PBKDF2 hash -> DAO.insert
 *   login():     validate -> find user -> PBKDF2 verify -> status check
 * </pre>
 */
public class AuthService {

    private final UserDao userDao;

    public AuthService() {
        this.userDao = new UserDao();
    }

    /** Test ke liye - DAO inject kar sakte ho (dependency injection ka chhota roop). */
    public AuthService(UserDao userDao) {
        this.userDao = userDao;
    }

    /* ==========================================================
     *  REGISTRATION  (FR-01)
     * ========================================================== */

    /**
     * Naya account banata hai.
     *
     * <h2>Steps</h2>
     * <ol>
     *   <li>Server-side validation (client se kuch bhi aa sakta hai)</li>
     *   <li>Duplicate email/username check (DB constraint bhi hai, yeh
     *       pehle se achha error message dene ke liye)</li>
     *   <li>PBKDF2 hash + random salt generate</li>
     *   <li>DAO se INSERT</li>
     * </ol>
     *
     * @return saved User (id ke saath)
     * @throws ValidationException agar inputs galat hain - message list ke saath
     * @throws DuplicateUserException agar email/username already used
     * @throws SQLException agar DB problem aaye
     */
    public User register(String username, String email, String password,
                         String confirm) throws Exception {

        // 1. Validation - error list user ko dikhani hai
        List<String> errors = Validation.register(username, email, password, confirm);
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }

        String cleanUser = Validation.trim(username);
        String cleanMail = Validation.trim(email).toLowerCase();

        // 2. Duplicate check (friendly error ke liye)
        if (userDao.findByEmail(cleanMail) != null) {
            throw new DuplicateUserException(
                    "That email is already registered. Try logging in.", null);
        }
        if (userDao.findByUsername(cleanUser) != null) {
            throw new DuplicateUserException(
                    "That username is already taken.", null);
        }

        // 3. Hash - PLAINTEXT PASSWORD YAHAN SE GAYAB HO JAATA HAI
        String[] hashAndSalt = PasswordUtil.createHash(password);

        // 4. Save
        User user = new User(cleanUser, cleanMail, hashAndSalt[0], hashAndSalt[1]);
        return userDao.insert(user);
    }

    /* ==========================================================
     *  LOGIN  (FR-02)
     * ========================================================== */

    /**
     * Credentials verify karta hai.
     *
     * <h2>Security details</h2>
     * <ul>
     *   <li><b>Dono</b> email aur username se login chalta hai.</li>
     *   <li>Galat password par bhi PBKDF2 <b>poora 120k iterations</b> chalata
     *       hai (user nahi mila to bhi). Yeh <b>timing attack</b> rokta hai -
     *       warna attacker "user exist karta hai" ya nahi, time se jaan sakta
     *       tha.</li>
     *   <li>Suspended account login nahi kar sakta.</li>
     *   <li>Exact "wrong username vs wrong password" message <b>nahi</b>
     *       batate - account enumeration rokne ke liye.</li>
     * </ul>
     *
     * @return User agar sab sahi hai, warna <code>null</code>
     * @throws SQLException DB problem
     */
    public User login(String identifier, String password) throws SQLException {
        List<String> errors = Validation.login(identifier, password);
        if (!errors.isEmpty()) {
            return null;   // blank form = failed attempt
        }

        String id = Validation.trim(identifier);

        // Email ya username - dono try karte hain
        User user = userDao.findByEmail(id.toLowerCase());
        if (user == null) {
            user = userDao.findByUsername(id);
        }

        if (user == null) {
            // Dummy verify - same time leta hai, warna user enumeration possible
            try {
                PasswordUtil.verify(password,
                        "0".repeat(64), "0".repeat(32));
            } catch (Exception ignored) {
                // ignore - yeh sirf time-wasting ke liye hai
            }
            return null;
        }

        if (!PasswordUtil.verify(password, user.getPasswordHash(), user.getSalt())) {
            return null;
        }

        if (!user.isActive()) {
            return null;   // suspended
        }

        return user;
    }

    /* ==========================================================
     *  Small result type for validation errors
     * ========================================================== */

    /**
     * Validation failure ko carry karne ke liye.
     *
     * <p><b>Why a custom exception?</b> Kyunki "user ko dikhane wala message"
     * aur "programmer ko dikhane wala error" alag cheezein hain. Isme hum
     * list le jaate hain, Servlet usse HTML me badal deta hai.</p>
     */
    public static class ValidationException extends Exception {
        private static final long serialVersionUID = 1L;
        // transient: exception ka structured data serialize hone par
        // nahi jaana chahiye (message already Exception me hai).
        private final transient List<String> errors;

        public ValidationException(List<String> errors) {
            super(String.join(" ", errors));
            this.errors = errors;
        }

        public List<String> getErrors() {
            return errors;
        }
    }
}
