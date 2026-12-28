package com.polling.controller;

import com.polling.dao.UserDao;
import com.polling.model.User;
import com.polling.service.AuditService;
import com.polling.service.AuthService;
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
 * FR-01 User Registration.
 *
 * <h2>Flow</h2>
 * <pre>
 *  GET  /register  ->  form dikhao (CSRF token ke saath)
 *  POST /register  ->  validate -> hash -> insert -> redirect /login
 * </pre>
 *
 * <h2>Why two doGet/doPost?</h2>
 * HTTP ke rules: GET = sirf data lo (kuch mat badlo), POST = data bhejo aur
 * state change karo. Register POST hi hona chahiye kyunki yeh DB me row
 * banata hai.
 */
@WebServlet(name = "RegisterServlet", urlPatterns = {"/register"})
public class RegisterServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    private transient AuthService authService;
    private transient AuditService auditService;

    /** Tomcat servlet banate hi ek baar call karta hai. */
    @Override
    public void init() {
        authService = new AuthService();
        auditService = new AuditService();
    }

    /** GET = registration form dikhana. */
    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        // Already logged-in hai to registration ki zaroorat nahi
        if (SessionUtil.isLoggedIn(req)) {
            Web.redirect(resp, req.getContextPath() + "/polls");
            return;
        }

        HttpSession session = SessionUtil.session(req);
        Map<String, String> model = Web.model(
                "ctx",       req.getContextPath(),
                "csrf",     CsrfUtil.token(session),
                "username", "",
                "email",    "",
                "errors_html", ""
        );
        Web.html(resp, Template.render(getServletContext(), "register.html", model));
    }

    /**
     * POST = actual registration.
     *
     * <h2>Steps</h2>
     * <ol>
     *   <li>CSRF token verify - pehle, sabse aage (cheap check pehle)</li>
     *   <li>Validation errors -> form wapas, sabhi errors ek saath</li>
     *   <li>AuthService.register() -> hash + insert</li>
     *   <li>Success -> redirect /login?registered=1</li>
     * </ol>
     */
    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        req.setCharacterEncoding("UTF-8");
        HttpSession session = SessionUtil.session(req);

        // ---- CSRF check (har POST par, bina exception ke) ----
        String token = req.getParameter(CsrfUtil.PARAM);
        if (!CsrfUtil.isValid(session, token)) {
            Web.badRequest(resp, "Your form session expired. Please open the "
                    + "page again and resubmit.");
            return;
        }

        String username = req.getParameter("username");
        String email    = req.getParameter("email");
        String password = req.getParameter("password");
        String confirm  = req.getParameter("confirm");

        try {
            User user = authService.register(username, email, password, confirm);

            // Success! Ab login page par message ke saath bhejo.
            // (Post/Redirect/Get - back button se form dobara submit nahi hoga)
            if (user != null && user.getId() > 0) {
                // FR-08: "User registration." Actor yahan milta hai - naya
                // user id hi hai. Yeh entry audit log ki PEHLI line hoti
                // hai, isliye iske bina baaki chain ka order hi toot jaata.
                auditService.userRegistered(user.getId(), req.getRemoteAddr());

                Web.redirect(resp, req.getContextPath() + "/login?registered=1");
                return;
            }

        } catch (AuthService.ValidationException ve) {
            // Inputs galat the - form wapas dikhao, SAARE errors ke saath
            renderForm(req, resp, username, email, ve.getErrors());
            return;

        } catch (UserDao.DuplicateUserException de) {
            List<String> errors = new ArrayList<>();
            errors.add(de.getMessage());
            renderForm(req, resp, username, email, errors);
            return;

        } catch (Exception e) {
            // Secure error handling: detail sirf server log me.
            log("Registration failed", e);
            List<String> errors = new ArrayList<>();
            errors.add("Registration could not be completed. Please try again.");
            renderForm(req, resp, username, email, errors);
        }
    }

    /** Form dobara dikhata hai - purane values + errors ke saath. */
    private void renderForm(HttpServletRequest req, HttpServletResponse resp,
                            String username, String email, List<String> errors)
            throws IOException {

        HttpSession session = SessionUtil.session(req);
        Map<String, String> model = Web.model(
                "ctx",         req.getContextPath(),
                "csrf",         CsrfUtil.token(session),
                "username",     Validation.trim(username) == null ? "" : Validation.trim(username),
                "email",        Validation.trim(email) == null ? "" : Validation.trim(email),
                "errors_html",  renderErrors(errors)
        );
        Web.html(resp, Template.render(getServletContext(), "register.html", model));
    }

    /** Error list -> escaped HTML. */
    private String renderErrors(List<String> errors) {
        if (errors == null || errors.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("<ul class=\"error-list\">");
        for (String e : errors) {
            sb.append("<li>").append(Escaper.html(e)).append("</li>");
        }
        return sb.append("</ul>").toString();
    }
}
