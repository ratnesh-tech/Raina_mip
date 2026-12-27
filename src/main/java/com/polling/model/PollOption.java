package com.polling.model;

/**
 * One selectable answer - <code>poll_options</code> table (FR-04).
 *
 * <h2>Why a separate table?</h2>
 * Poll me "options" ek TEXT column bhi ho sakta tha (comma-separated).
 * Lekin tab:
 * <ul>
 *   <li>har option ka apna id nahi hota - responses me kya store karte?</li>
 *   <li>option ki spelling badalne se purane votes ka snapshot toot jaata</li>
 *   <li>counts nikalne ke liye string parsing karni padti</li>
 * </ul>
 * Alag table se har option ka stable <code>id</code> hai, aur
 * <code>responses.option_id</code> usi par point karta hai.
 *
 * <h2>display_order</h2>
 * SQLite me <code>ORDER BY</code> ke bina row order undefined hota hai.
 * Yeh column dikhane ka order fix rakhta hai - warna har page par options
 * alag order me aa sakte hain.
 */
public class PollOption {

    private long id;
    private long pollId;
    private String optionText;
    private int displayOrder;

    public PollOption() {
    }

    public PollOption(long pollId, String optionText, int displayOrder) {
        this.pollId = pollId;
        this.optionText = optionText;
        this.displayOrder = displayOrder;
    }

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public long getPollId() {
        return pollId;
    }

    public void setPollId(long pollId) {
        this.pollId = pollId;
    }

    public String getOptionText() {
        return optionText;
    }

    public void setOptionText(String optionText) {
        this.optionText = optionText;
    }

    public int getDisplayOrder() {
        return displayOrder;
    }

    public void setDisplayOrder(int displayOrder) {
        this.displayOrder = displayOrder;
    }

    @Override
    public String toString() {
        return "PollOption{id=" + id + ", text='" + optionText + "'}";
    }
}
