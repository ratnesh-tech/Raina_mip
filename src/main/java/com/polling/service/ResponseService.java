package com.polling.service;

import com.polling.dao.AuditDao;
import com.polling.dao.PollDao;
import com.polling.dao.ResponseDao;
import com.polling.dao.SuspiciousActivityDao;
import com.polling.model.Poll;
import com.polling.model.PollOption;
import com.polling.model.Response;
import com.polling.model.SuspiciousActivity;
import com.polling.util.HashUtil;

import java.sql.SQLException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * <b>FR-05 (Poll Participation)</b> + the rejection half of FR-06.
 *
 * <h2>Yahan ke rules, ek jagah</h2>
 * <table border="1">
 *   <tr><th>Rule</th><th>Kis bullet ka hai</th></tr>
 *   <tr><td>Poll exist karta hai?</td><td>FR-05 "validate on server"</td></tr>
 *   <tr><td>Poll ACTIVE hai?</td><td>FR-04 ka status machine</td></tr>
 *   <tr><td>Option usi poll ka hai?</td><td>FR-05 "validate the selected
 *       option on the server"</td></tr>
 *   <tr><td>User ne pehle vote kiya?</td><td>FR-06 "allow only one
 *       response per user per poll" (Java-side check)</td></tr>
 * </table>
 *
 * <h2>Check-then-insert race (FR-06 ka last bullet) - AB SOLVED</h2>
 * Yahan ka duplicate check <b>akela kaafi nahi</b> hota: do requests ek
 * saath aayein to dono ko "not voted yet" mil sakta hai. Isliye check
 * aur insert ab <b>ek hi transaction</b> me hain
 * ({@link ResponseDao#insertChecked}, <code>BEGIN IMMEDIATE</code> ke
 * saath), aur <code>uq_user_poll</code> UNIQUE constraint last line of
 * defence hai:
 * <pre>
 *   BEGIN IMMEDIATE + check + insert  -&gt;  normal path (atomic)
 *   UNIQUE constraint                -&gt;  agar kisi tarah race bach jaaye
 * </pre>
 * Stage 9 isi ko prove karta hai: parallel POSTs maarkar dikhata hai ki
 * sirf ek hi row banti hai aur koi 500 nahi aata.
 *
 * <h2>Har rejection par kya hota hai</h2>
 * <ul>
 *   <li>User ko <b>exact</b> message (HTTP status ke saath)</li>
 *   <li><code>suspicious_activities</code> me row (FR-09) - sirf tab jab
 *       woh PRD ki list me ho: invalid poll id, invalid option id,
 *       submission after closure, duplicate attempt</li>
 *   <li><code>audit_logs</code> me entry (FR-08)</li>
 * </ul>
 * DRAFT poll par vote dene ki koshish <b>suspicious nahi</b> - woh PRD
 * FR-09 ki list me hi nahi hai, aur ek user jo page refresh karta hai
 * woh galti se bhej sakta hai. Sirf "closed" hone ke baad reject
 * <i>kooshish</i> karna suspicious hai.
 */
public class ResponseService {

    private static final Logger LOG =
            Logger.getLogger(ResponseService.class.getName());

    private final PollDao pollDao;
    private final ResponseDao responseDao;
    private final AuditService auditService;
    /** Sabhi flags ek rasta - uske saath audit twin bhi (Stage 12). */
    private final SuspiciousService suspiciousService;

    public ResponseService() {
        this(new PollDao(), new ResponseDao(),
                new SuspiciousActivityDao(), new AuditService());
    }

    public ResponseService(PollDao pollDao, ResponseDao responseDao,
                           SuspiciousActivityDao suspiciousDao,
                           AuditService auditService) {
        this.pollDao = pollDao;
        this.responseDao = responseDao;
        this.auditService = auditService;
        this.suspiciousService = new SuspiciousService(suspiciousDao,
                auditService);
    }

    /* ==========================================================
     *  SUBMIT  (TC-09, TC-11, TC-12)
     * ========================================================== */

    /**
     * Ek vote save karta hai (FR-05).
     *
     * @param userId    logged-in user ka id
     * @param pollId    form se aaya poll id
     * @param optionId  form se aaya option id
     * @param userAgent browser ka User-Agent (audit ke liye)
     * @param ip        caller ka IP (audit + suspicious ke liye)
     * @return saved response (hash ke saath)
     * @throws VoteException agar koi rule toota - iska
     *         {@link VoteError} HTTP status bhi batata hai
     */
    public Response submit(long userId, long pollId, long optionId,
                           String userAgent, String ip)
            throws VoteException, SQLException {

        /* ---- 1. Poll exist karta hai? ---- */
        Poll poll = pollDao.findById(pollId);
        if (poll == null) {
            // FR-09: "Invalid poll IDs" -> suspicious row
            flag(SuspiciousActivity.TYPE_INVALID_POLL, ip,
                    "userId=" + userId + " pollId=" + pollId
                            + " (no such poll)", SuspiciousActivity.SEV_LOW,
                    userId);
            auditRejected(userId, "poll not found", pollId, ip);
            throw new VoteException(VoteError.POLL_NOT_FOUND);
        }

        /* ---- 2. Poll band to nahi? (FR-04 + TC-12) ---- */
        if (poll.isClosed()) {
            // FR-09: "Submissions after poll closure"
            flag(SuspiciousActivity.TYPE_VOTE_AFTER_CLOSE, ip,
                    "userId=" + userId + " pollId=" + pollId
                            + " closedAt=" + poll.getClosedAt(),
                    SuspiciousActivity.SEV_MEDIUM, userId);
            auditRejected(userId, "poll closed", pollId, ip);
            throw new VoteException(VoteError.POLL_CLOSED);
        }

        /* ---- 3. Poll abhi khula hai? (DRAFT par vote nahi) ---- */
        if (poll.isDraft()) {
            // FR-09 ki list me nahi -> suspicious row nahi, sirf reject
            auditRejected(userId, "poll not open", pollId, ip);
            throw new VoteException(VoteError.POLL_NOT_OPEN);
        }

        /* ---- 4. Option asli hai aur usi poll ka hai? (FR-05) ----
         *
         * Yeh check DUPLICATE se PEHLE aata hai, jaan boojh kar.
         * Agar ulta karte to ek user jo pehle vote kar chuka hai usse
         * hamesha "already voted" milta - chahe usne 99999 jaisa
         * bogus option bheja ho. FR-09 invalid option IDs ko DETECT
         * karna maangta hai, aur woh detection tab skip ho jaati.
         *
         * Rule: pehle request validate karo (kya aaya sahi hai?),
         * phir state apply karo (user already voted?). */
        PollOption option = pollDao.findOption(optionId);
        if (option == null || option.getPollId() != pollId) {
            // FR-09: "Invalid option IDs"
            flag(SuspiciousActivity.TYPE_INVALID_OPTION, ip,
                    "userId=" + userId + " pollId=" + pollId
                            + " optionId=" + optionId
                            + (option == null ? " (missing)"
                                             : " (belongs to poll "
                                               + option.getPollId() + ")"),
                    SuspiciousActivity.SEV_LOW, userId);
            auditRejected(userId, "invalid option", pollId, ip);
            throw new VoteException(VoteError.INVALID_OPTION);
        }

        /* ---- 5. Duplicate check + INSERT, EK transaction me (FR-06) ----
         *
         * Yahan alag se findByUserAndPoll() call NAHI hota - woh check
         * aur insert ab {@link ResponseDao#insertChecked} ke andar hain,
         * BEGIN IMMEDIATE ke saath. Alag-alag karne par check-then-insert
         * race ban jaati (dono "0 votes" dekh kar insert kar dete).
         *
         * Duplicate ab ek <b>normal outcome</b> hai, exception nahi -
         * isliye enum return hota hai. */
        Response response = new Response(userId, pollId, optionId,
                option.getOptionText());
        response.setUserAgent(truncate(userAgent, 200));
        response.setIpAddress(ip);
        response.setCreatedAt(HashUtil.nowUtc());
        response.setResponseHash(HashUtil.responseHash(
                userId, pollId, optionId, option.getOptionText(),
                response.getCreatedAt()));

        ResponseDao.InsertOutcome outcome = responseDao.insertChecked(response);

        if (outcome == ResponseDao.InsertOutcome.ALREADY_VOTED) {
            // FR-09 "Duplicate submission attempts" + FR-08 audit.
            // Yeh dobara hua - Stage 12 iska pattern dekhega.
            flagDuplicate(userId, pollId, ip);
            auditDuplicate(userId, pollId, ip);
            LOG.info("Duplicate vote rejected: user=" + userId + " poll="
                    + pollId);
            throw new VoteException(VoteError.ALREADY_VOTED);
        }

        /* ---- 6. Audit (FR-08: "Response submissions") ---- */
        auditService.responseSubmitted(userId, pollId, optionId, ip);

        return response;
    }

    /* =========================================================
     *  READS (poll list page, FR-05 "display active polls")
     * ========================================================= */

    /** ACTIVE polls hi dikhne chahiye voter ko (DRAFT/CLOSED nahi). */
    public java.util.List<Poll> findActivePolls() throws SQLException {
        return pollDao.findActive();
    }

    /** Is user ne kis-kis poll me vote diya (list page ke liye). */
    public java.util.Map<Long, Response> myVotes(long userId)
            throws SQLException {
        return responseDao.findVotesByUser(userId);
    }

    /* =========================================================
     *  Helpers
     * ========================================================= */

    /**
     * FR-09: suspicious_activities me row (failure par chup).
     *
     * <p>Ab seedha {@link SuspiciousService} ko deta hai - uske saath
     * <code>SUSPICIOUS_DETECTED</code> audit twin bhi jaata hai
     * (FR-08), aur fail-silent hona uski zimmedari hai.</p>
     */
    private void flag(String type, String ip, String description,
                      String severity, Long userId) {
        suspiciousService.flag(type, description, severity, ip, userId);
    }

    private void flagDuplicate(long userId, long pollId, String ip) {
        flag(SuspiciousActivity.TYPE_DUPLICATE_SUBMISSION, ip,
                "userId=" + userId + " pollId=" + pollId,
                SuspiciousActivity.SEV_MEDIUM, userId);
    }

    /** FR-08: audit_logs me rejected attempt. */
    private void auditRejected(long userId, String reason, long pollId,
                               String ip) {
        auditService.userAction(userId, AuditDao.ACTION_VOTE_REJECTED,
                "poll", pollId, reason, ip);
    }

    private void auditDuplicate(long userId, long pollId, String ip) {
        auditService.userAction(userId,
                AuditDao.ACTION_DUPLICATE_SUBMISSION,
                "poll", pollId, "duplicate submission attempt", ip);
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    /* =========================================================
     *  Error type
     * ========================================================= */

    /**
     * Vote reject hua.
     *
     * <p>Yeh <b>checked exception</b> hai - har caller ko ise handle
     * karna padega. Service HTTP jaanta nahi, isliye
     * {@link VoteError} alag rakha gaya hai: Service rule deta hai,
     * Servlet HTTP status decide karta hai.</p>
     */
    public static class VoteException extends Exception {
        private static final long serialVersionUID = 1L;
        private final VoteError error;

        public VoteException(VoteError error) {
            super(error.message);
            this.error = error;
        }

        public VoteError getError() {
            return error;
        }
    }

    /**
     * Kaunsa rule toota + user ko dikhane wala exact message + HTTP
     * status.
     *
     * <p>Messages PRD test cases ke <b>bilkul exact</b> words use karte
     * hain (TC-10, TC-12) - yeh jaan boojh hai, test inhein match karta
     * hai.</p>
     */
    public enum VoteError {
        POLL_NOT_FOUND(404, "Poll not found."),
        POLL_NOT_OPEN(409, "This poll is not open for voting."),
        POLL_CLOSED(409, "This poll is closed."),
        INVALID_OPTION(400, "Invalid option selected."),
        ALREADY_VOTED(409, "You have already voted in this poll.");

        public final int httpStatus;
        public final String message;

        VoteError(int httpStatus, String message) {
            this.httpStatus = httpStatus;
            this.message = message;
        }
    }
}
