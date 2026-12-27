package com.polling.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * <b>FR-07: SHA-256 response integrity.</b>
 *
 * <h2>IMPORTANT - hashing is NOT encryption</h2>
 * SHA-256 yahan <b>tamper detection</b> ke liye hai, <i>secrecy</i> ke
 * liye nahi:
 * <ul>
 *   <li>Hash ek-way function hai: hash se original wapas nahi nikalta</li>
 *   <li>Lekin hash <b>public</b> hota hai - koi bhi dobara calculate
 *       kar sakta hai. Isliye hash "chhupana" nahi, "badalna pakadna"
 *       batata hai</li>
 *   <li>Agar attacker apna vote badal kar <b>apna naya bhi hash</b>
 *       likh de to kya hoga? Tab bhi hash match karega - <b>yehi</b>
 *       limitation hai. Isliye hash database me hi rakha hai aur audit
 *       controls (FR-08) us par nazar rakhte hain.</li>
 * </ul>
 * Yeh limitation PRD Section 7 bhi explicitly maangta hai - aur isi liye
 * <code>integrity_ok</code> column bhi hai: verification ke baad status
 * store hota hai, sirf hash nahi.
 *
 * <h2>Kya hash me jaata hai?</h2>
 * <pre>user_id | poll_id | option_id | vote_choice | created_at</pre>
 * Yeh paancho columns <b>response ki poori identity</b> hain. Agar
 * kisi ne bhi in me se koi bhi badla (vote kisi aur poll me kar diya,
 * ya timestamp khiska) to hash dobara calculate karne par match nahi
 * hoga.
 *
 * <h2>Separator kyun control character?</h2>
 * Agar hum pipe use karte to <code>vote_choice</code> me khud pipe
 * hone par fields overlap ho sakte the - ek classic <b>field-shifting</b>
 * galti jisse attacker alag-alag values ka same hash bana sakta hai.
 * Control character 0x01 user input me type karna possible nahi hai,
 * isliye woh safe separator hai.
 *
 * <h2>created_at kyun Java se set hota hai</h2>
 * Agar SQLite ka <code>DEFAULT datetime('now')</code> value set kare to
 * hume INSERT se <i>pehle</i> pata nahi hota, aur hash me daal nahi
 * paate. Isliye timestamp Java se banaya jaata hai (UTC, bilkul wahi
 * format jo SQLite use karta hai) - aur hash usse bhi cover hota hai.
 */
public final class HashUtil {

    private HashUtil() {
    }

    /** SQLite <code>datetime('now')</code> ka exact format: UTC, second precision. */
    private static final DateTimeFormatter DB_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                    .withZone(ZoneOffset.UTC);

    /**
     * Hash fields ko alag karne wala character (ASCII 0x01).
     *
     * <p>Numeric literal isliye, <code>'\\u0001'</code> ki jagah - woh
     * source me control character chhupa deta hai jo kisi bhi editor ya
     * tool me chupchaap toot sakta hai.</p>
     */
    private static final char SEP = 1;

    /**
     * SHA-256 digest ko <b>lowercase hex</b> me deta hai (64 chars).
     *
     * @param text UTF-8 me encode hokar hash hoga
     * @return 64-character lowercase hex string
     * @throws IllegalStateException agar JVM me SHA-256 hi na ho
     *         (theoretical - every JRE ships it)
     */
    public static String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(text.getBytes(StandardCharsets.UTF_8));

            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();

        } catch (NoSuchAlgorithmException e) {
            // Har JRE me SHA-256 hota hai - yahan aana matlab JVM hi
            // toota hua hai, isliye chup chaap proceed karna theek nahi.
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Abhi ka UTC time, SQLite <code>datetime('now')</code> format me. */
    public static String nowUtc() {
        return DB_TIME.format(Instant.now());
    }

    /**
     * Ek stored response ka integrity hash (FR-07 step 1 + 2).
     *
     * <p>Yeh function <b>do jagah</b> use hota hai:</p>
     * <ol>
     *   <li><b>Insert ke waqt</b> - hash banao aur store karo (Stage 8)</li>
     *   <li><b>Verification ke waqt</b> (Stage 10) - stored row ke
     *       values se dobara banao aur compare karo. Dono jagah
     *       <b>same function</b> hona zaroori hai, warna har bar false
     *       mismatch milega.</li>
     * </ol>
     *
     * @param createdAt SQLite format ka UTC timestamp (row ki value)
     */
    public static String responseHash(long userId, long pollId, long optionId,
                                      String voteChoice, String createdAt) {
        String payload = userId + String.valueOf(SEP) + pollId + SEP + optionId
                + SEP + (voteChoice == null ? "" : voteChoice)
                + SEP + (createdAt == null ? "" : createdAt);
        return sha256(payload);
    }

    /** Hex string valid SHA-256 output hai ya nahi (test helper). */
    public static boolean isSha256Hex(String s) {
        return s != null && s.length() == 64 && s.matches("[0-9a-f]{64}");
    }
}
