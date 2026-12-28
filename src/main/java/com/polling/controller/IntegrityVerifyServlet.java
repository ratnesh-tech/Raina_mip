package com.polling.controller;

import com.polling.service.IntegrityService;
import com.polling.service.IntegrityService.Result;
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
 * <b>FR-07</b> - "Verify Integrity" button, <code>/admin/integrity/verify</code>.
 *
 * <h2>Sirf POST, sirf CSRF</h2>
 * Yeh button har response ka SHA-256 dobara calculate karta hai aur
 * mismatch wali rows ko flag karta hai. Yeh <b>state change</b> hai
 * (<code>integrity_ok</code> badalta hai, suspicious rows likhta hai),
 * isliye:
 * <ul>
 *   <li>GET par 400 - link/`<img>` se trigger na ho</li>
 *   <li>CSRF token required - kisi aur ki site se POST na ho</li>
 * </ul>
 * AdminFilter <code>/admin/*</code> pehle se role check kar chuka hai.
 *
 * <h2>Success/failure dono 302 kyun</h2>
 * Verification ka <b>fail hona bhi ek valid result</b> hai, error nahi.
 * Service ne apna kaam kiya, row flags ho gayi - ab admin ko wapas
 * dashboard par dikhana hai. Isliye dono taraf PRG + flash, aur status
 * code 302. (Vote rejection alag tha: wahan request <i>reject</i> hui
 * thi, isliye 409/400.) Flash ka prefix decide karta hai ki message
 * green hoga ya red.
 */
@WebServlet(name = "IntegrityVerifyServlet",
        urlPatterns = {"/admin/integrity/verify"})
public class IntegrityVerifyServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG =
            Logger.getLogger(IntegrityVerifyServlet.class.getName());

    private transient IntegrityService integrityService;

    @Override
    public void init() {
        integrityService = new IntegrityService();
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        Web.badRequest(resp, "Integrity verification must be a POST request.");
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        String ctx = req.getContextPath();

        // AdminFilter already role check kar chuka hai - second line.
        if (!SessionUtil.isAdmin(req)) {
            Web.redirect(resp, ctx + "/admin/login");
            return;
        }

        HttpSession session = SessionUtil.peek(req);
        String token = req.getParameter(CsrfUtil.PARAM);
        if (session == null || !CsrfUtil.isValid(session, token)) {
            Web.badRequest(resp, "Your form session expired. Please open "
                    + "the dashboard again.");
            return;
        }

        long adminId = SessionUtil.adminId(req);

        try {
            Result result = integrityService.verifyAll(adminId,
                    req.getRemoteAddr());

            // "OK:" prefix = green box (PollsServlet ka flashBox).
            // Fail par prefix nahi - wahi red ho jaata hai.
            String flash = (result.isClean() ? "OK:" : "") + result.summary();
            SessionUtil.setFlash(req, flash);

            LOG.info("[Integrity] admin=" + adminId + " -> "
                    + result.verified + "/" + result.total + " ok, "
                    + result.failed + " failed");

        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "Integrity verification failed to run", e);
            SessionUtil.setFlash(req,
                    "Verification could not run. Check the server log.");
        }

        Web.redirect(resp, ctx + "/admin/dashboard");
    }
}
