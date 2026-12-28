package com.polling.model;

/**
 * Ek detected anomaly - <code>suspicious_activities</code> table (FR-09).
 *
 * <h2>Audit log aur suspicious activity me kya farq hai?</h2>
 * <table border="1">
 *   <tr><th></th><th><code>audit_logs</code></th>
 *       <th><code>suspicious_activities</code></th></tr>
 *   <tr><td>Sawal</td><td>"Kya hua?"</td>
 *       <td>"Kuch ghalat lag raha hai?"</td></tr>
 *   <tr><td>Har event</td><td>Har important action ki entry</td>
 *       <td>Sirf jo <i>suspect</i> ho</td></tr>
 *   <tr><td>Resolved?</td><td>Nahi - append-only hai</td>
 *       <td>Haan - admin review karke resolve kar sakta hai</td></tr>
 * </table>
 *
 * Ek hi event dono me ja sakta hai: duplicate submission ki entry
 * <code>audit_logs</code> me bhi hai (kya hua) aur
 * <code>suspicious_activities</code> me bhi (yeh dobara hua - dekho).
 *
 * <h2>severity</h2>
 * <ul>
 *   <li><code>LOW</code> - ek baar hua, shayad galti se (jaise kisi ne
 *       galat option id bhej di)</li>
 *   <li><code>MEDIUM</code> - repeated pattern ya boundary cross</li>
 *   <li><code>HIGH</code> - kisi aur ke account ya closed poll par
 *       chhedchaad ki koshish</li>
 * </ul>
 * Stage 12 yeh decide karega ki kaunsa event kis severity ka hai aur
 * kab threshold par jaakar flag banta hai.
 */
public class SuspiciousActivity {

    public static final String TYPE_DUPLICATE_SUBMISSION = "DUPLICATE_SUBMISSION";
    public static final String TYPE_INVALID_OPTION       = "INVALID_OPTION";
    public static final String TYPE_INVALID_POLL         = "INVALID_POLL";
    public static final String TYPE_VOTE_AFTER_CLOSE     = "VOTE_AFTER_CLOSE";
    public static final String TYPE_UNAUTHORIZED_ADMIN   = "UNAUTHORIZED_ADMIN_ACCESS";
    /**
     * Recalculate kiya gaya hash stored se match nahi kiya (FR-07).
     *
     * <p>Yeh sabse serious flag hai: iska matlab hai ki <b>kisi ne row
     * badli</b> ya data corrupt ho gaya. Isliye iski severity hamesha
     * {@link #SEV_HIGH} hoti hai.</p>
     */
    public static final String TYPE_INTEGRITY_MISMATCH   = "INTEGRITY_MISMATCH";
    /**
     * Ek identifier par window ke andar N failed login (FR-09:
     * "Repeated failed login attempts").
     *
     * <p><b>Threshold tak kuch nahi hota</b> - ek-do failed login to
     * normal bhoolne wala bhi karta hai. Sirf <i>repeated</i> pattern
     * flag hota hai (PRD: "avoid automatically treating every unusual
     * activity as fraud"). Threshold/window
     * {@link com.polling.util.DetectionRules} se aate hain.</p>
     */
    public static final String TYPE_REPEATED_FAILED_LOGIN = "REPEATED_FAILED_LOGIN";

    public static final String SEV_LOW    = "LOW";
    public static final String SEV_MEDIUM = "MEDIUM";
    public static final String SEV_HIGH   = "HIGH";

    private long id;
    private Long actorUserId;
    private Long actorAdminId;
    private String activityType;
    private String description;
    private String severity = SEV_MEDIUM;
    private String ipAddress;
    private int resolved;
    private String createdAt;

    public SuspiciousActivity() {
    }

    public SuspiciousActivity(String activityType, String description,
                              String severity, String ipAddress) {
        this.activityType = activityType;
        this.description = description;
        this.severity = severity;
        this.ipAddress = ipAddress;
    }

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public Long getActorUserId() {
        return actorUserId;
    }

    public void setActorUserId(Long actorUserId) {
        this.actorUserId = actorUserId;
    }

    public Long getActorAdminId() {
        return actorAdminId;
    }

    public void setActorAdminId(Long actorAdminId) {
        this.actorAdminId = actorAdminId;
    }

    public String getActivityType() {
        return activityType;
    }

    public void setActivityType(String activityType) {
        this.activityType = activityType;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getSeverity() {
        return severity;
    }

    public void setSeverity(String severity) {
        this.severity = severity;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public void setIpAddress(String ipAddress) {
        this.ipAddress = ipAddress;
    }

    public int getResolved() {
        return resolved;
    }

    public void setResolved(int resolved) {
        this.resolved = resolved;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    @Override
    public String toString() {
        return "SuspiciousActivity{id=" + id + ", type='" + activityType
                + "', severity='" + severity + "'}";
    }
}
