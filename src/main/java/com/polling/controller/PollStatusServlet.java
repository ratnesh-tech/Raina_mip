package com.polling.controller;

import com.polling.service.PollService;
import com.polling.service.PollService.PollServiceException;
import com.polling.util.CsrfUtil;
import com.polling.util.SessionUtil;
import com.polling.util.Web;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import java.io.IOException;

/**
 * Status changes (FR-04): activate / deactivate / close.
 *
 * <h2>Sirf POST, sirf CSRF</h2>
 * Yeh endpoint state badalta hai. Agar GET allow hota to:
 * <pre>
 *   &lt;img src="http://localhost:8080/secure-polling/admin/polls/status?id=7&amp;action=close"&gt;
 * </pre>
 * kisi aur page se bhi poll close kar deta. POST + per-session CSRF
 * token se yeh possible nahi.
 *
 * <h2>PRG + flash</h2>
 * POST → redirect → GET list. Refresh par action dobara nahi chalta,
 * aur message session flash se aata hai (URL me nahi).
 *
 * <h2>Errors yahan kaise?</h2>
 * {@link PollServiceException} ke messages <b>hamare apne constants</b>
 * hain (user input nahi), isliye unhe seedha flash me bhejna safe hai.
 * Phir bhi list servlet unhe escape karke hi render karta hai.
 */
@WebServlet(name = "PollStatusServlet", urlPatterns = {"/admin/polls/status"})
public class PollStatusServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    private transient PollService pollService;

    @Override
    public void init() {
        pollService = new PollService();
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        if (!SessionUtil.isAdmin(req)) {
            Web.redirect(resp, req.getContextPath() + "/admin/login");
            return;
        }

        req.setCharacterEncoding("UTF-8");

        // CSRF pehle - reject invalid POST before touching anything
        HttpSession session = SessionUtil.peek(req);
        String token = req.getParameter(CsrfUtil.PARAM);
        if (session == null || !CsrfUtil.isValid(session, token)) {
            Web.badRequest(resp, "Your form session expired. Please open the "
                    + "poll list again.");
            return;
        }

        long id = parseId(req.getParameter("id"));
        String action = req.getParameter("action");
        String ip = req.getRemoteAddr();
        long adminId = SessionUtil.adminId(req);

        String redirect = req.getContextPath() + "/admin/polls";
        try {
            switch (action == null ? "" : action) {
                case "activate" -> {
                    pollService.activate(id, adminId, ip);
                    SessionUtil.setFlash(req, "OK:Poll activated - voting is open.");
                }
                case "deactivate" -> {
                    pollService.deactivate(id, adminId, ip);
                    SessionUtil.setFlash(req, "OK:Poll deactivated - voting paused.");
                }
                case "close" -> {
                    pollService.close(id, adminId, ip);
                    SessionUtil.setFlash(req, "OK:Poll closed. It can no longer "
                            + "be re-opened.");
                }
                default -> SessionUtil.setFlash(req,
                        "Unknown action. Nothing was changed.");
            }
        } catch (PollServiceException e) {
            SessionUtil.setFlash(req, String.join(" ", e.getErrors()));
        } catch (Exception e) {
            log("Status change failed for poll " + id, e);
            SessionUtil.setFlash(req,
                    "Could not update the poll. Check the server log.");
        }

        // PRG: GET par wapas list
        Web.redirect(resp, redirect);
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        Web.badRequest(resp, "Status changes must be submitted as a POST request.");
    }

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
}
