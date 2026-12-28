package com.polling.service;

import com.polling.dao.PollDao;
import com.polling.dao.ResultDao;
import com.polling.model.Poll;
import com.polling.model.PollOption;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * <b>FR-10: Poll Results</b> (Stage 13).
 *
 * <h2>Kya karta hai</h2>
 * <ul>
 *   <li>Har option ke votes (SQL GROUP BY, {@link ResultDao})</li>
 *   <li>Total valid responses</li>
 *   <li>Percentage - 1 decimal tak, aur bar width bhi wahi value</li>
 *   <li><b>Visibility rule</b>: unpublished results sirf admin</li>
 * </ul>
 *
 * <h2>Unpublished results ka rule (FR-10 last bullet)</h2>
 * <pre>
 *   CLOSED  -> published. Koi bhi logged-in user dekh sakta hai.
 *   ACTIVE  -> voting chal rahi hai. Counts dikhana matlab voters ka
 *              decision already-visible numbers se bias karna - user
 *              ko 403, admin ko live results (use chahiye hi).
 *   DRAFT   -> publish hi nahi hua. User ko <b>404</b> (existence bhi
 *              mat batao - woh poll public list me hai hi nahi),
 *              admin ko 200.
 * </pre>
 *
 * <h2>Percentage rounding</h2>
 * <code>votes * 100.0 / total</code> ko 1 decimal par round kiya jaata
 * hai aur wahi value label DONO jagah hoti hai - text aur bar ka
 * <code>width</code>. Alag-alag round karke label "70%" aur bar "69.9%"
 * dikhana confusing hota. 10-vote sample jaise exact cases me
 * rounding dikhti hi nahi (7/10 = 70.0 -> "70%").
 *
 * <p><code>Locale.ROOT</code> isliye: kuch locales me decimal point
 * comma hota hai ("70,0%") - HTML dono jagah theek lagta hai lekin
 * test aur copy-paste ke liye period stable hai.</p>
 */
public class ResultService {

    private final PollDao pollDao;
    private final ResultDao resultDao;

    public ResultService() {
        this(new PollDao(), new ResultDao());
    }

    public ResultService(PollDao pollDao, ResultDao resultDao) {
        this.pollDao = pollDao;
        this.resultDao = resultDao;
    }

    /**
     * Results list ke liye polls.
     *
     * @param admin true = saare polls (admin live counts dekh sakta
     *              hai, draft bhi); false = sirf CLOSED (published)
     */
    public List<Poll> findVisiblePolls(boolean admin) throws SQLException {
        List<Poll> all = pollDao.findAll();
        if (admin) {
            return all;
        }
        List<Poll> closed = new ArrayList<>();
        for (Poll p : all) {
            if (p.isClosed()) {
                closed.add(p);
            }
        }
        return closed;
    }

    /**
     * Ek poll by id - detail page ke liye. Ya <code>null</code>.
     *
     * <p>Options bhi aate hain (findById internally), kyunki results
     * ke rows poll ke <code>display_order</code> me render hote hain.</p>
     */
    public Poll pollById(long id) throws SQLException {
        return pollDao.findById(id);
    }

    /**
     * FR-10: "Prevent unauthorized access to unpublished results."
     *
     * @see #findVisiblePolls(boolean) visibility rules
     */
    public boolean canView(Poll poll, boolean admin) {
        return admin || poll.isClosed();
    }

    /** Draft existence chupana hai user se (list me bhi nahi, 404 bhi). */
    public boolean hideExistence(Poll poll, boolean admin) {
        return !admin && poll.isDraft();
    }

    /**
     * Ek poll ke results - votes, total, percentages.
     *
     * <p>Options <b>poll ke order me</b> hote hain (display_order), aur
     * jinke 0 votes unhe bhi dikhata hai - "0 votes, 0%" bhi ek
     * jawab hai. Sirf winners dikhana misleading hota.</p>
     */
    public PollResult build(Poll poll) throws SQLException {
        PollResult r = new PollResult();
        r.poll = poll;
        r.total = resultDao.countResponses(poll.getId());

        Map<Long, Integer> tally = resultDao.tallyByOption(poll.getId());

        for (PollOption o : poll.getOptions()) {
            int votes = tally.getOrDefault(o.getId(), 0);
            double pct = r.total == 0 ? 0.0
                    : votes * 100.0 / r.total;
            double rounded = Math.round(pct * 10.0) / 10.0;
            r.rows.add(new Row(o.getOptionText(), votes,
                    formatPercent(rounded)));
        }
        return r;
    }

    /**
     * "70%" ya "33.3%" - ek decimal, aur poora number ho to decimal
     * nahi ("70%" hi, "70.0%" nahi - page saaf dikhta hai).
     */
    static String formatPercent(double pct) {
        String s = String.format(Locale.ROOT, "%.1f", pct);
        if (s.endsWith(".0")) {
            s = s.substring(0, s.length() - 2);
        }
        return s + "%";
    }

    /* ==========================================================
     *  Result / Row
     * ========================================================== */

    /** Ek poll ke results. */
    public static class PollResult {
        public Poll poll;
        /** Total valid responses (FR-10). */
        public int total;
        public final List<Row> rows = new ArrayList<>();

        /** Sab percentages milakar ~100 (rounding ki wajah se 99.9/100.1). */
        public boolean hasVotes() {
            return total > 0;
        }
    }

    /** Ek option ka result row. */
    public static class Row {
        public final String optionText;
        public final int votes;
        /**
         * Label <b>aur</b> bar width dono isi se bante hain
         * (<code>class="pct">70%</code> / <code>width:70%</code>) -
         * alag-alag format karke dono ko kabhi bikna nahi chahiye.
         */
        public final String percentText;

        Row(String optionText, int votes, String percentText) {
            this.optionText = optionText;
            this.votes = votes;
            this.percentText = percentText;
        }
    }
}
