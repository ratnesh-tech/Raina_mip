package com.polling.controller;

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
 * Logged-in user ka home page: active polls ki list.
 *
 * <h2>Stage 5 me kya hai</h2>
 * Ek placeholder page jisme <b>username</b> aur <b>Logout button</b> dikhta
 * hai. Yeh isliye zaroori tha kyunki:
 * <ul>
 *   <li>Logout ek <b>POST + CSRF</b> request hai (state-changing), aur</li>
 *   <li>CSRF token sirf tab milta hai jab koi page usse render kare.</li>
 * </ul>
 * Bina is page ke logged-in user logout kar hi nahi sakta tha.
 *
 * <h2>Stage 8 me kya add hoga</h2>
 * Yahan asli active polls ki list aayegi (PollService se), har poll par
 * "Vote" button ke saath. Servlet ka naam aur URL wahi rahenge.
 */
@WebServlet(name = "PollsServlet", urlPatterns = {"/polls"})
public class PollsServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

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

        Map<String, String> model = Web.model(
                "ctx",      req.getContextPath(),
                "username", username,
                "role",     role,
                "csrf",     CsrfUtil.token(session),
                "polls_html",
                    "<div class=\"msg msg-info\">No polls have been published "
                  + "yet. Check back soon.</div>"
        );
        Web.html(resp, Template.render(getServletContext(), "polls.html", model));
    }

    /**
     * POST yahan kuch change nahi karta - sirf GET support hota hai.
     * (Vote submission Stage 8 me <code>/vote</code> par aayega.)
     */
    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        Web.badRequest(resp, "This page only supports GET requests.");
    }
}
