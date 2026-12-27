package com.polling.controller;

import com.polling.model.Poll;
import com.polling.service.PollService;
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
 * Admin poll list - <code>/admin/polls</code> (FR-04 "poll management").
 *
 * <h2>Yeh sirf list nahi hai</h2>
 * Is page par har poll ke saath <b>action buttons</b> hain (Edit,
 * Activate/Deactivate, Close). Har button ek chhota POST form hai -
 * link nahi, kyunki:
 * <ul>
 *   <li>Status change <b>state-changing</b> hai → GET se nahi hona
 *       chahiye (CSRF: <code>&lt;img src="/admin/polls/status?id=1"&gt;</code>
 *       se poll close ho jaata)</li>
 *   <li>POST + CSRF token = PRD ka "CSRF protection for state-changing
 *       requests"</li>
 * </ul>
 *
 * <h2>Flash message</h2>
 * POST ke baad redirect (PRG pattern) - warna refresh par action dobara
 * chalega. Message session me rakha jaata hai aur yahan ek baar dikhakar
 * hata diya jaata hai ({@link SessionUtil#takeFlash}).
 */
@WebServlet(name = "PollAdminListServlet", urlPatterns = {"/admin/polls"})
public class PollAdminListServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    private transient PollService pollService;

    @Override
    public void init() {
        pollService = new PollService();
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        // AdminFilter ne already check kiya. Defense in depth phir bhi.
        if (!SessionUtil.isAdmin(req)) {
            Web.redirect(resp, req.getContextPath() + "/admin/login");
            return;
        }

        HttpSession session = SessionUtil.peek(req);
        String csrf = CsrfUtil.token(session);
        String username = session == null ? ""
                : String.valueOf(session.getAttribute(SessionUtil.KEY_USERNAME));
        String flash = SessionUtil.takeFlash(req);

        List<Poll> polls;
        try {
            polls = pollService.findAll();
        } catch (Exception e) {
            log("Could not load polls", e);
            resp.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            Web.html(resp, "<p>Could not load polls. Check the server log.</p>");
            return;
        }

        Map<String, String> model = Web.model(
                "ctx",        req.getContextPath(),
                "csrf",       csrf,
                "username",   username,
                "flash_html", flash == null ? "" : flashBox(flash),
                "polls_html", renderRows(polls, req.getContextPath(), csrf)
        );
        Web.html(resp, Template.render(getServletContext(), "admin-polls.html", model));
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        Web.badRequest(resp, "This page only supports GET requests.");
    }

    /* ==========================================================
     *  HTML rendering (sabse escaped)
     * ========================================================== */

    /** Flash ko ek msg box me badalta - <b>escape karke</b> (XSS). */
    private static String flashBox(String message) {
        boolean ok = message.startsWith("OK:");
        String cls = ok ? "msg-success" : "msg-error";
        String text = ok ? message.substring(3) : message;
        return "<div class=\"msg " + cls + "\">" + Escaper.html(text) + "</div>";
    }

    private static String renderRows(List<Poll> polls, String ctx, String csrf) {
        if (polls.isEmpty()) {
            return "<div class=\"msg msg-info\">No polls yet. "
                 + "<a href=\"" + Escaper.attr(ctx) + "/admin/polls/new\">"
                 + "Create the first one</a>.</div>";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("<table class=\"data\"><thead><tr>"
                + "<th>#</th><th>Poll</th><th>Status</th>"
                + "<th>Options</th><th>Timestamps</th><th>Actions</th>"
                + "</tr></thead><tbody>");

        for (Poll p : polls) {
            sb.append("<tr>");
            sb.append("<td>").append(p.getId()).append("</td>");

            // Title + description: USER INPUT -> escape zaroori (XSS)
            sb.append("<td><strong>").append(Escaper.html(p.getTitle())).append("</strong>");
            if (p.getDescription() != null && !p.getDescription().isBlank()) {
                sb.append("<br><span class=\"hint\">")
                  .append(Escaper.html(p.getDescription()))
                  .append("</span>");
            }
            sb.append("</td>");

            sb.append("<td>").append(statusBadge(p.getStatus())).append("</td>");

            sb.append("<td>");
            for (int i = 0; i < p.getOptions().size(); i++) {
                if (i > 0) {
                    sb.append("<br>");
                }
                sb.append(Escaper.html(p.getOptions().get(i).getOptionText()));
            }
            sb.append("</td>");

            sb.append("<td class=\"hint\">");
            sb.append("created ").append(Escaper.html(nz(p.getCreatedAt())));
            if (p.getUpdatedAt() != null) {
                sb.append("<br>updated ").append(Escaper.html(p.getUpdatedAt()));
            }
            if (p.getOpenedAt() != null) {
                sb.append("<br>opened ").append(Escaper.html(p.getOpenedAt()));
            }
            if (p.getClosedAt() != null) {
                sb.append("<br>closed ").append(Escaper.html(p.getClosedAt()));
            }
            sb.append("</td>");

            sb.append("<td>").append(actions(p, ctx, csrf)).append("</td>");
            sb.append("</tr>");
        }
        sb.append("</tbody></table>");
        return sb.toString();
    }

    private static String statusBadge(String status) {
        String cls = switch (status) {
            case Poll.STATUS_ACTIVE -> "badge-active";
            case Poll.STATUS_CLOSED -> "badge-closed";
            default                 -> "badge-draft";
        };
        return "<span class=\"badge " + cls + "\">" + Escaper.html(status) + "</span>";
    }

    /**
     * Status ke hisaab se kaunse buttons dikhane hain.
     *
     * <p>CLOSED par koi button nahi - woh terminal state hai
     * (Poll.isClosed() ka rule).</p>
     */
    private static String actions(Poll p, String ctx, String csrf) {
        StringBuilder sb = new StringBuilder();

        // Edit: CLOSED ke alawa hamesha
        if (!p.isClosed()) {
            sb.append("<form method=\"get\" action=\"")
              .append(Escaper.attr(ctx)).append("/admin/polls/edit\" ")
              .append("class=\"inline-form\">")
              .append("<input type=\"hidden\" name=\"id\" value=\"").append(p.getId()).append("\">")
              .append("<button type=\"submit\" class=\"btn btn-sm btn-primary\">Edit</button>")
              .append("</form> ");
        }

        if (p.isDraft()) {
            sb.append(form(ctx, csrf, p.getId(), "activate", "Activate", "btn-success"));
            sb.append(form(ctx, csrf, p.getId(), "close", "Close", "btn-danger"));
        } else if (p.isActive()) {
            sb.append(form(ctx, csrf, p.getId(), "deactivate", "Deactivate", "btn-ghost"));
            sb.append(form(ctx, csrf, p.getId(), "close", "Close", "btn-danger"));
        }
        // CLOSED -> kuch nahi

        if (sb.length() == 0) {
            sb.append("<span class=\"hint\">read-only</span>");
        }
        return sb.toString();
    }

    /** Chhota POST form - status change (CSRF ke saath). */
    private static String form(String ctx, String csrf, long id, String action,
                               String label, String cssClass) {
        return "<form method=\"post\" action=\""
                + Escaper.attr(ctx) + "/admin/polls/status\" class=\"inline-form\">"
                + "<input type=\"hidden\" name=\"_csrf\" value=\"" + Escaper.attr(csrf) + "\">"
                + "<input type=\"hidden\" name=\"id\" value=\"" + id + "\">"
                + "<input type=\"hidden\" name=\"action\" value=\"" + action + "\">"
                + "<button type=\"submit\" class=\"btn btn-sm " + cssClass + "\">"
                + label + "</button></form> ";
    }

    private static String nz(String s) {
        return s == null ? "-" : s;
    }
}
