package com.polling.service;

import com.polling.dao.AuditDao;
import com.polling.dao.SuspiciousActivityDao;
import com.polling.model.SuspiciousActivity;
import com.polling.util.DetectionRules;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * <b>FR-09: Suspicious Activity Detection</b> (Stage 12).
 *
 * <h2>Har flag EK jagah se guzarta hai</h2>
 * Isse pehle har service apni row khud likhti thi. Ab sab yahan aate
 * hain:
 * <pre>
 *   ResponseService   - INVALID_POLL / INVALID_OPTION /
 *                       VOTE_AFTER_CLOSE / DUPLICATE_SUBMISSION
 *   AdminFilter       - UNAUTHORIZED_ADMIN_ACCESS
 *   LoginServlet      - REPEATED_FAILED_LOGIN (threshold ke baad)
 *   IntegrityService  - INTEGRITY_MISMATCH
 * </pre>
 * Faayda: har flag ke saath <b>ek audit twin</b> bhi likha jaata hai
 * (FR-08 ki list me "Suspicious activity detection" alag item hai) -
 * aur woh koi call site bhool nahi sakta.
 *
 * <h2>Fail-silent, hamesha</h2>
 * Yeh log <b>request ko nahi rokna</b> chahta. Flag likhna nahi hua to
 * vote/403/login waise hi chalega. Isliye har public method apne aap
 * catch karta hai aur sirf log karta hai - production me yeh
 * {@code SuspiciousActivityDao} ki trade-off hai (durable queue hoti
 * to alag), project scale par theek hai.
 *
 * <h2>Configurable rules + "har unusual cheez fraud nahi"</h2>
 * {@link DetectionRules} decide karta hai ki detection on hai ya
 * nahi, aur repeated-login ka threshold kya. Philosophy PRD ki apni
 * hai: ek-do failed login ya galat option id <b>normal</b> hai -
 * threshold/flag sirf <i>pattern</i> par lagta hai. Har rejection par
 * row banana zaroori hai (audit trail), lekin "fraud" ka label sirf
 * configured rule se.
 */
public class SuspiciousService {

    private static final Logger LOG =
            Logger.getLogger(SuspiciousService.class.getName());

    private final SuspiciousActivityDao suspiciousDao;
    private final AuditService auditService;

    public SuspiciousService() {
        this(new SuspiciousActivityDao(), new AuditService());
    }

    public SuspiciousService(SuspiciousActivityDao suspiciousDao,
                            AuditService auditService) {
        this.suspiciousDao = suspiciousDao;
        this.auditService = auditService;
    }

    /* ==========================================================
     *  FLAG  (sab detectors ka ek rasta)
     * ========================================================== */

    /**
     * Ek suspicious activity record karta hai + uska audit twin.
     *
     * <p><b>Kabhi exception nahi throw karta</b> - caller ko request
     * continue karni hai chahe row likhi ya nahi.</p>
     *
     * @param type          SuspiciousActivity.TYPE_* 
     * @param description   plain text (HTML nahi), jisme actor/poll/
     *                      path jaisi details ho
     * @param severity      LOW / MEDIUM / HIGH
     * @param ip            caller ka IP
     * @param actorUserId   jiska behaviour suspect hua, ya null agar
     *                      pata nahi (jaise repeated failed login -
     *                      wahi to dikkat hai)
     * @return row id, ya -1 agar insert fail hua
     */
    public long flag(String type, String description, String severity,
                     String ip, Long actorUserId) {
        try {
            SuspiciousActivity a = new SuspiciousActivity(type,
                    truncate(description, 500), severity, ip);
            a.setActorUserId(actorUserId);

            long id = suspiciousDao.insert(a);
            if (id > 0) {
                // FR-08: "Suspicious activity detection" - audit twin.
                // Actor NULL: system ne detect kiya, kisi ne kiya nahi.
                auditService.systemAction(
                        AuditDao.ACTION_SUSPICIOUS_DETECTED,
                        "suspicious_activity", id,
                        "type=" + type + " " + description, ip);
                LOG.warning("Suspicious activity recorded: " + type + " - "
                        + description);
            }
            return id;
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Could not flag " + type, e);
            return -1;
        }
    }

    /* ==========================================================
     *  DETECTORS
     * ========================================================== */

    /**
     * FR-09: "Unauthorized administrative access attempts."
     *
     * <p>Tabhi banta hai jab <b>logged-in normal user</b> ne
     * <code>/admin/*</code> maara. Anonymous par flag <b>nahi</b>:
     * woh to seedha /admin/login par redirect hota hai aur woh
     * normal, expected behaviour hai (koi user jinhone login nahi
     * kiya). Unhe fraud kehna galat hoga.</p>
     *
     * <p>Severity MEDIUM: attempt asli hai (role galat), lekin kisi
     * ne data dekha nahi - AdminFilter ne 403 de diya tha. HIGH tab
     * hota jab kuch mil bhi jaata.</p>
     */
    public void checkUnauthorizedAdmin(long userId, String path, String ip) {
        try {
            if (!DetectionRules.get().flagUnauthorizedAdmin()) {
                return;   // rule switch off hai
            }
            flag(SuspiciousActivity.TYPE_UNAUTHORIZED_ADMIN,
                    "userId=" + userId + " path=" + path + " (403 served)",
                    SuspiciousActivity.SEV_MEDIUM, ip, userId);
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Unauthorized-admin flag failed", e);
        }
    }

    /**
     * FR-09: "Repeated failed login attempts."
     *
     * <h2>Kaise ginta hai</h2>
     * Audit log hi counter hai: pichhle N minute me
     * <code>LOGIN_FAILED</code> rows jinki details bilkul yahi ho.
     * Alag counter table nahi banani padi, aur count restart ke baad
     * bhi sahi rehta hai (state in memory nahi, DB me).
     *
     * <h2>Teen guard, jaan boojh</h2>
     * <ol>
     *   <li><b>Threshold</b> se kam par kuch nahi - ek-do miss
     *       normal hai (PRD: "avoid automatically treating every
     *       unusual activity as fraud")</li>
     *   <li><b>One flag per window per identifier</b> - warna
     *       threshold ke baad har attempt table bhar deta</li>
     *   <li><b>Rules on?</b> - master switch</li>
     * </ol>
     *
     * <p>Actor NULL: hum nahi jaante kaun try kar raha hai - wahi to
     * repeated failure ki pehchaan hai. Identifier details me hai.</p>
     *
     * <p><b>Call order:</b> pehle audit entry (userLoginFailed), phir
     * yeh - warna count me current attempt aata hi nahi aur flag ek
     * attempt late banta.</p>
     */
    public void checkRepeatedFailedLogins(String identifier, String ip) {
        try {
            DetectionRules rules = DetectionRules.get();
            if (!rules.isEnabled()) {
                return;
            }
            int window = rules.failedLoginWindowMinutes();
            String details = AuditService.loginFailedDetails(identifier);

            int failures = auditService.countRecentFailedLogins(details,
                    window);
            if (failures < rules.failedLoginThreshold()) {
                return;   // abhi tak pattern nahi, sirf galti
            }

            // Ek window me ek hi flag (flood defence).
            if (suspiciousDao.countRecentByTypeAndPrefix(
                    SuspiciousActivity.TYPE_REPEATED_FAILED_LOGIN,
                    details, window) > 0) {
                return;
            }

            flag(SuspiciousActivity.TYPE_REPEATED_FAILED_LOGIN,
                    details + " attempts=" + failures + " within " + window
                            + "m (threshold="
                            + rules.failedLoginThreshold() + ")",
                    SuspiciousActivity.SEV_HIGH, ip, null);
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Repeated-failure check failed", e);
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
