package com.polling.util;

import jakarta.servlet.ServletContext;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;

/**
 * Chhota HTML template renderer.
 *
 * <h2>Problem</h2>
 * Hum plain HTML + CSS use kar rahe hain (JSP nahi). Lekin forms ko
 * <b>dynamic</b> chahiye: CSRF token, error messages, purane values.
 *
 * <h2>Solution</h2>
 * Pages <code>WEB-INF/pages/</code> me rakhte hain (public se hidden) aur
 * unme placeholders hote hain:
 * <pre>
 *   &lt;input name="username" value="{{username}}"&gt;
 *   &lt;div class="msg-error"&gt;{{errors_html}}&lt;/div&gt;
 * </pre>
 * Servlet model map bhejta hai, Template placeholders replace kar deta hai.
 *
 * <h2>Why WEB-INF/pages?</h2>
 * WEB-INF ke andar ki files browser directly nahi khool sakta. Agar
 * register.html root me hoti to <code>/register.html</code> se koi bhi
 * khulta (aur unrendered <code>{{csrf}}</code> dikhta).
 *
 * <h2>Security: XSS-safe by default</h2>
 * Har value <b>escape</b> hoti hai. Sirf jahan saaf-saaf HTML chahiye
 * (jaise error list) wahan key ka naam <code>_html</code> se rakho -
 * tabhi wo raw jaati hai. Yeh "secure by default" design hai:
 * bhoolna impossible, jaan boojh karna obvious.
 *
 * <h2>Yeh JSP kyun nahi?</h2>
 * PRD stack me JSP ka naam nahi hai. Yeh ~60 lines ka approach wahi kaam
 * karta hai aur samajhna aasan hai.
 */
public final class Template {

    /** Placeholder prefix/suffix: {{key}} */
    private static final String OPEN  = "{{";
    private static final String CLOSE = "}}";

    /** Pages isi folder me hain (publicly inaccessible). */
    public static final String PAGE_DIR = "/WEB-INF/pages/";

    private Template() {
    }

    /**
     * Page render karta hai.
     *
     * @param ctx      ServletContext (file read karne ke liye)
     * @param pageName jaise <code>"register.html"</code>
     * @param model    placeholder values; null allowed
     * @return final HTML string - browser ko bhej do
     * @throws IOException agar file missing ya read na ho
     */
    public static String render(ServletContext ctx, String pageName,
                                Map<String, String> model) throws IOException {
        String html = load(ctx, pageName);
        if (model == null || model.isEmpty()) {
            return html;
        }
        for (Map.Entry<String, String> e : model.entrySet()) {
            String key = e.getKey();
            String value = e.getValue() == null ? "" : e.getValue();

            // "_html" suffix = caller already escaped (or intentionally raw HTML)
            boolean raw = key.endsWith("_html");
            String replacement = raw ? value : Escaper.html(value);

            html = html.replace(OPEN + key + CLOSE, replacement);
            // "_html" key ke liye plain key bhi replace karo (flexibility)
            if (raw) {
                String plainKey = key.substring(0, key.length() - 5);
                html = html.replace(OPEN + plainKey + CLOSE, replacement);
            }
        }
        return html;
    }

    /** File padhta hai; missing ho to clear error. */
    private static String load(ServletContext ctx, String pageName) throws IOException {
        String path = PAGE_DIR + pageName;
        try (InputStream in = ctx.getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("Template not found: " + path
                        + " (is file ko WEB-INF/pages/ me rakho)");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Khali model - kuch placeholders nahi badalne. */
    public static Map<String, String> none() {
        return Collections.emptyMap();
    }
}
