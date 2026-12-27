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
 * <h2>Stage 11 me kya badlega</h2>
 * Abhi keval <b>admin</b> activities jaati hain (poll + admin login) -
 * yahi FR-03 ki demand hai. Stage 11 me user-side events
 * (<code>USER_REGISTER</code>, <code>LOGIN_SUCCESS</code>,
 * <code>LOGOUT</code>, <code>VOTE_SUBMITTED</code>) bhi isise honge,
 * aur admin dashboard par audit log ki <b>list</b> banegi.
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

    /* ---- Normal user actor ke liye (Stage 11 me use hoga) ---- */

    /** Normal user ne kuch kiya. */
    public void userAction(long userId, String action, String entityType,
                           Long entityId, String details, String ip) {
        auditDao.insert(userId, null, action, entityType, entityId,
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
        auditDao.insert(userId, null, AuditDao.ACTION_RESPONSE_SUBMITTED,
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
