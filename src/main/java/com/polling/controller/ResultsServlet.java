package com.polling.controller;

import com.polling.model.Poll;
import com.polling.service.ResultService;
import com.polling.service.ResultService.PollResult;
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
 * <b>FR-10: Poll Results</b> - <code>/results</code> (Stage 13).
 *
 * <h2>Do pages, ek servlet</h2>
 * <pre>
 *   GET /results        ->  list (published polls, ya admin ke liye sab)
 *   GET /results?id=12  ->  ek poll ke bars + percentages
 *   POST anything       ->  400 (yeh page kuch change nahi karta)
 * </pre>
 *
 * <h2>Unpublished results kyun chhupte (FR-10 last bullet)</h2>
 * Voting chal rahe ho aur counts live dikhein to agla voter apna
 * decision majority ke hisaab se badal deta hai - vote ka poora
 * matlab hi badal jaata. Isliye:
 * <ul>
 *   <li><b>ACTIVE</b> poll ke results par user ko <b>403</b> - poll
 *       public hai (list me hai), sirf counts chhup hain. Message
 *       batata hai ki kab publish honge.</li>
 *   <li><b>DRAFT</b> poll par user ko <b>404</b> - woh public list
 *       me hai hi nahi, to existence bhi mat batao (403 se attacker
 *       jaan jaata ki "id 7 exist karti hai, bas draft hai").</li>
 *   <li><b>Admin</b> ko hamesha 200 - live counts use hi chahiye
 *       moderation ke liye.</li>
 * </ul>
 *
 * AuthFilter pehle se <code>/results</code> par login maang chuka hai
 * (anonymous -> 302 /login). Yahan phir bhi defense-in-depth check.
 *
 * <h2>Escaping</h2>
 * Poll title / description / option text sab user-admin input hain -
 * {@link Escaper#html} se guzarte hain (stored XSS). Percentage
 * hamari apni format ki hui string hai (user input nahi).
 */
@WebServlet(name = "ResultsServlet", urlPatterns = {"/results"})
public class ResultsServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    private transient ResultService resultService;

    @Override
    public void init() {
        resultService = new ResultService();
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        // AuthFilter already login check kar chuka hai - second line.
        if (!SessionUtil.isAuthenticated(req)) {
            Web.redirect(resp, req.getContextPath()
                    + "/login?next=%2Fresults");
            return;
        }

        String ctx = req.getContextPath();
        boolean admin = SessionUtil.isAdmin(req);
        String idParam = req.getParameter("id");

        try {
            if (idParam == null || idParam.isBlank()) {
                renderList(req, resp, admin);
            } else {
                renderDetail(req, resp, admin, idParam);
            }
        } catch (Exception e) {
            log("Could not load results", e);
            resp.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            Web.html(resp, "<p>Could not load results. Check the server log.</p>");
        }
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        Web.badRequest(resp, "This page only supports GET requests.");
    }

    /* ==========================================================
     *  LIST
     * ========================================================== */

    private void renderList(HttpServletRequest req, HttpServletResponse resp,
                            boolean admin) throws Exception {

        String ctx = req.getContextPath();
        List<Poll> polls = resultService.findVisiblePolls(admin);

        StringBuilder sb = new StringBuilder();
        if (polls.isEmpty()) {
            sb.append("<div class=\"msg msg-info\">No published results yet. "
                    + "Results appear here after a poll closes.</div>");
        } else {
            if (!admin) {
                sb.append("<p class=\"hint\">Showing closed polls. Results "
                        + "for open polls are published once they close.</p>");
            }
            for (Poll p : polls) {
                sb.append("<article class=\"card poll-card\">");
                sb.append("<h3>").append(Escaper.html(p.getTitle()))
                  .append(" <span class=\"badge\">")
                  .append(Escaper.html(p.getStatus())).append("</span></h3>");

                if (p.getDescription() != null && !p.getDescription().isBlank()) {
                    sb.append("<p class=\"hint\">")
                      .append(Escaper.html(p.getDescription())).append("</p>");
                }

                if (p.isClosed()) {
                    sb.append("<p class=\"hint\">Closed at ")
                      .append(Escaper.html(nullToDash(p.getClosedAt())))
                      .append(" (UTC)</p>");
                    sb.append("<a class=\"btn btn-primary\" href=\"")
                      .append(Escaper.attr(ctx)).append("/results?id=")
                      .append(p.getId()).append("\">View results</a>");
                } else {
                    // Admin ke liye bhi yahan label alag - admin neeche
                    // detail page par live counts dekh lega.
                    sb.append("<p class=\"hint\">")
                      .append(admin ? "Open - view live counts below."
                                   : "Voting in progress - results not published yet.")
                      .append("</p>");
                    if (admin) {
                        sb.append("<a class=\"btn btn-ghost\" href=\"")
                          .append(Escaper.attr(ctx)).append("/results?id=")
                          .append(p.getId()).append("\">View live counts</a>");
                    }
                }
                sb.append("</article>");
            }
        }

        render(req, resp, "Poll Results", sb.toString());
    }

    /* ==========================================================
     *  DETAIL
     * ========================================================== */

    private void renderDetail(HttpServletRequest req,
                              HttpServletResponse resp, boolean admin,
                              String idParam) throws Exception {

        String ctx = req.getContextPath();

        long id;
        try {
            id = Long.parseLong(idParam.trim());
        } catch (NumberFormatException e) {
            Web.statusPage(resp, 404, "Not found", "Poll not found.", ctx);
            return;
        }

        Poll poll = resultService.pollById(id);
        if (poll == null) {
            Web.statusPage(resp, 404, "Not found", "Poll not found.", ctx);
            return;
        }

        // FR-10: unpublished results - yahan visibility rule tootta hai.
        if (!resultService.canView(poll, admin)) {
            if (resultService.hideExistence(poll, admin)) {
                // Draft: 404, kyunki public list me hai hi nahi.
                Web.statusPage(resp, 404, "Not found", "Poll not found.", ctx);
            } else {
                Web.statusPage(resp, 403, "Results not published",
                        "Voting is still open in this poll. Results are "
                      + "published once it closes.", ctx);
            }
            return;
        }

        PollResult result = resultService.build(poll);

        StringBuilder sb = new StringBuilder();
        sb.append("<p><a href=\"").append(Escaper.attr(ctx))
          .append("/results\">&larr; All results</a></p>");

        sb.append("<article class=\"card poll-card\">");
        sb.append("<h2>").append(Escaper.html(poll.getTitle()))
          .append(" <span class=\"badge\">")
          .append(Escaper.html(poll.getStatus())).append("</span></h2>");

        if (poll.getDescription() != null && !poll.getDescription().isBlank()) {
            sb.append("<p class=\"hint\">")
              .append(Escaper.html(poll.getDescription())).append("</p>");
        }

        // FR-10: "Display total valid responses."
        sb.append("<p class=\"hint\">Total valid responses: <strong>")
          .append(result.total).append("</strong>");

        if (poll.isClosed()) {
            sb.append(" &middot; closed at ")
              .append(Escaper.html(nullToDash(poll.getClosedAt())))
              .append(" (UTC)");
        } else {
            sb.append(" &middot; <strong>LIVE</strong> - voting still open");
        }
        sb.append("</p>");

        if (!result.hasVotes()) {
            sb.append("<div class=\"msg msg-info\">No votes yet.</div>");
        }

        // FR-10: "Calculate votes for each option" + percentages +
        // "Display results using HTML and CSS" (bars).
        for (ResultService.Row row : result.rows) {
            sb.append("<div class=\"result-row\">");
            sb.append("<div class=\"result-head\">")
              .append("<span>").append(Escaper.html(row.optionText))
              .append(" <span class=\"hint\">(").append(row.votes)
              .append(" vote").append(row.votes == 1 ? "" : "s")
              .append(")</span></span>")
              .append("<span class=\"pct\">").append(row.percentText)
              .append("</span></div>");
            sb.append("<div class=\"bar\"><span style=\"width:")
              .append(row.percentText).append("\"></span></div>");
            sb.append("</div>");
        }

        sb.append("</article>");

        render(req, resp, esc(poll.getTitle()) + " — Results", sb.toString(),
                true);
    }

    /* ==========================================================
     *  Template
     * ========================================================== */

    private void render(HttpServletRequest req, HttpServletResponse resp,
                        String heading, String content) throws IOException {
        render(req, resp, heading, content, false);
    }

    private void render(HttpServletRequest req, HttpServletResponse resp,
                        String heading, String content, boolean rawHeading)
            throws IOException {

        HttpSession session = SessionUtil.peek(req);
        String ctx = req.getContextPath();

        // heading already escaped hai jab detail se aata hai (title
        // user input hai) - list ke heading hamare constant hain.
        String safeHeading = rawHeading ? heading : Escaper.html(heading);

        Map<String, String> model = Web.model(
                "ctx",          ctx,
                "username",     String.valueOf(
                        session.getAttribute(SessionUtil.KEY_USERNAME)),
                "role",         String.valueOf(
                        session.getAttribute(SessionUtil.KEY_ROLE)),
                "csrf",         CsrfUtil.token(session),
                "heading_html", safeHeading,
                "content_html", content
        );
        Web.html(resp, Template.render(getServletContext(),
                "results.html", model));
    }

    private static String nullToDash(String s) {
        return (s == null || s.isBlank()) ? "-" : s;
    }

    /** Escaped title (page heading ke liye). */
    private static String esc(String s) {
        return Escaper.html(s == null ? "" : s);
    }
}
