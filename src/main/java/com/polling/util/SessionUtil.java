package com.polling.util;

import com.polling.model.User;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * Session se judi har cheez ek jagah - magic strings phailne nahi deni.
 *
 * <h2>Session kya hota hai?</h2>
 * HTTP stateless hai (har request alag hai). Server kaise jaanta hai ki
 * "yeh wahi user hai jisne login kiya tha"? Answer: <b>HttpSession</b>.
 *
 * <pre>
 *   Browser                          Tomcat
 *   login POST  -------------------->  session id = ABC123 bana di
 *   Set-Cookie: JSESSIONID=ABC123  &lt;---
 *   polls GET (Cookie: JSESSIONID=ABC123)
 *   -------------------------------->  server ne ABC123 dhundha, user mila
 * </pre>
 *
 * <h2>Security points</h2>
 * <ul>
 *   <li>Cookie <b>HttpOnly</b> hoti hai (Tomcat default) - JS se chori nahi.</li>
 *   <li>Cookie <b>Secure</b> hoti hai jab HTTPS ho.</li>
 *   <li>Login par session <b>invalidate + recreate</b> karte hain
 *       (session fixation attack rokne ke liye) - Stage 5 ka LoginServlet.</li>
 * </ul>
 */
public final class SessionUtil {

    /* ---- Session attribute keys (ek hi jagah define) ---- */
    public static final String KEY_USER_ID   = "USER_ID";
    public static final String KEY_USERNAME  = "USERNAME";
    public static final String KEY_ROLE      = "ROLE";      // "USER" | "ADMIN"
    public static final String KEY_ADMIN_ID  = "ADMIN_ID";

    /** Role values */
    public static final String ROLE_USER  = "USER";
    public static final String ROLE_ADMIN = "ADMIN";

    private SessionUtil() {
    }

    /** Session create karta hai agar pehle se nahi hai. */
    public static HttpSession session(HttpServletRequest req) {
        return req.getSession(true);
    }

    /** Current session bina banaye (agar null to not-logged-in). */
    public static HttpSession peek(HttpServletRequest req) {
        return req.getSession(false);
    }

    /**
     * Normal user ko login me store karta hai.
     * Role USER set hota hai - AdminFilter isse ignore karega.
     */
    public static void storeUser(HttpSession session, User user) {
        session.setAttribute(KEY_USER_ID, user.getId());
        session.setAttribute(KEY_USERNAME, user.getUsername());
        session.setAttribute(KEY_ROLE, ROLE_USER);
    }

    /** Admin ko login me store karta hai (Stage 6). */
    public static void storeAdmin(HttpSession session, long adminId, String username) {
        session.setAttribute(KEY_ADMIN_ID, adminId);
        session.setAttribute(KEY_USERNAME, username);
        session.setAttribute(KEY_ROLE, ROLE_ADMIN);
    }

    /** @return logged-in user ka id, warna -1 */
    public static long userId(HttpServletRequest req) {
        HttpSession s = peek(req);
        if (s == null) {
            return -1L;
        }
        Object v = s.getAttribute(KEY_USER_ID);
        return (v instanceof Long l) ? l : -1L;
    }

    /** @return true agar koi normal user logged-in hai */
    public static boolean isLoggedIn(HttpServletRequest req) {
        HttpSession s = peek(req);
        return s != null
            && s.getAttribute(KEY_USER_ID) != null
            && ROLE_USER.equals(s.getAttribute(KEY_ROLE));
    }

    /** @return true agar admin logged-in hai (Stage 6) */
    public static boolean isAdmin(HttpServletRequest req) {
        HttpSession s = peek(req);
        return s != null && ROLE_ADMIN.equals(s.getAttribute(KEY_ROLE));
    }

    /**
     * Logout: session ko poori tarah uda deta hai.
     *
     * <p><b>invalidate() kyun zaroori?</b> Sirf attributes hata dena kaafi
     * nahi - server ka session object bhi destroy hona chahiye warna wahi
     * session id dobara use ho sakti hai. Invalidate ke baad browser ko
     * cookie bhi chahiye, isliye nayi (empty) session banani padti hai jisme
     * maxAge 0 set ho.</p>
     */
    public static void logout(HttpServletRequest req) {
        HttpSession s = peek(req);
        if (s != null) {
            s.invalidate();
        }
    }
}
