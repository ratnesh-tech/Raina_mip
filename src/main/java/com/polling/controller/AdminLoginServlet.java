package com.polling.controller;

import com.polling.model.Admin;
import com.polling.service.AdminAuthService;
import com.polling.service.AuditService;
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
 * <b>FR-03: "Implement a separate administrator login."</b>
 *
 * <h2>Yeh LoginServlet se kaise alag hai?</h2>
 * <ul>
 *   <li>URL <code>/admin/login</code> - alag page, alag branding.</li>
 *   <li><code>AdminAuthService</code> use karta hai, jo sirf
 *       <code>admins</code> table padhta hai. Ek user ka password yahan
 *       <b>kabhi</b> kaam nahi karega - bilkul alag credential store.</li>
 *   <li>Session me <code>ROLE_ADMIN</code> store hota hai
 *       ({@link SessionUtil#storeAdmin}).</li>
 *   <li>Success par redirect <code>/admin</code> par, <code>/polls</code> par nahi.</li>
 * </ul>
 *
 * <h2>Same defences as user login</h2>
 * <ol>
 *   <li><b>CSRF</b> - token check pehle (form kisi aur site se POST nahi
 *       kar sakta).</li>
 *   <li><b>Session fixation</b> - purana session invalidate, naya banao.</li>
 *   <li><b>Open redirect</b> - <code>next</code> sanitize, sirf internal path.</li>
 *   <li><b>Uniform error</b> - "Invalid credentials" - username galat ho
 *       ya password, message same (admin enumeration rokne ke liye).</li>
 * </ol>
 */
@WebServlet(name = "AdminLoginServlet", urlPatterns = {"/admin/login"})
public class AdminLoginServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    /**
     * FR-03 "Record important administrator activities": Stage 11 tak
     * yeh <b>server log</b> me record hai. Stage 11 me isko audit_logs
     * table me likha jaayega (AuditService), aur console message hata
     * diya jaayega.
     */
    private static final java.util.logging.Logger LOG =
            java.util.logging.Logger.getLogger(AdminLoginServlet.class.getName());

    private transient AdminAuthService adminAuthService;

    /** FR-03 last bullet: "Record important administrator activities." */
    private transient AuditService auditService;

    @Override
    public void init() {
        adminAuthService = new AdminAuthService();
        auditService = new AuditService();
    }

    /** GET = admin login form. */
    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        if (SessionUtil.isAdmin(req)) {
            Web.redirect(resp, req.getContextPath() + "/admin");
            return;
        }

        HttpSession session = SessionUtil.session(req);
        String next = sanitizeNext(req.getParameter("next"));

        Map<String, String> model = Web.model(
                "ctx",        req.getContextPath(),
                "next",       next,
                "csrf",       CsrfUtil.token(session),
                "username",   "",
                "errors_html", ""
        );
        Web.html(resp, Template.render(getServletContext(), "admin-login.html", model));
    }

    /** POST = admin credentials verify karke ROLE_ADMIN session banana. */
    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        req.setCharacterEncoding("UTF-8");

        // CSRF check PURANE session par (session fixation ke chakkar se pehle)
        HttpSession oldSession = SessionUtil.peek(req);
        String token = req.getParameter(CsrfUtil.PARAM);
        if (oldSession == null || !CsrfUtil.isValid(oldSession, token)) {
            Web.badRequest(resp, "Your form session expired. Please open the "
                    + "admin login page again.");
            return;
        }

        String username = req.getParameter("username");
        String password = req.getParameter("password");
        String next     = sanitizeNext(req.getParameter("next"));

        if (!Validation.login(username, password).isEmpty()) {
            renderForm(req, resp, username, next,
                    "<div class=\"msg msg-error\">Please enter your admin "
                  + "username and password.</div>");
            return;
        }

        try {
            Admin admin = adminAuthService.login(username, password);

            if (admin == null) {
                // FR-03 "record important administrator activities":
                // failed admin sign-in goes to audit_logs. actor is NULL
                // on purpose - we do not know WHICH admin (or whether it
                // was one) tried with this username.
                // Stage 12 turns repeated rows here into a flag.
                auditService.adminLoginFailed(
                        Validation.trim(username), req.getRemoteAddr());
                LOG.warning("[AdminLogin] failed sign-in attempt for username '"
                        + Validation.trim(username) + "' from " + req.getRemoteAddr());
                renderForm(req, resp, username, next,
                        "<div class=\"msg msg-error\">Invalid credentials. "
                      + "Please try again.</div>");
                return;
            }

            // ===== SESSION FIXATION DEFENCE (same as user login) =====
            oldSession = SessionUtil.peek(req);
            if (oldSession != null) {
                oldSession.invalidate();
            }
            HttpSession fresh = SessionUtil.session(req);
            SessionUtil.storeAdmin(fresh, admin.getId(), admin.getUsername());

            // FR-03 "record important administrator activities": successful
            // admin sign-in is audited with the real actor id.
            auditService.adminLogin(admin.getId(), true,
                    admin.getUsername(), req.getRemoteAddr());
            LOG.info("[AdminLogin] admin '" + admin.getUsername() + "' signed in");

            Web.redirect(resp, req.getContextPath() + next);

        } catch (Exception e) {
            log("Admin login failed", e);
            renderForm(req, resp, username, next,
                    "<div class=\"msg msg-error\">Login could not be "
                  + "completed. Please try again.</div>");
        }
    }

    /**
     * Open-redirect rokna - exactly same rule as LoginServlet.
     *
     * <p><b>Yahan extra care:</b> admin login ke baad <code>next</code>
     * par admin pages hi ja sakte hain. Hum phir bhi generic sanitize
     * karte hain + {@link AdminFilter} doosri line of defence hai.</p>
     */
    private String sanitizeNext(String next) {
        if (next == null || next.isEmpty()) {
            return "/admin";
        }
        if (!next.startsWith("/") || next.startsWith("//") || next.contains("://")) {
            return "/admin";   // suspicious - safe default
        }
        // Normal user ke login page par wapas mat bhejo - wahan admin
        // ka koi kaam nahi. Sirf /admin aur /admin/* hi allowed.
        // (startsWith("/admin") akela enough NAHI hai: "/admin-evil"
        //  bhi usse start hota - isliye boundary check.)
        if (!next.equals("/admin") && !next.startsWith("/admin/")) {
            return "/admin";
        }
        return next;
    }

    /** Form dobara dikhata hai (error ke saath). */
    private void renderForm(HttpServletRequest req, HttpServletResponse resp,
                            String username, String next, String noticeHtml)
            throws IOException {
        HttpSession session = SessionUtil.session(req);
        Map<String, String> model = Web.model(
                "ctx",         req.getContextPath(),
                "next",        next,
                "csrf",        CsrfUtil.token(session),
                "username",    Validation.trim(username) == null ? "" : Validation.trim(username),
                "errors_html", noticeHtml
        );
        Web.html(resp, Template.render(getServletContext(), "admin-login.html", model));
    }
}
