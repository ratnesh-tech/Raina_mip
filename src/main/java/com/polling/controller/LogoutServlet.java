package com.polling.controller;

import com.polling.service.AuditService;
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
 * Logout - session ko poori tarah destroy karta hai.
 *
 * <h2>Why POST and not GET?</h2>
 * Agar logout GET hota, to ek &lt;img src="/logout"&gt; ya kisi page ka link
 * bhi aapko silently logout kar deta (CSRF). PRD kehti hai:
 * <i>"CSRF protection for state-changing requests"</i> - logout state
 * change karta hai, isliye POST + CSRF token.
 */
@WebServlet(name = "LogoutServlet", urlPatterns = {"/logout"})
public class LogoutServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    private transient AuditService auditService;

    @Override
    public void init() {
        auditService = new AuditService();
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        // Token check pehle - invalid POST reject
        HttpSession s = SessionUtil.peek(req);
        String token = req.getParameter(CsrfUtil.PARAM);
        if (s != null && token != null && !CsrfUtil.isValid(s, token)) {
            Web.badRequest(resp, "Invalid request. Please try again.");
            return;
        }

        // FR-08: "LOGOUT" likhne ke liye user id CHAHIYE, aur
        // SessionUtil.logout() session ko poori tarah destroy kar deta
        // hai. Isliye id pehle nikaalo - ulta karte to hamesha actor
        // null chala jaata.
        if (SessionUtil.isLoggedIn(req)) {
            auditService.userLogout(SessionUtil.userId(req),
                    req.getRemoteAddr());
        }

        // Session ka saara data + session id hi khatam
        SessionUtil.logout(req);

        // PRG pattern: home page par redirect (browser me URL bhi sahi)
        Web.redirect(resp, req.getContextPath() + "/?loggedout=1");
    }

    /**
     * GET par logout nahi karte (upar explain kiya). Sirf friendly message.
     */
    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        Web.badRequest(resp, "Logout must be submitted as a POST request.");
    }
}
