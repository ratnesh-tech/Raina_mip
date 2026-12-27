package com.polling.model;

/**
 * One vote - <code>responses</code> table (FR-05, FR-06, FR-07).
 *
 * <h2>Three things this row is responsible for</h2>
 * <ol>
 *   <li><b>FR-05</b> - ek authenticated user ka ek option chunna aur
 *       save karna</li>
 *   <li><b>FR-06</b> - <code>uq_user_poll</code> UNIQUE constraint:
 *       (user_id, poll_id) dobara nahi aa sakta. Yeh <i>database</i>
 *       par hai, Java ke bharose nahi</li>
 *   <li><b>FR-07</b> - <code>response_hash</code>: is row ke content
 *       ka SHA-256, taaki baad me pata chal sake ki kisi ne row badli</li>
 * </ol>
 *
 * <h2>vote_choice - snapshot kyun?</h2>
 * <code>option_id</code> se hum <code>poll_options.option_text</code>
 * JOIN karke bhi padh sakte the. Phir bhi <code>vote_choice</code> me
 * text <b>copy</b> kyun rakha hai? Kyunki options badal sakte hain
 * (Stage 7 me sirf DRAFT me, lekin future me aur bhi). Agar option ka
 * text badal jaaye to purane vote ka <i>meaning</i> badal jaata.
 * Snapshot se har vote apne zamane ki value yaad rakhta hai.
 *
 * <h2>integrity_ok</h2>
 * Default 1. Stage 10 verification ke baad 0 ho sakta hai agar dobara
 * calculate kiya gaya hash stored se match na kare. Yeh column isliye
 * hai ki <i>verification ka result</i> bhi store ho - sirf hash rakhne
 * se nahi chalta, kisi ko verify to karna padega.
 */
public class Response {

    private long id;
    private long userId;
    private long pollId;
    private long optionId;
    private String voteChoice;
    private String userAgent;
    private String ipAddress;
    private String responseHash;
    private int integrityOk = 1;
    private String createdAt;

    public Response() {
    }

    public Response(long userId, long pollId, long optionId, String voteChoice) {
        this.userId = userId;
        this.pollId = pollId;
        this.optionId = optionId;
        this.voteChoice = voteChoice;
    }

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public long getUserId() {
        return userId;
    }

    public void setUserId(long userId) {
        this.userId = userId;
    }

    public long getPollId() {
        return pollId;
    }

    public void setPollId(long pollId) {
        this.pollId = pollId;
    }

    public long getOptionId() {
        return optionId;
    }

    public void setOptionId(long optionId) {
        this.optionId = optionId;
    }

    public String getVoteChoice() {
        return voteChoice;
    }

    public void setVoteChoice(String voteChoice) {
        this.voteChoice = voteChoice;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public void setIpAddress(String ipAddress) {
        this.ipAddress = ipAddress;
    }

    public String getResponseHash() {
        return responseHash;
    }

    public void setResponseHash(String responseHash) {
        this.responseHash = responseHash;
    }

    public int getIntegrityOk() {
        return integrityOk;
    }

    public void setIntegrityOk(int integrityOk) {
        this.integrityOk = integrityOk;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    @Override
    public String toString() {
        return "Response{id=" + id + ", userId=" + userId + ", pollId=" + pollId
                + ", optionId=" + optionId + "}";
    }
}
