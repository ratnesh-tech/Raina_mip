package com.polling.service;

import com.polling.dao.AuditDao;
import com.polling.dao.ResponseDao;
import com.polling.dao.SuspiciousActivityDao;
import com.polling.model.Response;
import com.polling.model.SuspiciousActivity;
import com.polling.util.DbConnection;
import com.polling.util.HashUtil;

import java.sql.SQLException;
import java.util.List;
import java.util.logging.Logger;

/**
 * <b>FR-07: SHA-256 Integrity Verification</b> (Stage 10).
 *
 * <h2>Yeh Stage 8 ke hash ka "doosra pahlu" hai</h2>
 * Stage 8 me humne har vote ka SHA-256 <i>store</i> kiya. Sirf hash
 * rakhne se kuch nahi hota - kisi ko to <b>dobara calculate</b> karke
 * compare karna padega. Yeh woh "koi" hai.
 *
 * <pre>
 *   Stage 8 (write):   hash = SHA-256(userId|pollId|optionId|choice|createdAt)
 *                      store (row, hash)
 *   Stage 10 (verify): hash' = SHA-256(same fields, row se padh kar)
 *                      hash' == stored ?  integrity_ok = 1 : 0
 * </pre>
 *
 * <h2>Dono taraf EK hi function kyun</h2>
 * Agar write aur verify alag-alag code likhte to har jagah false
 * mismatch aata (format, separator, timestamp style ka farq). Isliye
 * dono taraf {@link HashUtil#responseHash} use hota hai - aur isi liye
 * <code>created_at</code> Java se set hota hai, SQLite ke DEFAULT se
 * nahi (warna verify ke waqt woh value hoti hi nahi).
 *
 * <h2>Hash ko KABHI overwrite mat karo</h2>
 * Yeh sabse important line hai. Verification ke baad agar hum
 * <code>response_hash</code> ko naye calculate kiye value se badal
 * dein, to tampering <b>kabhi pakdi na jaaye</b>: detector khud
 * evidence mita deta. Isliye {@link ResponseDao#updateIntegrityOk}
 * sirf <code>integrity_ok</code> badalta hai, hash nahi.
 *
 * <h2>SHA-256 = integrity, ENCRYPTION NAHI (PRD Section 7)</h2>
 * <ul>
 *   <li>Hash se original vote wapas nahi nikalta - isliye chhupata nahi</li>
 *   <li>Lekin hash <b>database me hi</b> rehta hai. Agar attacker ko
 *       DB write access mil jaaye to woh row <i>aur</i> uska hash dono
 *       badal sakta hai - tab verification pass ho jaayegi</li>
 *   <li>Isliye PRD maangta hai: hash ko <b>audit controls</b> se
 *       protect karo. Tamper karne par row to badalti hi hai, woh
 *       <code>suspicious_activities</code> me HIGH flag + audit log ki
 *       entry bhi chhodta hai - dono alag jagah hain</li>
 *   <li>Is limitation ko chup nahi kiya jaata - yeh PRD ka hissa hai</li>
 * </ul>
 */
public class IntegrityService {

    private static final Logger LOG =
            Logger.getLogger(IntegrityService.class.getName());

    /** Har mismatch ki detail me dikhane ke liye hash ka chhota hissa. */
    private static final int HASH_PREVIEW = 12;

    private final ResponseDao responseDao;
    private final AuditDao auditDao;
    private final AuditService auditService;
    /** Flag ka ek hi rasta + uska SUSPICIOUS_DETECTED audit twin. */
    private final SuspiciousService suspiciousService;

    public IntegrityService() {
        this(new ResponseDao(), new SuspiciousActivityDao(),
                new AuditDao(), new AuditService());
    }

    public IntegrityService(ResponseDao responseDao,
                            SuspiciousActivityDao suspiciousDao,
                            AuditDao auditDao, AuditService auditService) {
        this.responseDao = responseDao;
        this.auditDao = auditDao;
        this.auditService = auditService;
        this.suspiciousService = new SuspiciousService(suspiciousDao,
                auditService);
    }

    /* ==========================================================
     *  VERIFY  (FR-07 steps 3-5, TC-13 / TC-14)
     * ========================================================== */

    /**
     * Har stored response ka hash dobara calculate karke stored se
     * compare karta hai, aur result update karta hai.
     *
     * @param adminId verification chalane wala admin (audit ke liye)
     * @param ip      uska IP
     * @return kitna hua - dashboard isi ko dikhata hai
     * @throws SQLException agar read/write fail hua (poora run nahi
     *         chupchaap aadha chhodega)
     */
    public Result verifyAll(long adminId, String ip) throws SQLException {

        List<Response> all = responseDao.findAll();
        Result result = new Result();
        result.total = all.size();

        StringBuilder badIds = new StringBuilder();

        for (Response r : all) {
            String calculated = HashUtil.responseHash(
                    r.getUserId(), r.getPollId(), r.getOptionId(),
                    r.getVoteChoice(), r.getCreatedAt());

            // Stored hash se compare - yahi FR-07 step 4.
            if (calculated.equals(r.getResponseHash())) {
                result.verified++;
                if (r.getIntegrityOk() != 1) {
                    // Pehle fail hua tha, ab theek hai (test ne repair
                    // kiya) - wapas 1 karo.
                    responseDao.updateIntegrityOk(r.getId(), 1);
                }
            } else {
                result.failed++;
                if (r.getIntegrityOk() != 0) {
                    // Pehli baar pakda gaya - yahi "newly flagged".
                    responseDao.updateIntegrityOk(r.getId(), 0);
                    result.newlyFlagged++;
                    flagMismatch(r, calculated, ip);
                    if (badIds.length() > 0) {
                        badIds.append(',');
                    }
                    badIds.append(r.getId());
                }
            }
        }

        /* FR-08: "Integrity verification" hamesha audit me jaata hai -
         * chahe pass ho ya fail. Agar kabhi kisi ko pata chale ki
         * verification kabhi hui hi nahi, to woh bhi ek finding hai. */
        auditService.adminAction(adminId, AuditDao.ACTION_INTEGRITY_VERIFIED,
                "response", null, result.summary(), ip);

        if (result.failed > 0) {
            // Alag action, taaki "kab check kiya" aur "kya bigda" ko
            // alag-alag filter kiya ja sake.
            auditService.adminAction(adminId, AuditDao.ACTION_INTEGRITY_FAILED,
                    "response", null,
                    "failedResponseIds=" + badIds, ip);
            LOG.warning("Integrity check FAILED: " + result.failed + " of "
                    + result.total + " responses -> ids " + badIds);
        } else {
            LOG.info("Integrity check OK: " + result.total + " responses");
        }

        return result;
    }

    /**
     * FR-09: tampered row ke liye HIGH severity flag.
     *
     * <p><b>Actor koi nahi hai</b> - hum nahi jaante kisne row badli
     * (yahi to dikkat hai). Isliye actor_user_id / actor_admin_id
     * <code>null</code> rehte hain, aur description me likha hota hai ki
     * yeh <i>verification</i> ne pakda. Jhoothi identity dena - jaise
     * "actor = the admin who clicked verify" - galat hota: usne row
     * badli nahi, sirf detect ki.</p>
     */
    private void flagMismatch(Response r, String calculated, String ip) {
        // SuspiciousService ke through: fail-silent + kaam ka
        // SUSPICIOUS_DETECTED audit twin (FR-08) dono milte hain, aur
        // har call site ko yaad nahi rakhna padta ki kya karna hai.
        suspiciousService.flag(SuspiciousActivity.TYPE_INTEGRITY_MISMATCH,
                "responseId=" + r.getId()
                        + " pollId=" + r.getPollId()
                        + " userId=" + r.getUserId()
                        + " stored=" + preview(r.getResponseHash())
                        + " calculated=" + preview(calculated)
                        + " (detected by integrity verification)",
                SuspiciousActivity.SEV_HIGH, ip, null);
    }

    private static String preview(String hash) {
        if (hash == null) {
            return "<null>";
        }
        return hash.length() <= HASH_PREVIEW
                ? hash
                : hash.substring(0, HASH_PREVIEW) + "...";
    }

    /* ==========================================================
     *  STATUS  (dashboard, FR-07 step 6)
     * ========================================================== */

    /**
     * Dashboard ke liye current state - bina dobara verify kiye.
     *
     * <p>Yeh <code>integrity_ok</code> columns par based hai, jo
     * pichhli verification ne likhe the. "Abhi turant calculate karke
     * dikhao" nahi - dashboard har refresh par 1000 rows hash na kare.</p>
     */
    public Status status() throws SQLException {
        Status s = new Status();
        s.total = 0;
        s.verified = 0;
        s.failed = 0;

        final String sql = "SELECT COUNT(*), "
                + "COALESCE(SUM(CASE WHEN integrity_ok = 1 THEN 1 ELSE 0 END),0), "
                + "COALESCE(SUM(CASE WHEN integrity_ok = 0 THEN 1 ELSE 0 END),0) "
                + "FROM responses";
        try (var conn = DbConnection.get();
             var ps = conn.prepareStatement(sql);
             var rs = ps.executeQuery()) {
            if (rs.next()) {
                s.total = rs.getInt(1);
                s.verified = rs.getInt(2);
                s.failed = rs.getInt(3);
            }
        }
        s.lastVerifiedAt = auditDao.findLastCreatedAtByAction(
                AuditDao.ACTION_INTEGRITY_VERIFIED);
        return s;
    }

    /* ==========================================================
     *  Result / Status
     * ========================================================== */

    /**
     * Ek verification run ka outcome.
     *
     * <p>TC-13 ka expected message {@link #summary()} se aata hai -
     * wahan exact wording maangi gayi hai, isliye wahi yahan likhi hai
     * (aur test uske ASCII hisse ko match karta hai).</p>
     */
    public static class Result {
        public int total;
        public int verified;
        public int failed;
        /** Kitni rows pehli baar fail hui (naye suspicious flags). */
        public int newlyFlagged;

        public boolean isClean() {
            return failed == 0;
        }

        /** TC-13 / TC-14 ke exact status lines. */
        public String summary() {
            if (isClean()) {
                return "All " + total
                        + " responses verified \u2014 no tampering detected.";
            }
            return "Verification FAILED \u2014 " + failed + " of " + total
                    + " responses were modified or corrupted.";
        }
    }

    /** Dashboard ka snapshot (bina naye verification ke). */
    public static class Status {
        public int total;
        public int verified;
        public int failed;
        /** "yyyy-MM-dd HH:mm:ss" ya null agar aaj tak verify nahi hua. */
        public String lastVerifiedAt;

        /** Kabhi verify nahi hua - bata dena zaroori hai. */
        public boolean isNeverRun() {
            return lastVerifiedAt == null;
        }
    }
}
