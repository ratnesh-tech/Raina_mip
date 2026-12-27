package com.polling.controller;

import com.polling.model.Poll;
import com.polling.model.PollOption;
import com.polling.model.Response;
import com.polling.service.ResponseService;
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
 * Logged-in user ka home page - <code>/polls</code> (FR-05).
 *
 * <h2>Stage 5 se kya badla</h2>
 * Stage 5 me yeh ek placeholder tha (sirf username + logout button),
 * kyunki tab logout ko ek rendered CSRF token chahiye tha. Ab yahan
 * <b>asli ACTIVE polls</b> hain, har ek ke options aur vote form ke
 * saath.
 *
 * <h2>Har poll ke saath kya dikhta hai</h2>
 * <ul>
 *   <li><b>Vote nahi diya</b> → radio options + Submit (POST /vote)</li>
 *   <li><b>Vote de chuka</b> → green "You have already voted in this
 *       poll." + uska apna chuna hua option. <b>Form nahi</b> - dobara
 *       dikha kar user ko confuse karna bekaar hai</li>
 * </ul>
 *
 * <h2>Results yahan kyun nahi?</h2>
 * Counts dikhana (kaun kitne vote) Stage 13 ka kaam hai. Agar abhi
 * dikha dein to jo abhi vote kar raha hai uska decision already-visible
 * numbers se bias ho jaata hai - band poll hone tak counts chhupane ka
 * fayda hi khatam.
 *
 * <h2>Escaping</h2>
 * Poll title/description/option text <b>sab user/admin input</b> hain.
 * Har jagah {@link Escaper#html} / {@link Escaper#attr} - warna stored
 * XSS.
 */
@WebServlet(name = "PollsServlet", urlPatterns = {"/polls"})
public class PollsServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    private transient ResponseService responseService;

    @Override
    public void init() {
        responseService = new ResponseService();
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        // AuthFilter already login check kar chuka hai (user ya admin dono
        // allowed hain), phir bhi defense-in-depth: yahan bhi verify.
        if (!SessionUtil.isAuthenticated(req)) {
            Web.redirect(resp, req.getContextPath() + "/login?next=%2Fpolls");
            return;
        }

        HttpSession session = SessionUtil.peek(req);
        String username = String.valueOf(session.getAttribute(SessionUtil.KEY_USERNAME));
        String role = String.valueOf(session.getAttribute(SessionUtil.KEY_ROLE));
        String csrf = CsrfUtil.token(session);
        long userId = SessionUtil.userId(req);

        String pollsHtml;
        try {
            List<Poll> active = responseService.findActivePolls();
            Map<Long, Response> votes = responseService.myVotes(userId);
            pollsHtml = renderPolls(active, votes, csrf,
                    req.getContextPath());
        } catch (Exception e) {
            log("Could not load active polls", e);
            resp.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            Web.html(resp, "<p>Could not load polls. Check the server log.</p>");
            return;
        }

        String flash = SessionUtil.takeFlash(req);

        Map<String, String> model = Web.model(
                "ctx",        req.getContextPath(),
                "username",   username,
                "role",       role,
                "csrf",       csrf,
                "flash_html", flash == null ? "" : flashBox(flash),
                "polls_html", pollsHtml
        );
        Web.html(resp, Template.render(getServletContext(), "polls.html", model));
    }

    /**
     * POST yahan kuch change nahi karta - sirf GET support hota hai.
     * Voting <code>/vote</code> par hoti hai ({@link VoteServlet}).
     */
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

    private static String renderPolls(List<Poll> polls,
                                      Map<Long, Response> votes,
                                      String csrf, String ctx) {
        if (polls.isEmpty()) {
            return "<div class=\"msg msg-info\">No polls are open right now. "
                    + "Check back soon.</div>";
        }

        StringBuilder sb = new StringBuilder();
        for (Poll p : polls) {
            sb.append("<article class=\"card poll-card\">");

            // User input -> escape (stored XSS)
            sb.append("<h3>").append(Escaper.html(p.getTitle())).append("</h3>");
            if (p.getDescription() != null && !p.getDescription().isBlank()) {
                sb.append("<p class=\"hint\">")
                  .append(Escaper.html(p.getDescription()))
                  .append("</p>");
            }

            Response mine = votes.get(p.getId());
            if (mine != null) {
                sb.append(alreadyVoted(mine));
            } else {
                sb.append(voteForm(p, csrf, ctx));
            }

            sb.append("</article>");
        }
        return sb.toString();
    }

    /**
     * "Already voted" state (TC-09/TC-10 ka friendly message).
     *
     * <p>Yahan <b>apna hi</b> choice dikhana safe hai - user apna vote
     * jaan sakta hai. Doosron ke votes ya counts nahi (Stage 13).</p>
     */
    private static String alreadyVoted(Response mine) {
        return "<div class=\"msg msg-success\">✔ You have already voted in "
                + "this poll. Your choice: <strong>"
                + Escaper.html(mine.getVoteChoice()) + "</strong></div>";
    }

    /** Ek poll ka vote form (radio group + POST /vote). */
    private static String voteForm(Poll p, String csrf, String ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append("<form method=\"post\" action=\"")
          .append(Escaper.attr(ctx)).append("/vote\" class=\"vote-form\">")
          .append("<input type=\"hidden\" name=\"_csrf\" value=\"")
          .append(Escaper.attr(csrf)).append("\">")
          .append("<input type=\"hidden\" name=\"pollId\" value=\"")
          .append(p.getId()).append("\">");

        sb.append("<fieldset class=\"option-list\">")
          .append("<legend class=\"hint\">Choose one option</legend>");

        List<PollOption> options = p.getOptions();
        for (int i = 0; i < options.size(); i++) {
            PollOption o = options.get(i);
            String id = "poll" + p.getId() + "-opt" + o.getId();
            sb.append("<label class=\"option\" for=\"").append(id).append("\">")
              .append("<input type=\"radio\" id=\"").append(id)
              .append("\" name=\"optionId\" value=\"").append(o.getId())
              .append("\" required>")
              .append("<span>").append(Escaper.html(o.getOptionText()))
              .append("</span></label>");
        }

        sb.append("</fieldset>");
        sb.append("<button type=\"submit\" class=\"btn btn-primary\">")
          .append("Submit Vote</button>");
        sb.append("</form>");
        return sb.toString();
    }
}
