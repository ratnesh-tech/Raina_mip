package com.polling.controller;

import com.polling.model.Poll;
import com.polling.service.PollService;
import com.polling.service.PollService.PollServiceException;
import com.polling.util.CsrfUtil;
import com.polling.util.Escaper;
import com.polling.util.SessionUtil;
import com.polling.util.Template;
import com.polling.util.Validation;
import com.polling.util.Web;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Poll create + edit form (FR-04).
 *
 * <h2>Do URL, ek servlet</h2>
 * <pre>
 *   GET  /admin/polls/new     -&gt; khali form (6 option slots)
 *   POST /admin/polls/new     -&gt; create
 *   GET  /admin/polls/edit    -&gt; bhara hua form (id query me / hidden me)
 *   POST /admin/polls/edit    -&gt; update
 * </pre>
 * Dono same business rule lagate hain (PollService), isliye ek servlet
 * rakha - duplicate code nahi.
 *
 * <h2>Validation kahan?</h2>
 * Client me bhi (required, maxlength) aur <b>server par bhi</b>
 * ({@link Validation#poll}). Client-side validation hata ke attacker
 * koi bhi request bhej sakta hai - final check hamesha Java me.
 *
 * <h2>PRG pattern</h2>
 * Success par redirect → refresh par form dobara submit nahi hoga.
 * Failure par form <b>re-render</b> (redirect nahi) taaki user ko errors
 * dikhen aur jo bhara tha woh na chala jaaye.
 */
@WebServlet(name = "PollFormServlet", urlPatterns = {
        "/admin/polls/new", "/admin/polls/edit"
})
public class PollFormServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    /** Har form me kam se kam itne option slots. */
    private static final int MIN_SLOTS = 6;

    private transient PollService pollService;

    @Override
    public void init() {
        pollService = new PollService();
    }

    /* ---------------- GET: form dikhao ---------------- */

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        if (!SessionUtil.isAdmin(req)) {
            Web.redirect(resp, req.getContextPath() + "/admin/login");
            return;
        }

        boolean isEdit = isEdit(req);
        Poll poll = null;

        if (isEdit) {
            long id = parseId(req.getParameter("id"));
            try {
                poll = pollService.findById(id);
            } catch (Exception e) {
                log("Could not load poll " + id, e);
            }
            if (poll == null) {
                SessionUtil.setFlash(req, "Poll not found.");
                Web.redirect(resp, req.getContextPath() + "/admin/polls");
                return;
            }
        }

        renderForm(req, resp, poll, isEdit, "", null);
    }

    /* ---------------- POST: save ---------------- */

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        if (!SessionUtil.isAdmin(req)) {
            Web.redirect(resp, req.getContextPath() + "/admin/login");
            return;
        }

        req.setCharacterEncoding("UTF-8");

        // CSRF check pehle - invalid POST reject
        HttpSession session = SessionUtil.peek(req);
        String token = req.getParameter(CsrfUtil.PARAM);
        if (session == null || !CsrfUtil.isValid(session, token)) {
            Web.badRequest(resp, "Your form session expired. Please open the "
                    + "page again.");
            return;
        }

        boolean isEdit = isEdit(req);
        long id = parseId(req.getParameter("id"));
        String title = req.getParameter("title");
        String description = req.getParameter("description");
        List<String> options = optionValues(req);
        String ip = req.getRemoteAddr();
        long adminId = SessionUtil.adminId(req);

        try {
            Poll saved;
            if (isEdit) {
                saved = pollService.update(id, title, description, options,
                        adminId, ip);
                SessionUtil.setFlash(req, "OK:Poll updated.");
            } else {
                saved = pollService.create(title, description, options,
                        adminId, ip);
                SessionUtil.setFlash(req, "OK:Poll created (draft).");
            }
            Web.redirect(resp, req.getContextPath() + "/admin/polls");

        } catch (PollServiceException e) {
            // Validation ya business rule fail -> form dobara, errors ke saath.
            // Idhar redirect NAHI: user ka typed data aur errors dono chahiye.
            Poll formPoll;
            try {
                formPoll = isEdit ? pollService.findById(id) : null;
            } catch (Exception ignored) {
                formPoll = null;
            }

            if (formPoll == null) {
                formPoll = new Poll();
                formPoll.setId(id);
            }
            // Jo user ne abhi type kiya wahi dikhao (DB value nahi)
            formPoll.setTitle(title);
            formPoll.setDescription(description);

            renderForm(req, resp, formPoll, isEdit,
                    Validation.toHtml(e.getErrors()), options);

        } catch (Exception e) {
            log("Poll save failed", e);
            SessionUtil.setFlash(req, "Could not save the poll. Check the server log.");
            Web.redirect(resp, req.getContextPath() + "/admin/polls");
        }
    }

    /* ==========================================================
     *  Form rendering
     * ========================================================== */

    /**
     * @param isEdit create hai ya edit - <b>poll object se derive NAHI</b>
     *               hota. Kyunki "poll nahi mila" wale error case me id
     *               > 0 hota hai phir bhi form edit jaisa hi dikhna
     *               chahiye (warna heading galat ho jaati).
     */
    private void renderForm(HttpServletRequest req, HttpServletResponse resp,
                            Poll poll, boolean isEdit, String errorsHtml,
                            List<String> submittedOptions) throws IOException {

        HttpSession session = SessionUtil.session(req);
        String csrf = CsrfUtil.token(session);

        // Option values: submitted sabse pehle, warna DB ke, warna khali
        List<String> values = new ArrayList<>();
        if (submittedOptions != null) {
            values.addAll(submittedOptions);
        } else if (poll != null) {
            poll.getOptions().forEach(o -> values.add(o.getOptionText()));
        }
        // Blank bhi submit hua ho to unhe slot count me rakhte hain
        int slots = Math.max(MIN_SLOTS, values.size());
        while (values.size() < slots) {
            values.add("");
        }

        // Options frozen? (ACTIVE poll - Poll.canEditOptions)
        boolean optionsFrozen = poll != null && !poll.canEditOptions();
        String noteHtml = optionsFrozen
                ? "<div class=\"msg msg-warning\">Options are locked while the "
                + "poll is active - changing them would change the meaning of "
                + "votes already cast. Only the title and description can be "
                + "edited.</div>"
                : "";

        String action = isEdit ? req.getContextPath() + "/admin/polls/edit"
                               : req.getContextPath() + "/admin/polls/new";

        String username = String.valueOf(session.getAttribute(SessionUtil.KEY_USERNAME));

        Map<String, String> model = Web.model(
                "ctx",          req.getContextPath(),
                "heading",      isEdit ? "Edit Poll" : "Create Poll",
                "submit_label", isEdit ? "Save Changes" : "Create Poll",
                "form_action",  action,
                "id",           isEdit ? String.valueOf(poll.getId()) : "",
                "csrf",         csrf,
                "username",     username,
                "title",        poll == null || poll.getTitle() == null ? "" : poll.getTitle(),
                "description",  poll == null || poll.getDescription() == null ? "" : poll.getDescription(),
                "errors_html",  errorsHtml,
                "note_html",    noteHtml,
                "options_html", renderOptions(values, optionsFrozen)
        );
        Web.html(resp, Template.render(getServletContext(), "admin-poll-form.html", model));
    }

    /**
     * Option inputs banata hai - yeh <b>raw HTML</b> hai
     * (<code>options_html</code> key), isliye har value ko khud escape
     * karna padta hai. Bhool gaye to stored poll title XSS ban jaata.
     */
    private static String renderOptions(List<String> values, boolean readOnly) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            int n = i + 1;
            sb.append("<div class=\"form-group\">")
              .append("<label for=\"opt").append(n).append("\">Option ").append(n).append("</label>")
              .append("<input type=\"text\" id=\"opt").append(n).append("\" name=\"option\"")
              .append(" value=\"").append(Escaper.attr(values.get(i) == null ? "" : values.get(i)))
              .append("\" maxlength=\"200\" placeholder=\"")
              .append(i < 2 ? "required" : "optional (blank rows are ignored)")
              .append("\"");
            if (readOnly) {
                sb.append(" readonly");
            }
            sb.append("></div>");
        }
        return sb.toString();
    }

    /* ==========================================================
     *  helpers
     * ========================================================== */

    /** GET/POST ka path batata hai ki create hai ya edit. */
    private static boolean isEdit(HttpServletRequest req) {
        return req.getRequestURI().endsWith("/edit");
    }

    /** id galat/missing ho to -1 (service "Poll not found" dega). */
    private static long parseId(String raw) {
        if (raw == null || raw.isBlank()) {
            return -1L;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    /** Saare <code>name="option"</code> fields (blank bhi). */
    private static List<String> optionValues(HttpServletRequest req) {
        String[] raw = req.getParameterValues("option");
        List<String> list = new ArrayList<>();
        if (raw != null) {
            for (String s : raw) {
                list.add(s == null ? "" : s);
            }
        }
        return list;
    }
}
