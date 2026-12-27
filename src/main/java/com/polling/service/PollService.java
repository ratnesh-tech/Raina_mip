package com.polling.service;

import com.polling.dao.PollDao;
import com.polling.model.Poll;
import com.polling.util.Validation;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>FR-04: Poll Management</b> - business rules for polls.
 *
 * <h2>Rules jo yahan hain (DAO me nahi)</h2>
 * <table border="1">
 *   <tr><th>Rule</th><th>Kyun</th></tr>
 *   <tr><td>Title/options validate</td><td>DB me NOT NULL hai, lekin
 *       "kam se kam 2 options" jaisi rule DB nahi jaanti</td></tr>
 *   <tr><td>Status transition valid hai?</td><td>CLOSED dobara open nahi
 *       hona chahiye; DRAFT ko CLOSE karne ka koi matlab nahi</td></tr>
 *   <tr><td>Options sirf DRAFT me edit</td><td>ACTIVE poll par log vote
 *       kar chuke - option badalna unke vote ka meaning badal deta</td></tr>
 *   <tr><td>Audit log likhna</td><td>FR-08 / FR-03</td></tr>
 * </table>
 *
 * <h2>Layer ka farq (dobara)</h2>
 * Servlet sirf HTTP padhta hai. DAO sirf SQL likhta hai. <b>Yahan</b>
 * faisle hote hain - isliye in rules ko ek jagah rakhna zaroori hai warna
 * har servlet me alag-alag lag jaate.
 */
public class PollService {

    private final PollDao pollDao;
    private final AuditService auditService;

    public PollService() {
        this(new PollDao(), new AuditService());
    }

    public PollService(PollDao pollDao, AuditService auditService) {
        this.pollDao = pollDao;
        this.auditService = auditService;
    }

    /* ==========================================================
     *  CREATE  (TC-06)
     * ========================================================== */

    /**
     * Naya DRAFT poll banata hai.
     *
     * @param title    poll ka title
     * @param description optional description (null chalega)
     * @param optionTexts kam se kam 2 options, order me
     * @param adminId  kaun banaya (<code>polls.created_by</code>)
     * @param ip       audit ke liye
     * @return saved poll (id + timestamps ke saath)
     * @throws PollServiceException agar validation fail ho - message
     *         user ko dikhane layak hai
     */
    public Poll create(String title, String description, List<String> optionTexts,
                       long adminId, String ip)
            throws PollServiceException, SQLException {

        List<String> errors = Validation.poll(title, description, optionTexts);
        if (!errors.isEmpty()) {
            throw new PollServiceException(errors);
        }

        // Options: blank rows hata do (user ne 5 me se 2 hi bhare)
        List<String> clean = cleanOptions(optionTexts);

        Poll poll = new Poll(trim(title), trimOrNull(description), adminId);
        Poll saved = pollDao.insertWithOptions(poll, clean);

        auditService.pollCreated(adminId, saved.getId(), saved.getTitle(), ip);
        return saved;
    }

    /* ==========================================================
     *  UPDATE  (TC-07)
     * ========================================================== */

    /**
     * Title / description / options update karta hai.
     *
     * <p>Status ke hisaab se kitna edit allowed hai:</p>
     * <ul>
     *   <li><b>DRAFT</b> → title, description aur options - sab</li>
     *   <li><b>ACTIVE</b> → sirf title aur description (options frozen,
     *       warna votes ka meaning badal jaata)</li>
     *   <li><b>CLOSED</b> → kuch nahi (terminal state)</li>
     * </ul>
     *
     * @throws PollServiceException agar rule toota ya poll nahi mila
     */
    public Poll update(long pollId, String title, String description,
                       List<String> optionTexts, long adminId, String ip)
            throws PollServiceException, SQLException {

        Poll poll = require(pollId);

        if (poll.isClosed()) {
            throw new PollServiceException(
                    "This poll is closed and can no longer be edited.");
        }

        List<String> errors = Validation.poll(title, description, optionTexts);
        if (!errors.isEmpty()) {
            throw new PollServiceException(errors);
        }

        pollDao.updateDetails(pollId, trim(title), trimOrNull(description));

        if (poll.canEditOptions()) {
            pollDao.replaceOptions(pollId, cleanOptions(optionTexts));
        }
        // ACTIVE ho to options ko chhod dete hain - upar comment me kyun.

        auditService.pollUpdated(adminId, pollId, trim(title), ip);
        return require(pollId);
    }

    /* ==========================================================
     *  STATUS CHANGES  (TC-08)
     * ========================================================== */

    /** DRAFT → ACTIVE. Poll public vote ke liye khulta hai. */
    public Poll activate(long pollId, long adminId, String ip)
            throws PollServiceException, SQLException {

        Poll poll = require(pollId);
        if (poll.isActive()) {
            throw new PollServiceException("This poll is already active.");
        }
        if (poll.isClosed()) {
            throw new PollServiceException(
                    "A closed poll cannot be re-opened.");
        }
        // DRAFT -> ACTIVE; opened_at = abhi (voting kab se shuru hua)
        pollDao.updateStatus(pollId, Poll.STATUS_ACTIVE, "opened_at", true);
        auditService.pollStatusChanged(adminId,
                AuditService.PollStatusChange.ACTIVATED,
                pollId, poll.getTitle(), ip);
        return require(pollId);
    }

    /** ACTIVE → DRAFT. Votes accept karna band, par data safe. */
    public Poll deactivate(long pollId, long adminId, String ip)
            throws PollServiceException, SQLException {

        Poll poll = require(pollId);
        if (!poll.isActive()) {
            throw new PollServiceException("Only an active poll can be deactivated.");
        }
        // opened_at = NULL - dobara activate hone par fresh timestamp aayega
        pollDao.updateStatus(pollId, Poll.STATUS_DRAFT, "opened_at", false);
        auditService.pollStatusChanged(adminId,
                AuditService.PollStatusChange.DEACTIVATED,
                pollId, poll.getTitle(), ip);
        return require(pollId);
    }

    /**
     * DRAFT/ACTIVE → CLOSED. <b>Terminal.</b>
     *
     * <p>Yahi wo point hai jahan se Stage 8 "prevent responses after a
     * poll closes" (FR-04) enforce karega - vote service hamesha
     * <code>poll.isClosed()</code> check karega.</p>
     */
    public Poll close(long pollId, long adminId, String ip)
            throws PollServiceException, SQLException {

        Poll poll = require(pollId);
        if (poll.isClosed()) {
            throw new PollServiceException("This poll is already closed.");
        }
        // closed_at = abhi; iske baad CLOSED terminal hai
        pollDao.updateStatus(pollId, Poll.STATUS_CLOSED, "closed_at", true);
        auditService.pollStatusChanged(adminId,
                AuditService.PollStatusChange.CLOSED,
                pollId, poll.getTitle(), ip);
        return require(pollId);
    }

    /* ==========================================================
     *  helpers
     * ========================================================== */

    /** Poll dhundhta hai; na mile to user-facing error. */
    private Poll require(long pollId) throws PollServiceException, SQLException {
        Poll poll = pollDao.findById(pollId);
        if (poll == null) {
            throw new PollServiceException("Poll not found.");
        }
        return poll;
    }

    /** Public read - admin list. */
    public List<Poll> findAll() throws SQLException {
        return pollDao.findAll();
    }

    public Poll findById(long pollId) throws SQLException {
        return pollDao.findById(pollId);
    }

    /** Blank options hatao + trim. */
    private static List<String> cleanOptions(List<String> optionTexts) {
        List<String> clean = new ArrayList<>();
        if (optionTexts == null) {
            return clean;
        }
        for (String o : optionTexts) {
            if (o != null && !o.isBlank()) {
                clean.add(o.trim());
            }
        }
        return clean;
    }

    private static String trim(String s) {
        return s == null ? null : s.trim();
    }

    private static String trimOrNull(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        return s.trim();
    }

    /* ==========================================================
     *  Error type - user ko dikhane wala message carry karta hai
     * ========================================================== */

    /**
     * Business rule fail.
     *
     * <p>Kyun custom exception? Kyunki "user ko dikhana hai" aur
     * "programmer ko dikhana hai" alag cheezein hain. Isme hum structured
     * error list le jaate hain, Servlet use HTML me badal deta hai - aur
     * SQL/stack trace kabhi browser tak nahi pahunchti.</p>
     */
    public static class PollServiceException extends Exception {
        private static final long serialVersionUID = 1L;
        private final transient List<String> errors;

        public PollServiceException(String message) {
            this(List.of(message));
        }

        public PollServiceException(List<String> errors) {
            super(String.join(" ", errors));
            this.errors = errors;
        }

        public List<String> getErrors() {
            return errors;
        }
    }
}
