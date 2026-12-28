package com.polling.filter;

import com.polling.service.SuspiciousService;
import com.polling.util.Escaper;
import com.polling.util.SessionUtil;
import com.polling.util.Web;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/**
 * <b>FR-03: Enforce role-based access control / Protect administrative
 * operations.</b>
 *
 * <h2>Do filters, do alag zaamne</h2>
 * <pre>
 *   AuthFilter   →  /polls /vote /history /results   (koi bhi LOGGED-IN ho)
 *   AdminFilter  →  /admin/*                          (sirf ROLE_ADMIN)
 * </pre>
 *
 * <h2>Yeh filter 3 cheezein karta hai</h2>
 * <ol>
 *   <li><b>Anonymous</b> (koi session hi nahi) → 302 <code>/admin/login</code>.
 *       Isse /admin/login khud filter me nahi phasta.</li>
 *   <li><b>Normal user logged-in hai</b> → <b>403 Forbidden</b>.
 *       Yahi FR-02 ka last bullet hai:
 *       <i>"Prevent users from accessing administrator pages."</i>
 *       Redirect nahi, seedha 403 - galat role ka user wapas bhi na
 *       aaye. Saath hi <b>FR-09</b> ka
 *       <code>UNAUTHORIZED_ADMIN_ACCESS</code> flag bhi jaata hai
 *       (Stage 12) - TC-16 part 3 isi ko maangta hai.</li>
 *   <li><b>Admin logged-in hai</b> → aage badho.</li>
 * </ol>
 *
 * <h2>Kyun Filter and not har servlet me check?</h2>
 * Ek jagah likha, poore /admin/* par lagu. Koi naya admin servlet add karo
 * to protection <b>automatically</b> mil jaati hai - bhoolna impossible.
 *
 * <h2>Deny-by-default</h2>
 * URL patterns me <code>/admin/*</code> hai. Koi bhi future admin page
 * iske neeche aayega aur <b>bina soche</b> protected hoga. Agar humne
 * patterns me sirf aaj ke pages likhe hote to naya page by-default
 * <b>open</b> rehta - classic mistake.
 */
@WebFilter(filterName = "AdminFilter", urlPatterns = {"/admin/*"})
public class AdminFilter implements Filter {

    private transient SuspiciousService suspiciousService;

    @Override
    public void init(FilterConfig filterConfig) {
        suspiciousService = new SuspiciousService();
        System.out.println("[AdminFilter] registered");
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response,
                         FilterChain chain) throws IOException, ServletException {

        HttpServletRequest  req  = (HttpServletRequest) request;
        HttpServletResponse resp = (HttpServletResponse) response;

        String path = req.getRequestURI().substring(req.getContextPath().length());

        // 1. Login page khud protected nahi - warna login ho hi nahi paayega.
        if (path.startsWith("/admin/login")) {
            chain.doFilter(request, response);
            return;
        }

        // 2. Admin hai -> aage badho.
        if (SessionUtil.isAdmin(req)) {
            chain.doFilter(request, response);
            return;
        }

        // 3. Normal user logged-in hai -> 403 (role hi galat hai) +
        //    FR-09 flag. Response PEHLE jaata hai - logging kabhi
        //    403 ko delay ya fail nahi kar sakti (suspiciousService
        //    khud fail-silent hai, phir bhi order mehfooz).
        if (SessionUtil.isAuthenticated(req)) {
            Web.forbidden(resp);
            flagUnauthorizedAdmin(req, path);
            return;
        }

        // 4. Anonymous -> admin login par bhejo (next ke saath).
        String query = req.getQueryString();
        String next = (query == null || query.isEmpty()) ? path : path + "?" + query;
        String target = req.getContextPath() + "/admin/login?next="
                + java.net.URLEncoder.encode(next,
                        java.nio.charset.StandardCharsets.UTF_8);

        resp.setStatus(HttpServletResponse.SC_FOUND);
        resp.setHeader("Location", target);
        resp.setContentType("text/html; charset=UTF-8");
        Web.securityHeaders(resp);
        resp.getWriter().write(
                "<!DOCTYPE html><html><head><meta charset=\"UTF-8\">"
              + "<title>Redirecting to admin login</title>"
              + "<link rel=\"stylesheet\" href=\"" + req.getContextPath()
              + "/css/style.css\"></head><body class=\"page-error\">"
              + "<main class=\"container error-box\"><h1>🛡️ Admin access required</h1>"
              + "<p>Please sign in with an administrator account.</p>"
              + "<p><a class=\"btn btn-primary\" href=\""
              + Escaper.attr(target) + "\">Go to Admin Login</a></p>"
              + "</main></body></html>");
    }

    /**
     * FR-09 / TC-16 part 3: normal user ke /admin/* probe par
     * <code>UNAUTHORIZED_ADMIN_ACCESS</code> row.
     *
     * <p>Sirf logged-in normal user par - anonymous to 302 hota hai
     * aur woh normal hai (upar comment). Yeh method kabhi exception
     * aage nahi badhta: 403 pehle hi chala gaya, ab sirf audit ho
     * raha hai.</p>
     */
    private void flagUnauthorizedAdmin(HttpServletRequest req, String path) {
        try {
            suspiciousService.checkUnauthorizedAdmin(
                    SessionUtil.userId(req), path, req.getRemoteAddr());
        } catch (Exception e) {
            // 403 already sent. Yahan failure sirf ek missing row hai.
            System.err.println("[AdminFilter] unauthorized-access flag failed: "
                    + e.getMessage());
        }
    }
}
