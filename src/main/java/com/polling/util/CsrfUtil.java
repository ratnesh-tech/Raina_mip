package com.polling.util;

import jakarta.servlet.http.HttpSession;

import java.security.MessageDigest;

/**
 * CSRF (Cross-Site Request Forgery) protection - PRD NFR requirement.
 *
 * <h2>Attack kya hota hai?</h2>
 * Aap logged-in ho. Attacker ki website me ye hai:
 * <pre>&lt;form action="http://localhost:8080/secure-polling/vote" method="post"&gt;
 *   &lt;input name="optionId" value="99"&gt;
 * &lt;/form&gt;
 * &lt;script&gt;document.forms[0].submit()&lt;/script&gt;</pre>
 * Browser aapke <b>hi cookies</b> bhejta hai -> server ko lagta hai aapne
 * vote diya. Aapko pata bhi nahi chalta.
 *
 * <h2>Defence: per-session secret token</h2>
 * <ol>
 *   <li>Session banate hi ek <b>random 32-byte token</b> bana lo.</li>
 *   <li>Har HTML form me <code>&lt;input type="hidden" name="_csrf"&gt;</code>.</li>
 *   <li>Server POST par token <b>session ke token se compare</b> kare.</li>
 *   <li>Match nahi hua -> <b>403</b>, action bilkul nahi hua.</li>
 * </ol>
 * Attacker ki site aapka session cookie bhej to sakti hai, lekin
 * <b>token nahi</b> (uski origin me wo HTML nahi hai). Yehi "same-origin
 * policy" ka fayda hai.
 *
 * <h2>Why per-session and not per-form?</h2>
 * Per-form token bhi kaam karta hai, lekin per-session kam code hai aur
 * beginner-friendly. Is project ke threat model ke liye kaafi hai.
 */
public final class CsrfUtil {

    /** Form field ka naam. Har POST form me yahi hona chahiye. */
    public static final String PARAM = "_csrf";

    /** Session attribute jisme token rakha jaata hai. */
    private static final String SESSION_KEY = "CSRF_TOKEN";

    /** Token kitne bytes ka ho (32 bytes = 256 bits entropy). */
    private static final int TOKEN_BYTES = 32;

    private CsrfUtil() {
    }

    /**
     * Session ka CSRF token return karta hai; pehli baar generate karta hai.
     *
     * @param session current HttpSession (null nahi hona chahiye)
     * @return hex token - HTML form ke hidden field me daal do
     */
    public static String token(HttpSession session) {
        synchronized (session) {
            Object existing = session.getAttribute(SESSION_KEY);
            if (existing instanceof String s && !s.isEmpty()) {
                return s;
            }
            String fresh = PasswordUtil.randomToken(TOKEN_BYTES);
            session.setAttribute(SESSION_KEY, fresh);
            return fresh;
        }
    }

    /**
     * Submit kiya gaya token session ke token se match karta hai ya nahi.
     *
     * <p><b>Constant-time compare</b> - timing attack se bachne ke liye
     * {@link MessageDigest#isEqual}.</p>
     *
     * @return true agar valid hai (yaani request safe hai)
     */
    public static boolean isValid(HttpSession session, String submitted) {
        if (session == null || submitted == null || submitted.isEmpty()) {
            return false;
        }
        Object stored = session.getAttribute(SESSION_KEY);
        if (!(stored instanceof String expected) || expected.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(expected.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                                     submitted.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /**
     * Ek-use-once token: submit ke turant baad delete.
     *
     * <p><b>Kyun?</b> Replay attack rokne ke liye - agar attacker ek valid
     * POST capture kare to wo dobara chala nahi sake. Session ke token ko
     * yahan delete <b>nahi</b> karte, warna back-button par form dobara
     * submit karne par error aata (bad UX). Token session ke lifetime tak
     * valid rehta hai - college project ke liye yeh standard trade-off hai.</p>
     */
    public static void clear(HttpSession session) {
        if (session != null) {
            session.removeAttribute(SESSION_KEY);
        }
    }
}
