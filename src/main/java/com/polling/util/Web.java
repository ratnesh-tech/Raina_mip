package com.polling.util;

import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Servlet responses bhejne ki common helper methods.
 *
 * <h2>Kyun?</h2>
 * Har servlet me <code>resp.setContentType("text/html; charset=UTF-8")</code>
 * aur <code>resp.getWriter()</code> likhna boring aur error-prone hai.
 * Ek jagah likho, har jagah use karo.
 */
public final class Web {

    private Web() {
    }

    /**
     * HTML response bhejta hai.
     *
     * <p><b>Security headers</b> (PRD NFR): browser ko extra protection
     * dete hain bina frontend badle.</p>
     */
    public static void html(HttpServletResponse resp, String body) throws IOException {
        resp.setStatus(HttpServletResponse.SC_OK);
        resp.setContentType("text/html; charset=UTF-8");
        resp.setCharacterEncoding("UTF-8");
        securityHeaders(resp);
        resp.getWriter().write(body);
    }

    /**
     * 302 redirect - "kaam ho gaya, ab yahan jao".
     *
     * <p><b>PRG pattern (Post/Redirect/Get):</b> Form submit hone ke baad
     * redirect karna <i>zaroori</i> hai. Warna browser ka back button
     * form ko dobara submit kar dega (duplicate vote!).</p>
     */
    public static void redirect(HttpServletResponse resp, String location)
            throws IOException {
        securityHeaders(resp);
        resp.setStatus(HttpServletResponse.SC_FOUND);
        resp.setHeader("Location", location);
    }

    /**
     * 403 Forbidden - unauthorized access (galat role).
     *
     * <p><b>Yahan body kyun chhoti hai:</b> web.xml me
     * <code>403 -&gt; /403.html</code> mapped hai. Container response
     * commit hone se pehle aapki body ko hata kar wahi page lagata hai,
     * isliye neeche ka HTML sirf <b>fallback</b> hai (agar kabhi wo
     * mapping hata di jaaye to user ko khali page na dikhe).</p>
     *
     * <p>Status + security headers hum khud set karte hain - filter ke
     * level par bhi 403 aata hai aur headers milne chahiye.</p>
     */
    public static void forbidden(HttpServletResponse resp) throws IOException {
        resp.setStatus(HttpServletResponse.SC_FORBIDDEN);
        resp.setContentType("text/html; charset=UTF-8");
        securityHeaders(resp);
        resp.getWriter().write(
                "<!DOCTYPE html><html><head><meta charset=\"UTF-8\">"
              + "<title>403 Access Denied</title>"
              + "<link rel=\"stylesheet\" href=\"/secure-polling/css/style.css\">"
              + "</head><body class=\"page-error\"><main class=\"container error-box\">"
              + "<h1>Access Denied</h1>"
              + "<p>You do not have permission to view this page.</p>"
              + "<a class=\"btn btn-primary\" href=\"/secure-polling/\">Back to Home</a>"
              + "</main></body></html>");
    }

    /** 400 Bad Request - galat input (server ko pata hai kya bigda). */
    public static void badRequest(HttpServletResponse resp, String message)
            throws IOException {
        statusPage(resp, HttpServletResponse.SC_BAD_REQUEST,
                "⚠️ Bad Request", message, "");
    }

    /**
     * Kisi bhi status ka chhota error page, context path ke saath.
     *
     * <p>Yeh {@link #badRequest} ka general form hai. Vote rejection
     * (Stage 8) ko 409/400/404 chahiye tha, aur har jagah "Back to
     * polls" link chahiye tha - isliye ctx parameter liya. Puri tarah
     * escaped output: message user input ho sakta hai (nahi, yahan to
     * hamare constants hain, par bhool jaane par bhi safe).</p>
     *
     * @param ctx request ka context path, e.g. <code>/secure-polling</code>;
     *            empty ho to Home link "/"
     */
    public static void statusPage(HttpServletResponse resp, int status,
                                  String heading, String message, String ctx)
            throws IOException {
        String home = (ctx == null || ctx.isEmpty()) ? "/" : ctx + "/";
        resp.setStatus(status);
        resp.setContentType("text/html; charset=UTF-8");
        securityHeaders(resp);
        resp.getWriter().write(
                "<!DOCTYPE html><html><head><meta charset=\"UTF-8\"><title>"
              + status + "</title>"
              + "<link rel=\"stylesheet\" href=\"" + Escaper.attr(home)
              + "css/style.css\">"
              + "</head><body class=\"page-error\"><main class=\"container error-box\">"
              + "<h1>" + Escaper.html(heading) + "</h1><p class=\"msg msg-error\">"
              + Escaper.html(message) + "</p>"
              + "<a class=\"btn btn-primary\" href=\"" + Escaper.attr(home)
              + "polls\">Back to polls</a>"
              + "</main></body></html>");
    }

    /**
     * Browser ko extra security dene wale headers.
     *
     * <ul>
     *   <li><code>X-Content-Type-Options: nosniff</code> - browser MIME
     *       guess na kare (image ko script execute na kare)</li>
     *   <li><code>X-Frame-Options: DENY</code> - aapki page kisi aur ke
     *       iframe me na aaye (clickjacking)</li>
     *   <li><code>Referrer-Policy</code> - URL leak na ho</li>
     *   <li><code>Content-Security-Policy</code> - inline script block,
     *       sabse strong XSS defence</li>
     * </ul>
     */
    public static void securityHeaders(HttpServletResponse resp) {
        resp.setHeader("X-Content-Type-Options", "nosniff");
        resp.setHeader("X-Frame-Options", "DENY");
        resp.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
        resp.setHeader("Content-Security-Policy",
                "default-src 'self'; img-src 'self' data:; "
              + "style-src 'self' 'unsafe-inline'; script-src 'self'");
    }

    /** Model map banane ka chhota helper - readable code ke liye. */
    public static Map<String, String> model(Object... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1] == null ? "" : String.valueOf(kv[i + 1]));
        }
        return m;
    }
}
