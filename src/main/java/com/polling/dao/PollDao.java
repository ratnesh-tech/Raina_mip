package com.polling.dao;

import com.polling.model.Poll;
import com.polling.model.PollOption;
import com.polling.util.DbConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>DAO Layer</b> - <code>polls</code> + <code>poll_options</code> (FR-04).
 *
 * <h2>Transaction yahan kyun hai</h2>
 * Ek poll banate waqt <b>do</b> INSERT hote hain: poll header aur uske
 * options. Agar beech me doosra fail jaaye to aadha poll reh jaata -
 * header bina options, ya options bina header. Isliye:
 * <pre>
 *   conn.setAutoCommit(false);   // shuru
 *   INSERT polls;
 *   INSERT poll_options ... ;
 *   conn.commit();               // sab ek saath ya koi nahi
 *   // exception par conn.rollback();
 * </pre>
 * Yehi "atomicity" hai. Har INSERT apna connection kholne wala pattern
 * yahan chalega nahi.
 *
 * <h2>Why PreparedStatement</h2>
 * Title/description user input hai. String concatenation se SQL injection
 * - isliye hamesha <code>?</code> placeholders.
 */
public class PollDao {

    /* ==========================================================
     *  CREATE  (TC-06)
     * ========================================================== */

    /**
     * Naya poll + uske options, ek transaction me.
     *
     * @param poll       header (title, description, createdBy)
     * @param optionTexts order ke hisaab se option strings
     * @return saved poll (id + createdAt populated)
     */
    public Poll insertWithOptions(Poll poll, List<String> optionTexts)
            throws SQLException {

        final String pollSql = "INSERT INTO polls (title, description, status, created_by) "
                             + "VALUES (?, ?, ?, ?)";
        final String optSql  = "INSERT INTO poll_options (poll_id, option_text, display_order) "
                             + "VALUES (?, ?, ?)";

        try (Connection conn = DbConnection.get()) {
            conn.setAutoCommit(false);
            try {
                long pollId;
                try (PreparedStatement ps = conn.prepareStatement(pollSql,
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, poll.getTitle());
                    ps.setString(2, poll.getDescription());
                    ps.setString(3, poll.getStatus());
                    ps.setLong(4, poll.getCreatedBy());
                    ps.executeUpdate();

                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new SQLException("No generated key for poll");
                        }
                        pollId = keys.getLong(1);
                    }
                }
                poll.setId(pollId);

                try (PreparedStatement ps = conn.prepareStatement(optSql)) {
                    int order = 0;
                    for (String text : optionTexts) {
                        ps.setLong(1, pollId);
                        ps.setString(2, text);
                        ps.setInt(3, order++);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }

                conn.commit();
            } catch (SQLException e) {
                conn.rollback();          // aadha poll mat rehne do
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }

        // created_at DB ke DEFAULT se aata hai - padh kar wapas set karte hain
        return findById(poll.getId());
    }

    /* ==========================================================
     *  READ
     * ========================================================== */

    /**
     * Poll + uske saare options (display_order se).
     *
     * @return poll ya <code>null</code>
     */
    public Poll findById(long id) throws SQLException {
        final String sql = "SELECT id, title, description, status, created_by, "
                         + "created_at, updated_at, opened_at, closed_at "
                         + "FROM polls WHERE id = ?";
        Poll poll = queryOne(sql, id);
        if (poll != null) {
            poll.getOptions().addAll(findOptions(id));
        }
        return poll;
    }

    /**
     * Sab polls (naye pehle) + options - admin list ke liye.
     *
     * <p><b>N+1 problem yahan jaan boojh hai nahi:</b> har poll ke options
     * alag query se aate hain. Polls ki sankhya admin ke control me hai
     * (dus-kuch), isliye yeh theek hai. Hazaaron polls hone par
     * <code>IN (...)</code> ya JOIN me badalna chahiye.</p>
     */
    public List<Poll> findAll() throws SQLException {
        final String sql = "SELECT id, title, description, status, created_by, "
                         + "created_at, updated_at, opened_at, closed_at "
                         + "FROM polls ORDER BY id DESC";
        List<Poll> list = new ArrayList<>();
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(map(rs));
            }
        }
        for (Poll p : list) {
            p.getOptions().addAll(findOptions(p.getId()));
        }
        return list;
    }

    /**
     * Ek option apne id se (vote validation ke liye, FR-05).
     *
     * <p><b>Isko pollId se compare karna mat bhoolna.</b> Option ka id
     * akela kuch nahi batata - kisi aur poll ka bhi option ho sakta hai.
     * Isliye {@link com.polling.service.ResponseService} hamesha
     * <code>option.getPollId() == pollId</code> check karta hai. Warna
     * user poll A ke page se poll B ka option vote kar sakta.</p>
     */
    public PollOption findOption(long optionId) throws SQLException {
        final String sql = "SELECT id, poll_id, option_text, display_order "
                         + "FROM poll_options WHERE id = ?";
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, optionId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                PollOption o = new PollOption();
                o.setId(rs.getLong("id"));
                o.setPollId(rs.getLong("poll_id"));
                o.setOptionText(rs.getString("option_text"));
                o.setDisplayOrder(rs.getInt("display_order"));
                return o;
            }
        }
    }

    /**
     * Sirf ACTIVE polls + options (voter ke liye, FR-05 "display active
     * polls").
     *
     * <p>DRAFT dikhana theek nahi: woh publish nahi hua. CLOSED dikhana
     * bhi nahi: unpar vote nahi ho sakta, aur results Stage 13 ka kaam
     * hai - beech me half-closed polls dikhakar sirf confusion hoga.</p>
     */
    public List<Poll> findActive() throws SQLException {
        final String sql = "SELECT id, title, description, status, created_by, "
                         + "created_at, updated_at, opened_at, closed_at "
                         + "FROM polls WHERE status = 'ACTIVE' "
                         + "ORDER BY opened_at DESC, id DESC";
        List<Poll> list = new ArrayList<>();
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(map(rs));
            }
        }
        for (Poll p : list) {
            p.getOptions().addAll(findOptions(p.getId()));
        }
        return list;
    }

    private List<PollOption> findOptions(long pollId) throws SQLException {
        final String sql = "SELECT id, poll_id, option_text, display_order "
                         + "FROM poll_options WHERE poll_id = ? "
                         + "ORDER BY display_order, id";
        List<PollOption> options = new ArrayList<>();
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, pollId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PollOption o = new PollOption();
                    o.setId(rs.getLong("id"));
                    o.setPollId(rs.getLong("poll_id"));
                    o.setOptionText(rs.getString("option_text"));
                    o.setDisplayOrder(rs.getInt("display_order"));
                    options.add(o);
                }
            }
        }
        return options;
    }

    /* ==========================================================
     *  UPDATE  (TC-07)
     * ========================================================== */

    /**
     * Title / description badalta hai aur <code>updated_at</code> set
     * karta hai.
     *
     * <p><code>created_at</code> isme <b>hota hi nahi</b> - isliye woh
     * kabhi change nahi ho sakta. Yeh ek aur karan hai ki TC-07 ka
     * "created_at unchanged" assertion hamesha pass hoga.</p>
     */
    public void updateDetails(long id, String title, String description)
            throws SQLException {
        final String sql = "UPDATE polls SET title = ?, description = ?, "
                         + "updated_at = datetime('now') WHERE id = ?";
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, title);
            ps.setString(2, description);
            ps.setLong(3, id);
            ps.executeUpdate();
        }
    }

    /**
     * Options replace karta hai (sirf DRAFT poll par - Service guard
     * lagata hai, yahan bhi check kar lete hain).
     *
     * <p>Purane options delete + naye insert, ek transaction me. Agar koi
     * option <code>responses</code> se juda ho to DELETE fail hoga
     * (foreign_keys = ON) - yeh last line of defence hai ki koi vote
     * orphan na ho jaaye.</p>
     */
    public void replaceOptions(long pollId, List<String> optionTexts)
            throws SQLException {
        final String delSql = "DELETE FROM poll_options WHERE poll_id = ?";
        final String insSql = "INSERT INTO poll_options (poll_id, option_text, display_order) "
                            + "VALUES (?, ?, ?)";

        try (Connection conn = DbConnection.get()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(delSql)) {
                    ps.setLong(1, pollId);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = conn.prepareStatement(insSql)) {
                    int order = 0;
                    for (String text : optionTexts) {
                        ps.setLong(1, pollId);
                        ps.setString(2, text);
                        ps.setInt(3, order++);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    /** Har update ke baad updated_at refresh (TC-07). */
    public void touch(long id) throws SQLException {
        final String sql = "UPDATE polls SET updated_at = datetime('now') WHERE id = ?";
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            ps.executeUpdate();
        }
    }

    /* ==========================================================
     *  STATUS CHANGES  (TC-08)
     * ========================================================== */

    /**
     * Status badalta hai + relevant timestamp set karta hai.
     *
     * @param newStatus       {@link Poll#STATUS_DRAFT} / ACTIVE / CLOSED
     * @param timestampColumn <code>opened_at</code>, <code>closed_at</code>,
     *                        ya <code>null</code> agar koi timestamp nahi
     * @param setNow          true = <code>datetime('now')</code> likho,
     *                        false = column ko <code>NULL</code> karo
     *
     * <p><b>Why not a timestamp String parameter?</b> Yahan teen cases
     * hain: <i>abhi ka time</i>, <i>NULL</i> (deactivate par opened_at
     * saaf) aur kuch aur. Agar hum String dete to <code>datetime('now')</code>
     * ka SQL literal Java ke paas rakhna padta ya phir NULL ka matlab
     * "abhi ka time" ho jaata - bilkul wahi bug jo pehle tha. Boolean se
     * intent saaf rehta hai.</p>
     */
    public void updateStatus(long id, String newStatus,
                             String timestampColumn, boolean setNow)
            throws SQLException {

        // Column name code se aa raha hai (user input NAHI), isliye
        // PreparedStatement ke placeholder se set nahi ho sakta - aur
        // hum ise whitelist se validate kar rahe hain.
        if (timestampColumn != null
                && !"opened_at".equals(timestampColumn)
                && !"closed_at".equals(timestampColumn)) {
            throw new IllegalArgumentException("Illegal timestamp column: " + timestampColumn);
        }

        final String now = "datetime('now')";
        final String ts = setNow ? now : "NULL";

        String sql;
        if (timestampColumn == null) {
            sql = "UPDATE polls SET status = ?, updated_at = " + now + " WHERE id = ?";
        } else {
            sql = "UPDATE polls SET status = ?, " + timestampColumn + " = " + ts
                + ", updated_at = " + now + " WHERE id = ?";
        }

        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, newStatus);
            ps.setLong(2, id);
            ps.executeUpdate();
        }
    }

    /* ==========================================================
     *  helpers
     * ========================================================== */

    private Poll queryOne(String sql, long id) throws SQLException {
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        }
    }

    private Poll map(ResultSet rs) throws SQLException {
        Poll p = new Poll();
        p.setId(rs.getLong("id"));
        p.setTitle(rs.getString("title"));
        p.setDescription(rs.getString("description"));
        p.setStatus(rs.getString("status"));
        p.setCreatedBy(rs.getLong("created_by"));
        p.setCreatedAt(rs.getString("created_at"));
        p.setUpdatedAt(rs.getString("updated_at"));
        p.setOpenedAt(rs.getString("opened_at"));
        p.setClosedAt(rs.getString("closed_at"));
        return p;
    }
}
