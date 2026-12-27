package com.polling.controller;

import com.polling.util.CsrfUtil;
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
 * Admin landing page - <code>/admin</code>.
 *
 * <h2>Stage 6 me kya hai</h2>
 * Ek <b>placeholder dashboard</b>: admin ka naam, nav links aur Logout
 * button. Iska kaam yahan sirf itna hai ki RBAC ka round-trip prove ho
 * sake:
 * <pre>
 *   /admin  --AdminFilter-->  role check  -->  yeh page
 * </pre>
 *
 * <h2>Stage 14 me kya add hoga</h2>
 * Yahan asli dashboard aayega (FR-11):
 * <ul>
 *   <li>total users / polls / responses</li>
 *   <li>integrity verification status</li>
 *   <li>recent audit log entries</li>
 *   <li>suspicious activity list</li>
 * </ul>
 * Servlet ka naam aur URL <b>wahi rahenge</b> - sirf model aur template
 * badlenge. Isliye Stage 6 ka yeh skeleton zaroori tha.
 *
 * <h2>Do URLs, ek servlet</h2>
 * <code>/admin</code> (short, nav me) aur <code>/admin/dashboard</code>
 * (PRD test cases isi naam se refer karte hain - TC-05, TC-16). Dono
 * {@link AdminFilter} ke <code>/admin/*</code> ke neeche aate hain, isliye
 * protection dono par same hai.
 *
 * <h2>Defense in depth</h2>
 * AdminFilter already role check kar chuka hai. Phir bhi yahan
 * {@link SessionUtil#isAdmin} verify karte hain - agar kal ko filter ka
 * URL pattern galat ho jaaye to bhi page khulega nahi.
 */
@WebServlet(name = "AdminHomeServlet", urlPatterns = {"/admin", "/admin/dashboard"})
public class AdminHomeServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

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

        Map<String, String> model = Web.model(
                "ctx",      req.getContextPath(),
                "username", username,
                "csrf",     CsrfUtil.token(session),
                "stats_html",
                    "<div class=\"msg msg-info\">Dashboard statistics arrive "
                  + "in Stage 14. Poll management arrives in Stage 7.</div>"
        );
        Web.html(resp, Template.render(getServletContext(), "admin-home.html", model));
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        Web.badRequest(resp, "This page only supports GET requests.");
    }
}
