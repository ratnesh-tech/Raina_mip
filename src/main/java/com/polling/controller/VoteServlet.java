package com.polling.controller;

import com.polling.service.ResponseService;
import com.polling.service.ResponseService.VoteError;
import com.polling.service.ResponseService.VoteException;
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
import java.sql.SQLException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * <b>FR-05</b> - vote submission endpoint, <code>/vote</code>.
 *
 * <h2>Sirf POST</h2>
 * Vote state change hai. GET allow hota to:
 * <pre>&lt;img src="http://localhost:8080/secure-polling/vote?pollId=1&amp;optionId=3"&gt;</pre>
 * kisi ke naam se bhi vote daal deta (CSRF). POST + per-session CSRF
 * token se yeh band hai.
 *
 * <h2>Success aur failure ka farq</h2>
 * <table border="1">
 *   <tr><th></th><th>Kya hota hai</th><th>Kyun</th></tr>
 *   <tr><td><b>Success</b></td><td>302 → /polls + green flash</td>
 *       <td>PRG: refresh par vote dobara nahi jaata</td></tr>
 *   <tr><td><b>Rejected</b></td><td>409/400/404 + message</td>
 *       <td>Status code honest hai, aur curl replay karne wale tester ko
 *       seedha farq dikhta hai. Browser ko bhi "Back to polls" link milta
 *       hai.</td></tr>
 * </table>
 *
 * <p>Yeh <b>jaan bujh kar</b> redirect nahi karta failure par. Agar hum
 * 302 + flash karte to TC-10 ka "raw POST → 409/400" wala check kabhi
 * pass nahi hota - aur HTTP semantics bhi yahi maangte hain ki rejected
 * POST ka 302 nahi, real status code aaye.</p>
 */
@WebServlet(name = "VoteServlet", urlPatterns = {"/vote"})
public class VoteServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG =
            Logger.getLogger(VoteServlet.class.getName());

    private transient ResponseService responseService;

    @Override
    public void init() {
        responseService = new ResponseService();
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        Web.badRequest(resp, "Vote submissions must be a POST request.");
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        String ctx = req.getContextPath();

        // AuthFilter already login check kar chuka hai. Defense in depth.
        if (!SessionUtil.isAuthenticated(req)) {
            Web.redirect(resp, ctx + "/login?next=%2Fpolls");
            return;
        }

        req.setCharacterEncoding("UTF-8");

        // CSRF pehle - invalid POST reject, kuch bhi padhe bina
        HttpSession session = SessionUtil.peek(req);
        String token = req.getParameter(CsrfUtil.PARAM);
        if (session == null || !CsrfUtil.isValid(session, token)) {
            Web.badRequest(resp, "Your form session expired. Please open "
                    + "the polls page again.");
            return;
        }

        long userId = SessionUtil.userId(req);
        long pollId = parseId(req.getParameter("pollId"));
        long optionId = parseId(req.getParameter("optionId"));

        try {
            responseService.submit(userId, pollId, optionId,
                    req.getHeader("User-Agent"), req.getRemoteAddr());

            // Success: PRG + green flash (TC-09 ka exact message)
            SessionUtil.setFlash(req, "OK:Response submitted successfully.");
            Web.redirect(resp, ctx + "/polls");

        } catch (VoteException e) {
            VoteError error = e.getError();
            LOG.info("[Vote] rejected userId=" + userId + " pollId=" + pollId
                    + " optionId=" + optionId + " -> " + error.name());
            Web.statusPage(resp, error.httpStatus, "Vote not recorded",
                    error.message, ctx);

        } catch (SQLException e) {
            // Asli DB failure (disk full, locked...). User ko stack trace
            // nahi dikhani - sirf generic message + server par poora log.
            LOG.log(Level.SEVERE, "Could not save vote for user=" + userId
                    + " poll=" + pollId, e);
            Web.statusPage(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Something went wrong",
                    "Your vote could not be saved. Please try again.", ctx);
        }
    }

    /** Missing/galat id -> -1, phir service "Poll not found" dega. */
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
