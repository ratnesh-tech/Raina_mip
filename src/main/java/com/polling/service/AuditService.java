package com.polling.service;

import com.polling.dao.AuditDao;
import com.polling.util.Escaper;

/**
 * <b>FR-08 / FR-03 last bullet: "Record important administrator
 * activities."</b>
 *
 * <h2>Yeh Service kya karta hai?</h2>
 * Servlet/Service se audit likhwate waqt <b>actor kaun hai</b> yeh
 * decide karna + details ko <b>plain text</b> me rakhna. Dono ek jagah
 * centralise hain, warna har call site par wahi galti ho sakti hai.
 *
 * <h2>Details me HTML kyun nahi?</h2>
 * Audit log admin dashboard par dikhega (Stage 14). Agar hum details me
 * HTML chhod dein to XSS ban jaata - admin ka browser hi attacker ka
 * ban jaata hai. Isliye details hamesha <b>plain text</b> rakhte hain aur
 * rendering par escape karte hain ({@link Escaper#html}).
 *
 * <h2>Stage 11 me kya badla</h2>
 * Abhi <b>sab</b> important events jaate hain - admin ke saath saath
 * user-side bhi: <code>USER_REGISTER</code>, <code>LOGIN_SUCCESS</code>,
 * <code>LOGIN_FAILED</code>, <code>LOGOUT</code>,
 * <code>VOTE_SUBMITTED</code>. Yeh FR-08 ki poori list hai.
 *
 * <p>Ab tak <i>record</i> hota hai; <b>list dikhana</b> (admin
 * dashboard par audit tail) Stage 14 ka kaam hai - wahan bhi rendering
 * par escape hi hoga, kyunki details me user input hai
 * (<code>identifier=...</code>).</p>
 */
public class AuditService {

    private final AuditDao auditDao;

    public AuditService() {
        this.auditDao = new AuditDao();
    }

    /** Test ke liye - DAO inject. */
    public AuditService(AuditDao auditDao) {
        this.auditDao = auditDao;
    }

    /* ---- Admin actor ke liye shortcuts ---- */

    /** Admin ne kuch kiya (poll create/update/close, admin login...). */
    public void adminAction(long adminId, String action, String entityType,
                            Long entityId, String details, String ip) {
        auditDao.insert(null, adminId, action, entityType, entityId,
                clean(details), ip);
    }

    /** Admin ka login ya login failure. */
    public void adminLogin(long adminId, boolean success, String username, String ip) {
        auditDao.insert(null, adminId,
                success ? AuditDao.ACTION_ADMIN_LOGIN
                        : AuditDao.ACTION_ADMIN_LOGIN_FAIL,
                "admin", adminId, "username=" + clean(username), ip);
    }

    /**
     * Login <b>fail</b> hua lekin admin id nahi mila (galat username) -
     * tab actor NULL hoga, warna hum kisi aur ki id laga dete.
     *
     * <p>Yeh detail alag isliye: "kisne try kiya" ka jawab nahi mil sakta
     * (asli admin tha ya nahi), lekin <b>koshish</b> ka record zaroori
     * hai - Stage 12 isi ko suspicious activity me convert karega.</p>
     */
    public void adminLoginFailed(String username, String ip) {
        auditDao.insert(null, null, AuditDao.ACTION_ADMIN_LOGIN_FAIL,
                "admin", null, "username=" + clean(username), ip);
    }

    /* ---- Normal user actor ke liye (Stage 11) ---- */

    /** Normal user ne kuch kiya. */
    public void userAction(long userId, String action, String entityType,
                           Long entityId, String details, String ip) {
        auditDao.insert(userId, null, action, entityType, entityId,
                clean(details), ip);
    }

    /**
     * FR-08: "User registration."
     *
     * <p>Yahan actor <b>pata hai</b> - account ban gaya, uski id hai.
     * Isliye actor_user_id aur entity_id dono wahi id: entry ye batati
     * hai ki <i>is</i> account ne registration ki.</p>
     */
    public void userRegistered(long userId, String ip) {
        userAction(userId, AuditDao.ACTION_USER_REGISTER, "user", userId,
                "account created", ip);
    }

    /** FR-08: "Successful ... login attempts." */
    public void userLogin(long userId, String ip) {
        userAction(userId, AuditDao.ACTION_LOGIN_SUCCESS, "user", userId,
                "login succeeded", ip);
    }

    /**
     * FR-08: "Duplicate submission attempts" jaisi cheezein chhodkar
     * yahan - logout ek <b>normal</b> event hai, fraud nahi.
     *
     * <p>CALL SE PEHLE invoke karna zaroori hai: session ka user id
     * chahiye, aur {@link com.polling.util.SessionUtil#logout} session
     * ko poori tarah destroy kar deta hai.</p>
     */
    public void userLogout(long userId, String ip) {
        userAction(userId, AuditDao.ACTION_LOGOUT, "user", userId,
                "logout", ip);
    }

    /**
     * FR-08: "Failed login attempts."
     *
     * <p><b>Actor NULL hai</b>, jaan boojh kar. Hum nahi jaante ki
     * galat password dene wala asli user tha ya koi aur - aur kisi aur
     * ki id yahan laga dena galat hoga (woh aadmi kuch kar hi nahi
     * raha tha). Sirf <i>koshish</i> ka record rakha jaata hai, aur wahi
     * Stage 12 repeated-failure detection ka input hoga.</p>
     *
     * <p>Password kabhi log me nahi jaata - sirf identifier jo user ne
     * type kiya.</p>
     */
    public void userLoginFailed(String identifier, String ip) {
        auditDao.insert(null, null, AuditDao.ACTION_LOGIN_FAILED,
                "user", null, loginFailedDetails(identifier), ip);
    }

    /**
     * LOGIN_FAILED ki details string - <b>audit aur detection dono</b>
     * isi ko banate hain.
     *
     * <p>Yeh function isliye public hai: Stage 12 ka
     * repeated-failure counter isi details ko exact-match karta hai.
     * Agar dono taraf string alag-alag banati (format, trim, truncation
     * ka farq) to count hamesha 0 aata aur kabhi flag hi nahi banta.</p>
     */
    public static String loginFailedDetails(String identifier) {
        return "identifier=" + clean(identifier);
    }

    /**
     * Pichhle N minute me is identifier par kitni failed login huiin
     * (Stage 12 repeated-failure detection ka counter).
     *
     * @param details {@link #loginFailedDetails} se bani exact string
     */
    public int countRecentFailedLogins(String details, int windowMinutes) {
        return auditDao.countByActionAndDetailsSince(
                AuditDao.ACTION_LOGIN_FAILED, details, windowMinutes);
    }

    /**
     * <b>System</b> ne kuch detect/record kiya - koi user ya admin
     * actor nahi (FR-08: "Suspicious activity detection").
     *
     * <p>Actor NULL kyun: jo bhi cheez flag hui, usne ki nahi - system
     * ne pakda. Jhoothi identity dena (jaise "jo user 403 par aaya")
     * audit ko galat banata. Details me wahi identity hai.</p>
     */
    public void systemAction(String action, String entityType, Long entityId,
                             String details, String ip) {
        auditDao.insert(null, null, action, entityType, entityId,
                clean(details), ip);
    }

    /* ---- Poll-specific helpers (Stage 7) ---- */

    public void pollCreated(long adminId, long pollId, String title, String ip) {
        adminAction(adminId, AuditDao.ACTION_POLL_CREATED, "poll", pollId,
                "title=" + title, ip);
    }

    public void pollUpdated(long adminId, long pollId, String title, String ip) {
        adminAction(adminId, AuditDao.ACTION_POLL_UPDATED, "poll", pollId,
                "title=" + title, ip);
    }

    public void pollStatusChanged(long adminId, PollStatusChange change,
                                  long pollId, String title, String ip) {
        adminAction(adminId, change.auditAction, "poll", pollId,
                "title=" + title, ip);
    }

    /** Status change ka audit action mapping (Service <-> DAO ka contract). */
    public enum PollStatusChange {
        ACTIVATED(AuditDao.ACTION_POLL_ACTIVATED),
        DEACTIVATED(AuditDao.ACTION_POLL_DEACTIVATED),
        CLOSED(AuditDao.ACTION_POLL_CLOSED);

        private final String auditAction;

        PollStatusChange(String auditAction) {
            this.auditAction = auditAction;
        }
    }

    /* ---- Response-specific helpers (Stage 8) ---- */

    /**
     * FR-08: "Response submissions" - ek successfully saved vote.
     *
     * <p>Details me <b>option_id</b> rakha hai, <b>option text nahi</b>:
     * text user input hai aur audit log admin dashboard par render hoga.
     * Id number se wahi kaam chalta hai aur XSS ka koi raasta nahi.</p>
     */
    public void responseSubmitted(long userId, long pollId, long optionId,
                                  String ip) {
        auditDao.insert(userId, null, AuditDao.ACTION_VOTE_SUBMITTED,
                "poll", pollId, "optionId=" + optionId, ip);
    }

    /**
     * Details ko ek line me cut kar deta hai.
     *
     * <p>Kyun: title user-controlled hai aur 200 tak ka ho sakta hai.
     * Audit table me 5000-char entry daalna koi faayda nahi - dashboard
     * par row toot jaati hai. Yeh <b>log flooding</b> ka chhota defence
     * bhi hai.</p>
     */
    private static String clean(String s) {
        if (s == null) {
            return null;
        }
        String oneLine = s.replaceAll("[\\r\\n]+", " ").trim();
        return oneLine.length() > 200 ? oneLine.substring(0, 200) : oneLine;
    }
}
