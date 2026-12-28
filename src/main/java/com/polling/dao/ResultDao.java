package com.polling.dao;

import com.polling.util.DbConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;

/**
 * <b>DAO</b> - vote tallies for poll results (FR-10).
 *
 * <h2>Yeh DAO sirf READ karta hai</h2>
 * Results ka poora kaam SQL ke <code>GROUP BY</code> par hai - har vote
 * ko Java me padh kar count karne ki zaroorat nahi (hazaar votes par woh
 * slow aur memory-heavy hota). SQLite ko hi ginta hua chhodo:
 * <pre>
 *   SELECT option_id, COUNT(*) FROM responses
 *   WHERE poll_id = ? GROUP BY option_id
 * </pre>
 *
 * <h2>Kaunse votes count hote hain?</h2>
 * <code>responses</code> me sirf <b>valid</b> rows hain: option
 * belongs-to-poll check (Stage 8), duplicate UNIQUE constraint (Stage
 * 9), poll ACTIVE check - sab apply hone ke baad hi row banti hai.
 * Isliye "total valid responses" = isi table ka COUNT. Alag
 * "validity" flag chahiye hi nahi - galat rows kabhi banti hi nahi.
 */
public class ResultDao {

    /**
     * Har option ke kitne votes - <code>optionId -&gt; count</code>.
     *
     * <p>Options jinke 0 votes hain map me <b>nahi</b> hote - caller
     * {@link com.polling.model.Poll#getOptions()} se unhe 0 mana kar
     * render karta hai. (LEFT JOIN se bhi ho sakta tha; alag-alag
     * rakha taaki yeh query sirf counts par rahe.)</p>
     */
    public Map<Long, Integer> tallyByOption(long pollId) throws SQLException {
        final String sql = "SELECT option_id, COUNT(*) AS c "
                + "FROM responses WHERE poll_id = ? GROUP BY option_id";
        Map<Long, Integer> tally = new HashMap<>();
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, pollId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    tally.put(rs.getLong("option_id"), rs.getInt("c"));
                }
            }
        }
        return tally;
    }

    /**
     * Is poll ke kitne <b>total valid responses</b> (FR-10 second
     * bullet). Tally ke sum se alag isliye nahi - wahi value hai; yahan
     * seedha COUNT hai taaki percentage ke numerator/denominator ek hi
     * query ke bharose na rahein.
     */
    public int countResponses(long pollId) throws SQLException {
        final String sql = "SELECT COUNT(*) FROM responses WHERE poll_id = ?";
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, pollId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }
}
