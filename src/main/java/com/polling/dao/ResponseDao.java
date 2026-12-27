package com.polling.dao;

import com.polling.model.Response;
import com.polling.util.DbConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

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
     * Naya response insert karta hai.
     *
     * <p>Agar (user_id, poll_id) pehle se hai to SQLite khud
     * <code>UNIQUE constraint failed</code> dega - yeh wahi guard hai
     * jo Stage 9 me catch hoga.</p>
     *
     * @return saved response (id + createdAt populated)
     * @throws SQLException UNIQUE violation ya koi aur DB error
     */
    public Response insert(Response r) throws SQLException {
        final String sql = "INSERT INTO responses "
                + "(user_id, poll_id, option_id, vote_choice, user_agent, "
                + " ip_address, response_hash, integrity_ok, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";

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

            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    r.setId(keys.getLong(1));
                }
            }
        }
        return r;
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
