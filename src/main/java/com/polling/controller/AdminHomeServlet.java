package com.polling.controller;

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
import java.util.Map;

/**
 * Admin landing page - <code>/admin</code> and <code>/admin/dashboard</code>.
 *
 * <h2>Stage 6 se Stage 10 tak kya badla</h2>
 * Stage 6 me yeh ek placeholder tha: admin ka naam, nav links, logout.
 * Ab yahan <b>FR-07 ka integrity panel</b> hai:
 * <ul>
 *   <li>total / verified / failed response counters</li>
 *   <li>failed &gt; 0 ho to counter <b>laal</b> (TC-14)</li>
 *   <li>"Verify Integrity" button - POST /admin/integrity/verify</li>
 *   <li>last verified kab hua</li>
 * </ul>
 * Baaki dashboard (total users/polls, audit tail, suspicious list)
 * <b>Stage 14</b> me aayega - servlet ka naam aur URL tab bhi wahi
 * rahenge, sirf model aur template badlenge.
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

    @Override
    public void init() {
        integrityService = new IntegrityService();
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

        String flash = SessionUtil.takeFlash(req);

        Map<String, String> model = Web.model(
                "ctx",           ctx,
                "username",      username,
                "csrf",          csrf,
                "flash_html",    flash == null ? "" : flashBox(flash),
                "integrity_html", integrityHtml,
                // Stage 14 yahan asli stats laayega.
                "stats_html",
                    "<div class=\"msg msg-info\">Full dashboard statistics "
                  + "arrive in Stage 14.</div>"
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
}
