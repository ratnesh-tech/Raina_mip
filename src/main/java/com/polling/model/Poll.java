package com.polling.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Poll entity - <code>polls</code> table (PRD table #3, FR-04).
 *
 * <h2>Status machine</h2>
 * <pre>
 *            activate            close
 *   DRAFT ----------&gt; ACTIVE ------------&gt; CLOSED
 *      ^                |
 *      |  deactivate    |
 *      +----------------+
 *
 *   CLOSED  = terminal. Dobara open nahi hota.
 * </pre>
 *
 * <h2>Closed kyun terminal hai?</h2>
 * Stage 8/9 "one vote per user" ka rule lagate hain. Agar closed poll
 * dobara khul jaaye to jo users pehle vote kar chuke the unka vote
 * kya hoga? Rephoning se results ka meaning badal jaata hai. PRD bhi
 * sirf <i>"Close polls"</i> kehta hai, reopen nahi - isliye terminal.
 *
 * <h2>Timestamps (FR-04 last bullet)</h2>
 * <ul>
 *   <li><code>created_at</code> - INSERT ke waqt, <b>kabhi nahi badalta</b></li>
 *   <li><code>updated_at</code> - har edit/status change par, pehli baar NULL</li>
 *   <li><code>opened_at</code>  - jab ACTIVE bana</li>
 *   <li><code>closed_at</code>  - jab CLOSED bana</li>
 * </ul>
 * Yeh alag-alag isliye hain: audit me poochha jaata hai "poll kab bana"
 * vs "kab publish hua" - ek column dono nahi bata sakta.
 */
public class Poll {

    public static final String STATUS_DRAFT  = "DRAFT";
    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_CLOSED = "CLOSED";

    private long id;
    private String title;
    private String description;
    private String status;
    private long createdBy;          // admins.id
    private String createdAt;
    private String updatedAt;
    private String openedAt;
    private String closedAt;

    /** Is poll ke options (fetch karte waqt bhara jaata hai). */
    private final List<PollOption> options = new ArrayList<>();

    public Poll() {
    }

    public Poll(String title, String description, long createdBy) {
        this.title = title;
        this.description = description;
        this.createdBy = createdBy;
        this.status = STATUS_DRAFT;
    }

    /* ---------- getters / setters ---------- */

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public long getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(long createdBy) {
        this.createdBy = createdBy;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(String updatedAt) {
        this.updatedAt = updatedAt;
    }

    public String getOpenedAt() {
        return openedAt;
    }

    public void setOpenedAt(String openedAt) {
        this.openedAt = openedAt;
    }

    public String getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(String closedAt) {
        this.closedAt = closedAt;
    }

    public List<PollOption> getOptions() {
        return options;
    }

    /* ---------- convenience ---------- */

    public boolean isDraft() {
        return STATUS_DRAFT.equals(status);
    }

    public boolean isActive() {
        return STATUS_ACTIVE.equals(status);
    }

    public boolean isClosed() {
        return STATUS_CLOSED.equals(status);
    }

    /**
     * Options abhi badal sakte hain?
     *
     * <p><b>Sirf DRAFT me.</b> Ek baar ACTIVE hone ke baad log vote kar
     * chuke hote hain. Options badalna = unke vote ka meaning badal jaana
     * (purana option gayab ho gaya to response orphan ho jaayega).</p>
     *
     * <p>Yeh sirf UI convenience nahi - Service layer bhi isi par check
     * karta hai, aur FK constraint (responses.option_id) last line of
     * defence hai.</p>
     */
    public boolean canEditOptions() {
        return isDraft();
    }

    @Override
    public String toString() {
        return "Poll{id=" + id + ", status='" + status + "', title='" + title + "'}";
    }
}
