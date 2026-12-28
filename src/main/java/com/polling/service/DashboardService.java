package com.polling.service;

import com.polling.dao.AuditDao;
import com.polling.dao.AuditDao.Entry;
import com.polling.dao.DashboardDao;
import com.polling.dao.DashboardDao.Counts;

import java.sql.SQLException;
import java.util.List;

/**
 * <b>FR-11: Admin Monitoring Dashboard</b> (Stage 14).
 *
 * <h2>Yeh service sirf do kaam karti hai</h2>
 * <ol>
 *   <li>{@link DashboardDao#counts()} - FR-11 ke chhe counters</li>
 *   <li>{@link AuditDao#findRecent(int)} - "Recent audit logs"</li>
 * </ol>
 * Baki FR-11 ke do items pehle se hain:
 * <ul>
 *   <li><b>Integrity verification status</b> - Stage 10 ka
 *       {@link IntegrityService}, wahi page par</li>
 *   <li>Suspicious count is counts query me hi hai</li>
 * </ul>
 *
 * <h2>Do alag methods kyun (ek build() kyun nahi)</h2>
 * Agar ek hi <code>build()</code> dono kare aur audit read fail ho,
 * to admin ko counters bhi gayab dikhte - "system kaam nahi kar raha"
 * jaisa galat signal. Alag methods = alag try/catch = ek cheez doosri
 * ko nahi le jaati.
 */
public class DashboardService {

    /**
     * Dashboard par kitni nayi audit entries dikhti hain. PRD kehta
     * hai "Recent audit logs" - poora table (lakhs rows) render karna
     * browser ko mar dega; 10 entries par admin ko aakhri ghatna
     * dikhti hai, baaki poori history audit page par hai.
     */
    public static final int RECENT_AUDIT_LIMIT = 10;

    private final DashboardDao dashboardDao;
    private final AuditDao auditDao;

    public DashboardService() {
        this(new DashboardDao(), new AuditDao());
    }

    public DashboardService(DashboardDao dashboardDao, AuditDao auditDao) {
        this.dashboardDao = dashboardDao;
        this.auditDao = auditDao;
    }

    /** FR-11 items 1-6: users / polls / active / closed / responses / suspicious. */
    public Counts counts() throws SQLException {
        return dashboardDao.counts();
    }

    /** FR-11 item 8: {@link #RECENT_AUDIT_LIMIT} sabse nayi entries. */
    public List<Entry> recentAudits() throws SQLException {
        return auditDao.findRecent(RECENT_AUDIT_LIMIT);
    }
}
