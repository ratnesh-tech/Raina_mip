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
     * <b>Koi bhi</b> logged-in principal - user ya admin.
     *
     * <h2>Yeh method kyun chahiye (Stage 6 ka farq)</h2>
     * <pre>
     *   isLoggedIn()  = ROLE_USER  hai?     → user pages ke liye
     *   isAdmin()     = ROLE_ADMIN hai?     → admin pages ke liye
     *   isAuthenticated() = dono me se koi? → "login required" wale pages
     * </pre>
     *
     * <p>Agar AuthFilter par <code>isLoggedIn()</code> hi rehne dete to
     * admin <code>/polls</code>, <code>/results</code> nahi khool paata -
     * jabki PRD chahiye ki admin results dekhe aur integrity verify kare.
     * Isliye shared pages par <b>login</b> maangte hain, <b>role</b> nahi.
     * Role-specific pages (admin ke) par {@link #isAdmin} lagta hai.</p>
     */
    public static boolean isAuthenticated(HttpServletRequest req) {
        HttpSession s = peek(req);
        if (s == null) {
            return false;
        }
        Object role = s.getAttribute(KEY_ROLE);
        if (ROLE_ADMIN.equals(role)) {
            return s.getAttribute(KEY_ADMIN_ID) != null;
        }
        if (ROLE_USER.equals(role)) {
            return s.getAttribute(KEY_USER_ID) != null;
        }
        return false;
    }

    /** @return logged-in admin ka id, warna -1 */
    public static long adminId(HttpServletRequest req) {
        HttpSession s = peek(req);
        if (s == null) {
            return -1L;
        }
        Object v = s.getAttribute(KEY_ADMIN_ID);
        return (v instanceof Long l) ? l : -1L;
    }

    /**
     * Flash message: ek request ke liye message, agli request me ek baar
     * dikhakar gayab.
     *
     * <h2>Yeh query parameter se behtar kyun hai?</h2>
     * <pre>
     *   ?err=Poll+not+found        --&gt; URL me message, browser history me
     *   ?err=&lt;script&gt;...          --&gt; XSS ka raasta (agar kabhi bhool jaao
     *                                  ko encode karna)
     *   session flash              --&gt; message URL me kabhi nahi aata
     * </pre>
     * Flash apne aap delete ho jaata hai ({@link #takeFlash}) - dobara
     * dikhne ka sawaal nahi.
     */
    public static final String KEY_FLASH = "FLASH";

    /** Agli request ke liye message set karta hai. */
    public static void setFlash(HttpServletRequest req, String message) {
        if (message != null) {
            session(req).setAttribute(KEY_FLASH, message);
        }
    }

    /**
     * Message padhta hai aur <b>turant hata deta hai</b>.
     *
     * @return message ya <code>null</code>
     */
    public static String takeFlash(HttpServletRequest req) {
        HttpSession s = peek(req);
        if (s == null) {
            return null;
        }
        Object v = s.getAttribute(KEY_FLASH);
        s.removeAttribute(KEY_FLASH);
        return (v instanceof String str) ? str : null;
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
