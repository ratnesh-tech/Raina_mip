package com.polling.controller;

import com.polling.model.User;
import com.polling.service.AuditService;
import com.polling.service.AuthService;
import com.polling.service.SuspiciousService;
import com.polling.util.CsrfUtil;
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
import java.util.Map;

/**
 * FR-02 User Authentication (login + logout).
 *
 * <h2>Session Fixation kya hai?</h2>
 * Attacker pehle se ek jaanta hua session id bhej deta hai (jaise URL me).
 * Agar login ke baad wahi session id barkarar rahe, to attacker seedha
 * usme logged-in state dekh lega.
 *
 * <h2>Defence (yahan implement hai)</h2>
 * <pre>
 *   1. Purana session   -&gt; session.invalidate()
 *   2. Naya session     -&gt; req.getSession(true)
 *   3. Naye session me  -&gt; user data store
 * </pre>
 * Attacker ke paas purana id hai, usme ab kuch nahi.
 *
 * <h2>Login failure message</h2>
 * Hum <b>same</b> message dete hain "email galat" aur "password galat" par.
 * Warna attacker jaan sakta tha ki kaunsi email registered hai
 * (account enumeration).
 */
@WebServlet(name = "LoginServlet", urlPatterns = {"/login"})
public class LoginServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    private transient AuthService authService;
    private transient AuditService auditService;
    private transient SuspiciousService suspiciousService;

    @Override
    public void init() {
        authService = new AuthService();
        auditService = new AuditService();
        suspiciousService = new SuspiciousService();
    }

    /** GET = login form (registered=1 ho to success message dikhao). */
    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        if (SessionUtil.isAuthenticated(req)) {
            // Already logged-in - role ke hisaab se sahi page par bhejo.
            // (Agar admin /login par aaya aur hum /polls bhej dete to wahan
            //  se wapas /login par redirect hota - annoying loop.)
            String home = SessionUtil.isAdmin(req) ? "/admin" : "/polls";
            Web.redirect(resp, req.getContextPath() + home);
            return;
        }

        HttpSession session = SessionUtil.session(req);

        // AuthFilter se aaya hua target page - form ke hidden field me
        // carry-over hoga taaki login ke baad wahin wapas ja sake.
        String next = sanitizeNext(req.getParameter("next"));

        String notice = "";
        if ("1".equals(req.getParameter("registered"))) {
            notice = "<div class=\"msg msg-success\">Account created successfully. "
                   + "Please log in.</div>";
        }

        Map<String, String> model = Web.model(
                "ctx",       req.getContextPath(),
                "next",      next,
                "csrf",     CsrfUtil.token(session),
                "username", "",
                "errors_html", notice
        );
        Web.html(resp, Template.render(getServletContext(), "login.html", model));
    }

    /** POST = credentials verify karke session banana. */
    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        req.setCharacterEncoding("UTF-8");

        // Pehla check: CSRF token valid hai?
        // (Session fixation ke chakkar me hum naya session banate hain,
        //  isliye token check PURANE session par hota hai - upar wala session.)
        HttpSession oldSession = SessionUtil.peek(req);
        String token = req.getParameter(CsrfUtil.PARAM);
        if (oldSession == null || !CsrfUtil.isValid(oldSession, token)) {
            Web.badRequest(resp, "Your form session expired. Please open the "
                    + "login page again.");
            return;
        }

        String identifier = req.getParameter("username");
        String password   = req.getParameter("password");
        String next       = sanitizeNext(req.getParameter("next"));

        // Server-side validation
        if (!Validation.login(identifier, password).isEmpty()) {
            renderForm(req, resp, identifier, next,
                    "<div class=\"msg msg-error\">Please enter your "
                  + "username/email and password.</div>");
            return;
        }

        try {
            User user = authService.login(identifier, password);

            if (user == null) {
                // FR-08: "Failed ... login attempts." Actor NULL hai kyunki
                // hum nahi jaante kisne try kiya.
                auditService.userLoginFailed(identifier, req.getRemoteAddr());

                // FR-09: "Repeated failed login attempts." AUDIT PEHLE,
                // detection baad me - warna count me yeh attempt aata
                // hi nahi aur flag ek attempt late banta. Threshold tak
                // yeh kuch nahi karta (ek-do miss normal hai).
                suspiciousService.checkRepeatedFailedLogins(identifier,
                        req.getRemoteAddr());

                renderForm(req, resp, identifier, next,
                        "<div class=\"msg msg-error\">Invalid credentials. "
                      + "Please try again.</div>");
                return;
            }

            // ===== SESSION FIXATION DEFENCE =====
            oldSession = SessionUtil.peek(req);
            if (oldSession != null) {
                oldSession.invalidate();   // purana session udao
            }
            HttpSession fresh = SessionUtil.session(req);   // naya banao
            SessionUtil.storeUser(fresh, user);             // data daalo

            // FR-08: "Successful ... login attempts." Session ban chuka
            // hai aur user id available hai - abhi likho, warna
            // redirect ke baad yeh request khatam ho jaati.
            auditService.userLogin(user.getId(), req.getRemoteAddr());

            // AuthFilter ne jo bheja tha wahi page (warna /polls)
            Web.redirect(resp, req.getContextPath() + next);

        } catch (Exception e) {
            log("Login failed", e);
            renderForm(req, resp, identifier, next,
                    "<div class=\"msg msg-error\">Login could not be completed. "
                  + "Please try again.</div>");
        }
    }

    /**
     * <b>Open-redirect attack rokna.</b>
     *
     * <p>Agar <code>next</code> ko bina check ke use kar lete aur attacker
     * <code>?next=https://evil.com</code> bhej de, to login ke baad user
     * <b>evil.com</b> par redirect ho jaata - phishing.</p>
     *
     * <p>Sirf internal path allow karte hain: shuruwat <code>/</code> se aur
     * <code>//</code> ya <code>http</code> nahi.</p>
     */
    private String sanitizeNext(String next) {
        if (next == null || next.isEmpty()) {
            return "/polls";
        }
        if (!next.startsWith("/") || next.startsWith("//") || next.contains("://")) {
            return "/polls";   // suspicious - safe default
        }
        return next;
    }

    /** Login form dobara dikhata hai. */
    private void renderForm(HttpServletRequest req, HttpServletResponse resp,
                            String identifier, String next, String noticeHtml)
            throws IOException {
        HttpSession session = SessionUtil.session(req);
        Map<String, String> model = Web.model(
                "ctx",           req.getContextPath(),
                "next",          next,
                "csrf",         CsrfUtil.token(session),
                "username",     Validation.trim(identifier) == null ? "" : Validation.trim(identifier),
                "errors_html",  noticeHtml
        );
        Web.html(resp, Template.render(getServletContext(), "login.html", model));
    }
}
