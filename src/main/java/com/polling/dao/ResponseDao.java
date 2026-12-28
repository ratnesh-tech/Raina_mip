package com.polling.dao;

import com.polling.model.Response;
import com.polling.util.DbConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>DAO</b> - <code>responses</code> table (FR-05 / FR-06).
 *
 * <h2>Yahan ka sabse important hissa: UNIQUE constraint</h2>
 * Schema me yeh hai:
 * <pre>CONSTRAINT uq_user_poll UNIQUE (user_id, poll_id)</pre>
 * Yeh <b>database-level</b> guard hai. Java ka "pehle check karo, phir
 * insert karo" (check-then-insert) <b>race condition</b> se bacha nahi
 * sakta:
 * <pre>
 *   Thread A: SELECT ... -&gt; "already voted = false"
 *   Thread B: SELECT ... -&gt; "already voted = false"     (A abhi insert
 *   Thread A: INSERT ...                                  nahi kar paaya)
 *   Thread B: INSERT ...   &lt;-- doosra vote!
 * </pre>
 * Dono ko "false" mila kyunki A ne insert <i>kiya hi nahi tha</i> jab B
 * ne check kiya. UNIQUE constraint aakhir me B ka INSERT fail kara
 * deta hai. Isliye Service layer ka Java check <b>acchi error message</b>
 * ke liye hai, aur last line of defence <b>hamesha DB</b> hai.
 * (Stage 9 isi race ko handle karega.)
 *
 * <h2>created_at Java se</h2>
 * {@link com.polling.util.HashUtil#responseHash} ko timestamp chahiye
 * hash banane ke liye, aur INSERT se pehle SQLite ka DEFAULT pata nahi
 * hota. Isliye value Java se aati hai - aur wahi format jo SQLite
 * <code>datetime('now')</code> deta hai.
 */
public class ResponseDao {

    /**
     * Kya hua - insert ho gaya ya pehle se vote tha.
     *
     * <p>Yeh <b>do</b> alag cheezein batata hai jo exception se alag
     * hoti hain: "already voted" <i>error</i> nahi hai, woh ek
     * <b>expected business outcome</b> hai (TC-10 isi ko maangta hai).
     * Exception ka matlab hoga "kuch toota" - aur woh alag handle
     * hona chahiye.</p>
     */
    public enum InsertOutcome {
        /** Naya vote save ho gaya. */
        INSERTED,
        /** (user_id, poll_id) pehle se maujood tha - koi nayi row nahi. */
        ALREADY_VOTED
    }

    /**
     * Check + INSERT <b>ek atomic statement</b> me (FR-06 ka last bullet:
     * "Handle simultaneous submission attempts safely using database
     * transactions").
     *
     * <h2>Pehle galat rasta try kiya - aur yahan seekhne layak hai</h2>
     * Shuru me yeh method aisa tha:
     * <pre>
     *   conn.setAutoCommit(false);
     *   st.execute("BEGIN IMMEDIATE");   // write lock le lo
     *   ... SELECT ... INSERT ...
     *   conn.commit();
     * </pre>
     * Yeh <b>500 de raha tha</b>:
     * <pre>
     *   SQLITE_ERROR: cannot start a transaction within a transaction
     * </pre>
     * Kyunki sqlite-jdbc ka <code>setAutoCommit(false)</code> <i>khud</i>
     * ek <code>BEGIN</code> bhej deta hai. Humne uske upar doosra BEGIN
     * likh diya. <b>Lesson:</b> JDBC driver transaction ka control apne
     * paas rakhti hai - manually BEGIN/COMMIT likhna uske saath takraata
     * hai.
     *
     * <h2>Ab kya hai: ek hi statement, jo SQLite khud transaction banata</h2>
     * <pre>
     * INSERT INTO responses (...)
     * SELECT ?, ?, ?, ?, ?, ?, ?, ?, ?
     * WHERE NOT EXISTS (SELECT 1 FROM responses
     *                   WHERE user_id = ? AND poll_id = ?)
     * </pre>
     * Ek statement = ek implicit write transaction = <b>na koi gap, na
     * koi lock upgrade problem</b>:
     * <ul>
     *   <li>Statement <i>write</i> hai, to SQLite shuru me hi write lock
     *       (RESERVED) leta hai - doosra writer <code>busy_timeout</code>
     *       (5s) tak wait karta hai</li>
     *   <li><code>NOT EXISTS</code> aur <code>INSERT</code> ek hi
     *       snapshot par chalte hain - beech me koi doosra row daal hi
     *       nahi sakta</li>
     *   <li><code>executeUpdate()</code> ka return value batata hai kya
     *       hua: <b>1</b> = naya vote, <b>0</b> = pehle se tha</li>
     * </ul>
     *
     * <h2>Last line of defence</h2>
     * Phir bhi agar kisi tarah race bach jaaye to
     * <code>uq_user_poll</code> UNIQUE constraint pakad leti hai aur woh
     * {@link InsertOutcome#ALREADY_VOTED} me badal jaati hai - <b>500
     * nahi</b>. Yeh teeno ek dusre ko cover karte hain:
     * <pre>
     *   NOT EXISTS check   -&gt;  99.9% yahi handle karta hai
     *   uq_user_poll       -&gt;  agar check chhup jaaye
     *   isUniqueViolation  -&gt;  user ko 500 na dikhane ke liye
     * </pre>
     *
     * @param r naya response (userId + pollId decide karte hain duplicate)
     * @return kya hua
     * @throws SQLException asli DB failure (disk, lock timeout...)
     */
    public InsertOutcome insertChecked(Response r) throws SQLException {

        final String sql = "INSERT INTO responses "
                + "(user_id, poll_id, option_id, vote_choice, user_agent, "
                + " ip_address, response_hash, integrity_ok, created_at) "
                + "SELECT ?, ?, ?, ?, ?, ?, ?, ?, ? "
                + "WHERE NOT EXISTS "
                + " (SELECT 1 FROM responses WHERE user_id = ? AND poll_id = ?)";

        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql,
                     Statement.RETURN_GENERATED_KEYS)) {

            ps.setLong(1, r.getUserId());
            ps.setLong(2, r.getPollId());
            ps.setLong(3, r.getOptionId());
            ps.setString(4, r.getVoteChoice());
            ps.setString(5, r.getUserAgent());
            ps.setString(6, r.getIpAddress());
            ps.setString(7, r.getResponseHash());
            ps.setInt(8, r.getIntegrityOk());
            ps.setString(9, r.getCreatedAt());
            ps.setLong(10, r.getUserId());
            ps.setLong(11, r.getPollId());

            int rows;
            try {
                rows = ps.executeUpdate();
            } catch (SQLException e) {
                if (isUniqueViolation(e)) {
                    // Kisi tarah check chhup gaya - constraint ne pakda.
                    // Abhi bhi ek CLEAN rejection, 500 nahi.
                    return InsertOutcome.ALREADY_VOTED;
                }
                throw e;
            }

            if (rows == 0) {
                // WHERE NOT EXISTS ne row rok di - pehle se vote tha.
                return InsertOutcome.ALREADY_VOTED;
            }

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    r.setId(keys.getLong(1));
                }
            }
            return InsertOutcome.INSERTED;
        }
    }

    /**
     * SQLite UNIQUE violation kaise pehchaane?
     *
     * <p>SQLite message me <code>UNIQUE constraint failed</code> aata hai.
     * Yeh <b>string matching</b> hai - agar driver badal jaaye to yeh
     * toot sakta hai, isliye upar woh exception re-thrown hoti hai agar
     * match na ho (matlab asli DB error, chup nahi).</p>
     */
    static boolean isUniqueViolation(SQLException e) {
        for (SQLException x = e; x != null; x = x.getNextException()) {
            String m = x.getMessage();
            if (m != null && m.contains("UNIQUE constraint failed")) {
                return true;
            }
        }
        String msg = e.getMessage();
        return msg != null && msg.contains("UNIQUE constraint failed");
    }

    /**
     * Is user ne is poll par vote kiya ya nahi.
     *
     * @return pehli response row ya <code>null</code>
     */
    public Response findByUserAndPoll(long userId, long pollId)
            throws SQLException {
        final String sql = "SELECT id, user_id, poll_id, option_id, "
                + "vote_choice, user_agent, ip_address, response_hash, "
                + "integrity_ok, created_at "
                + "FROM responses WHERE user_id = ? AND poll_id = ?";
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            ps.setLong(2, pollId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        }
    }

    /**
     * Kitne rows hain (user, poll) ke liye - normally 0 ya 1.
     *
     * <p>Yeh <b>test ke liye</b> hai: TC-10 seedha poochhta hai
     * <code>COUNT(*) ... WHERE user_id=? AND poll_id=?</code> = 1.
     * Production code me {@link #findByUserAndPoll} hi kaafi hai.</p>
     */
    public int countByUserAndPoll(long userId, long pollId)
            throws SQLException {
        final String sql = "SELECT COUNT(*) FROM responses "
                + "WHERE user_id = ? AND poll_id = ?";
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            ps.setLong(2, pollId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /**
     * Is user ne kis-kis poll me vote diya - ek hi query me.
     *
     * @return pollId → response. Agar user ne kisi poll me vote nahi
     *         diya to uska key map me nahi hoga.
     */
    public java.util.Map<Long, Response> findVotesByUser(long userId)
            throws SQLException {
        final String sql = "SELECT id, user_id, poll_id, option_id, "
                + "vote_choice, user_agent, ip_address, response_hash, "
                + "integrity_ok, created_at "
                + "FROM responses WHERE user_id = ?";
        java.util.Map<Long, Response> byPoll = new java.util.LinkedHashMap<>();
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Response r = map(rs);
                    byPoll.put(r.getPollId(), r);
                }
            }
        }
        return byPoll;
    }

    /**
     * Har response, verification ke liye (FR-07 step 3).
     *
     * <p>Yeh <b>sabhi</b> rows ek saath laata hai kyunki verification
     * ko har row ka hash dobara calculate karna hai. Bade deployment me
     * yeh pagination ya streaming maangega - abhi project scale par
     * theek hai, aur ek query me laana round-trips kam karta hai.</p>
     */
    public List<Response> findAll() throws SQLException {
        final String sql = "SELECT id, user_id, poll_id, option_id, "
                + "vote_choice, user_agent, ip_address, response_hash, "
                + "integrity_ok, created_at "
                + "FROM responses ORDER BY id";
        List<Response> list = new ArrayList<>();
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(map(rs));
            }
        }
        return list;
    }

    /**
     * <code>integrity_ok</code> ko update karta hai (FR-07 step 4-5).
     *
     * <p><b>response_hash ko KABHI yahan mat badlo.</b> Verification
     * ka poora point yahi hai ki stored hash <i>original</i> hai aur
     * data ke saath match karta hai. Agar verification ke baad hum hash
     * ko naye data se overwrite kar dein to tampering kabhi pakdi hi
     * na jaaye - detector khud evidence mita dega.</p>
     *
     * @return true agar row actually badli (same value likhne par bhi
     *         UPDATE chalta - isliye caller sirf tab call karta hai jab
     *         value alag ho)
     */
    public boolean updateIntegrityOk(long id, int ok) throws SQLException {
        final String sql = "UPDATE responses SET integrity_ok = ? WHERE id = ?";
        try (Connection conn = DbConnection.get();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, ok);
            ps.setLong(2, id);
            return ps.executeUpdate() > 0;
        }
    }

    private Response map(ResultSet rs) throws SQLException {
        Response r = new Response();
        r.setId(rs.getLong("id"));
        r.setUserId(rs.getLong("user_id"));
        r.setPollId(rs.getLong("poll_id"));
        r.setOptionId(rs.getLong("option_id"));
        r.setVoteChoice(rs.getString("vote_choice"));
        r.setUserAgent(rs.getString("user_agent"));
        r.setIpAddress(rs.getString("ip_address"));
        r.setResponseHash(rs.getString("response_hash"));
        r.setIntegrityOk(rs.getInt("integrity_ok"));
        r.setCreatedAt(rs.getString("created_at"));
        return r;
    }
}
