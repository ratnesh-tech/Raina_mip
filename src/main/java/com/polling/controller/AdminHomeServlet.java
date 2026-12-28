package com.polling.controller;

import com.polling.dao.AuditDao;
import com.polling.dao.AuditDao.Entry;
import com.polling.dao.DashboardDao.Counts;
import com.polling.service.DashboardService;
import com.polling.service.IntegrityService;
import com.polling.service.IntegrityService.Status;
import com.polling.util.CsrfUtil;
import com.polling.util.Escaper;
import com.polling.util.SessionUtil;
import com.polling.util.Template;
import com.polling.util.Web;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Admin landing page - <code>/admin</code> and <code>/admin/dashboard</code>.
 *
 * <h2>Stage 6 se Stage 14 tak kya badla</h2>
 * Stage 6 me yeh ek placeholder tha: admin ka naam, nav links, logout.
 * Stage 10 me <b>FR-07 ka integrity panel</b> aaya. Ab <b>Stage 14 -
 * FR-11</b> ka poora dashboard:
 * <ul>
 *   <li>chhe counters: total users, total/active/closed polls,
 *       total responses, suspicious activity count</li>
 *   <li>integrity verification status (item 7, Stage 10 se)</li>
 *   <li>recent audit logs ki table (item 8)</li>
 * </ul>
 * PRD ke FR-11 ke aath items isi page par hain.
 *
 * <h2>Yahan status "cached" kyun hai</h2>
 * <code>status()</code> sirf <code>integrity_ok</code> columns padhta
 * hai, har row ka hash dobara calculate <b>nahi</b> karta. Dashboard
 * har refresh par hazaar rows hash kare - aur verification ka result
 * wahi rehta hai jab tak koi dobara button dabaye. Wahi button
 * {@link IntegrityVerifyServlet} hai.
 *
 * <h2>Do URLs, ek servlet</h2>
 * <code>/admin</code> (nav me) aur <code>/admin/dashboard</code> (PRD
 * test cases isi naam se refer karte hain - TC-05, TC-16). Dono
 * {@link AdminFilter} ke <code>/admin/*</code> ke neeche aate hain.
 *
 * <h2>Defense in depth</h2>
 * AdminFilter already role check kar chuka hai. Phir bhi yahan
 * {@link SessionUtil#isAdmin} verify karte hain.
 */
@WebServlet(name = "AdminHomeServlet", urlPatterns = {"/admin", "/admin/dashboard"})
public class AdminHomeServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    private transient IntegrityService integrityService;
    private transient DashboardService dashboardService;

    @Override
    public void init() {
        integrityService = new IntegrityService();
        dashboardService = new DashboardService();
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        if (!SessionUtil.isAdmin(req)) {
            // AdminFilter ne rokna chahiye tha - yeh second line of defence.
            Web.redirect(resp, req.getContextPath() + "/admin/login");
            return;
        }

        HttpSession session = SessionUtil.peek(req);
        String username = String.valueOf(session.getAttribute(SessionUtil.KEY_USERNAME));
        String csrf = CsrfUtil.token(session);
        String ctx = req.getContextPath();

        String integrityHtml;
        try {
            integrityHtml = renderIntegrity(integrityService.status(), csrf, ctx);
        } catch (Exception e) {
            log("Could not read integrity status", e);
            integrityHtml = "<div class=\"msg msg-error\">Could not load "
                    + "integrity status. Check the server log.</div>";
        }

        // FR-11 items 1-6 aur 8. Alag-alag try/catch: audit read fail
        // ho to counters gayab na hon, aur ulta bhi - dono ek doosre ko
        // nahi le jaate (DashboardService javadoc me wahi reason hai).
        String statsHtml;
        try {
            statsHtml = renderStats(dashboardService.counts());
        } catch (Exception e) {
            log("Could not load dashboard counters", e);
            statsHtml = "<div class=\"msg msg-error\">Could not load "
                    + "dashboard statistics. Check the server log.</div>";
        }

        String auditHtml;
        try {
            auditHtml = renderAudit(dashboardService.recentAudits());
        } catch (Exception e) {
            log("Could not load recent audit logs", e);
            auditHtml = "<div class=\"msg msg-error\">Could not load "
                    + "recent audit logs. Check the server log.</div>";
        }

        String flash = SessionUtil.takeFlash(req);

        Map<String, String> model = Web.model(
                "ctx",           ctx,
                "username",      username,
                "csrf",          csrf,
                "flash_html",    flash == null ? "" : flashBox(flash),
                // FR-11 items 1-6.
                "stats_html",    statsHtml,
                // Item 7 (FR-07, Stage 10).
                "integrity_html", integrityHtml,
                // Item 8.
                "audit_html",    auditHtml
        );
        Web.html(resp, Template.render(getServletContext(), "admin-home.html", model));
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        Web.badRequest(resp, "This page only supports GET requests.");
    }

    /* ==========================================================
     *  Rendering
     * ========================================================== */

    /** Flash message ko msg box me badalta (escaped). */
    private static String flashBox(String message) {
        boolean ok = message.startsWith("OK:");
        String cls = ok ? "msg-success" : "msg-error";
        String text = ok ? message.substring(3) : message;
        return "<div class=\"msg " + cls + "\">" + Escaper.html(text) + "</div>";
    }

    /**
     * FR-07 step 6: "Display verification status in the admin
     * dashboard."
     *
     * <p>Counter ka <b>laal hona</b> TC-14 ka hissa hai - jab
     * <code>failed &gt; 0</code> ho, wahi number dikhna chahiye jo
     * tampering ka saboot hai. Isliye class server se aati hai, CSS
     * decide nahi karta.</p>
     */
    private static String renderIntegrity(Status s, String csrf, String ctx) {
        String failedCls = s.failed > 0 ? "stat is-danger" : "stat is-success";
        String okCls = s.failed > 0 ? "stat" : "stat is-success";

        String lastRun = s.isNeverRun()
                ? "Never - press Verify Integrity to check all responses."
                : "Last verified at " + s.lastVerifiedAt + " (UTC)";

        StringBuilder sb = new StringBuilder();
        sb.append("<section class=\"card integrity-panel\">");
        sb.append("<h2>Response Integrity (SHA-256)</h2>");

        sb.append("<div class=\"stat-grid\">");
        sb.append("<div class=\"stat\"><span class=\"value\">")
          .append(s.total).append("</span>")
          .append("<span class=\"label\">Responses</span></div>");

        sb.append("<div class=\"").append(okCls).append("\"><span class=\"value\">")
          .append(s.verified).append("</span>")
          .append("<span class=\"label\">Verified</span></div>");

        // The counter that turns red when tampering is found.
        sb.append("<div class=\"").append(failedCls).append("\"><span class=\"value\">")
          .append(s.failed).append("</span>")
          .append("<span class=\"label\">Failed</span></div>");
        sb.append("</div>");

        sb.append("<p class=\"hint\">").append(Escaper.html(lastRun)).append("</p>");

        sb.append("<form method=\"post\" action=\"")
          .append(Escaper.attr(ctx)).append("/admin/integrity/verify\" ")
          .append("class=\"inline-form\">");
        sb.append("<input type=\"hidden\" name=\"_csrf\" value=\"")
          .append(Escaper.attr(csrf)).append("\">");
        sb.append("<button type=\"submit\" class=\"btn btn-primary\">")
          .append("Verify Integrity</button>");
        sb.append("</form>");

        // PRD Section 7 / FR-07 ke "Important" note ka chhota version -
        // yeh disclaimer page par hona zaroori hai, comment me nahi.
        sb.append("<p class=\"hint small\">SHA-256 detects modification; "
                + "it is <strong>not encryption</strong>. Hashes are stored "
                + "beside the data they describe, so anyone with write access "
                + "to the database could rewrite both - that is why every "
                + "mismatch is also written to audit and suspicious-activity "
                + "logs.</p>");

        sb.append("</section>");
        return sb.toString();
    }

    /* ==========================================================
     *  FR-11: dashboard counters + recent audit logs
     * ========================================================== */

    /**
     * FR-11 items 1-6: total users, total/active/closed polls, total
     * responses, suspicious activity count.
     *
     * <p>Har counter <b>value + label ek hi element me</b> hai - yeh
     * sirf markup ki baat nahi: test ko number aur uska matlab juda
     * hua dikhta hai (alag-alag cells me 3 aur 4 rakhna confusion
     * deta hai).</p>
     *
     * <p>Suspicious count &gt; 0 ho to counter <b>laal</b> - wahi
     * pattern jo TC-14 ne integrity "Failed" counter ke liye tay
     * kiya tha: security signal ko normal number jaisa chupke se
     * nahi dikhana.</p>
     */
    private static String renderStats(Counts c) {
        StringBuilder sb = new StringBuilder();
        sb.append("<section class=\"card\">");
        sb.append("<h2>System Overview</h2>");
        sb.append("<div class=\"stat-grid\">");
        sb.append(stat(c.totalUsers,     "Registered Users",  ""));
        sb.append(stat(c.totalPolls,     "Total Polls",       ""));
        sb.append(stat(c.activePolls,    "Active Polls",      ""));
        sb.append(stat(c.closedPolls,    "Closed Polls",      ""));
        sb.append(stat(c.totalResponses, "Total Responses",   ""));
        sb.append(stat(c.suspiciousCount, "Suspicious Activity",
                c.suspiciousCount > 0 ? " is-danger" : ""));
        sb.append("</div>");
        sb.append("</section>");
        return sb.toString();
    }

    /** Ek stat box: <code>value</code> number + uska label. */
    private static String stat(int value, String label, String extraClass) {
        return "<div class=\"stat" + extraClass + "\">"
                + "<span class=\"value\">" + value + "</span>"
                + "<span class=\"label\">" + Escaper.html(label)
                + "</span></div>";
    }

    /**
     * FR-11 item 8: "Recent audit logs" - sabse nayi entries ek table
     * me ({@link DashboardService#RECENT_AUDIT_LIMIT} tak).
     *
     * <p><b>Sab kuch escaped:</b> <code>details</code> me user input
     * ho sakta hai (jaise login-failed ka identifier), aur actor ka
     * naam bhi users table se aata hai - dono stored XSS ka raasta
     * hain. Action constant hai phir bhi escape hota hai (defense in
     * depth, pattern wahi jo baaki pages par hai).</p>
     */
    private static String renderAudit(List<Entry> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append("<section class=\"card\">");
        sb.append("<h2>Recent Audit Logs</h2>");

        if (rows.isEmpty()) {
            sb.append("<div class=\"msg msg-info\">No audit activity "
                    + "yet.</div>");
        } else {
            sb.append("<div class=\"table-wrap\">");
            sb.append("<table class=\"data\">");
            sb.append("<thead><tr>"
                    + "<th>Time (UTC)</th><th>Actor</th><th>Action</th>"
                    + "<th>Details</th><th>IP</th></tr></thead><tbody>");
            for (Entry e : rows) {
                sb.append("<tr>")
                  .append("<td>").append(Escaper.html(e.createdAt)).append("</td>")
                  .append("<td>").append(Escaper.html(e.actor)).append("</td>")
                  .append("<td><span class=\"badge\">")
                  .append(Escaper.html(e.action)).append("</span></td>")
                  .append("<td>")
                  .append(Escaper.html(dashIfBlank(e.details))).append("</td>")
                  .append("<td>")
                  .append(Escaper.html(dashIfBlank(e.ipAddress))).append("</td>")
                  .append("</tr>");
            }
            sb.append("</tbody></table></div>");
            sb.append("<p class=\"hint small\">Showing the ")
              .append(rows.size())
              .append(" most recent activities out of the full "
                    + "append-only audit history (FR-08).</p>");
        }

        sb.append("</section>");
        return sb.toString();
    }

    private static String dashIfBlank(String s) {
        return (s == null || s.isBlank()) ? "-" : s;
    }
}
