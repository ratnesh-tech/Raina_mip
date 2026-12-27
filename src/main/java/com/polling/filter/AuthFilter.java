package com.polling.filter;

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
 * <b>FR-02: Restrict unauthorized access.</b>
 *
 * <h2>Filter kya hota hai?</h2>
 * Servlet se <b>pehle</b> chalne wala checkpoint. Har request jo in paths par
 * aati hai, pehle yahan se guzarti hai:
 * <pre>
 *   Browser --HTTP--> [ AuthFilter ] --OK--> [ VoteServlet ]
 *                          |
 *                          +-- not logged in --> 302 /login (servlet kabhi nahi chalta)
 * </pre>
 *
 * <h2>Why a separate Filter?</h2>
 * Agar har servlet me <code>if (!isLoggedIn()) redirect</code> likhna pade
 * to ek bhi servlet bhool jaye = hole. Filter me <b>ek jagah</b> likha,
 * poore app par lagu.
 *
 * <h2>Role-based access control</h2>
 * Yeh filter sirf <b>login</b> maangta hai - user ho ya admin, dono aage
 * badh sakte hain (admin ko results/audit dekhne hote hain - FR-03/FR-08).
 *
 * Admin-only pages par alag {@link AdminFilter} chalta hai, jisme
 * <b>ROLE_ADMIN</b> required hai. Is tarah:
 * <pre>
 *   /polls   → AuthFilter   (login chahiye, koi bhi role)
 *   /admin/* → AdminFilter  (ADMIN role chahiye - normal user ko 403)
 * </pre>
 * Normal user admin page nahi khol sakta, aur bina login ke koi bhi
 * nahi khol sakta.
 */
@WebFilter(filterName = "AuthFilter", urlPatterns = {
        "/polls", "/polls/*",
        "/vote",  "/vote/*",
        "/history", "/history/*",
        "/results", "/results/*"
})
public class AuthFilter implements Filter {

    @Override
    public void init(FilterConfig filterConfig) {
        System.out.println("[AuthFilter] registered");
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response,
                         FilterChain chain) throws IOException, ServletException {

        HttpServletRequest  req  = (HttpServletRequest) request;
        HttpServletResponse resp = (HttpServletResponse) response;

        if (SessionUtil.isAuthenticated(req)) {
            // Logged-in hai (user ya admin) -> aage badho (agla servlet call hoga)
            chain.doFilter(request, response);
            return;
        }

        // Not logged-in -> servlet ko kabhi mat chalao, wapas bhej do.
        //
        // "next" parameter me current page + uski query string bhejte hain
        // taaki login ke baad user wahin wapas aaye jahan tha.
        String path = req.getRequestURI().substring(req.getContextPath().length());
        if (path == null || path.isEmpty()) {
            path = "/polls";
        }
        String query = req.getQueryString();
        String next = (query == null || query.isEmpty())
                ? path
                : path + "?" + query;

        StringBuilder target = new StringBuilder(req.getContextPath())
                .append("/login?next=")
                .append(java.net.URLEncoder.encode(next,
                        java.nio.charset.StandardCharsets.UTF_8));

        resp.setStatus(HttpServletResponse.SC_FOUND);
        resp.setHeader("Location", target.toString());
        resp.setContentType("text/html; charset=UTF-8");
        Web.securityHeaders(resp);
        resp.getWriter().write(
                "<!DOCTYPE html><html><head><meta charset=\"UTF-8\">"
              + "<title>Redirecting to login</title>"
              + "<link rel=\"stylesheet\" href=\"" + req.getContextPath()
              + "/css/style.css\"></head><body class=\"page-error\">"
              + "<main class=\"container error-box\"><h1>🔒 Login required</h1>"
              + "<p>Please log in to continue.</p>"
              + "<p><a class=\"btn btn-primary\" href=\""
              + Escaper.attr(target.toString()) + "\">Go to Login</a></p>"
              + "</main></body></html>");
    }
}
