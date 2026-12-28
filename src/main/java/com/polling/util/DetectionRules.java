package com.polling.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * <b>FR-09: "Use configurable detection rules"</b> (Stage 12).
 *
 * <h2>Yeh class kya padhti hai</h2>
 * <pre>config/detection-rules.properties</pre>
 * (project root me, git me tracked - isme koi secret nahi). Uske keys:
 * <pre>
 *   detection.enabled=true|false          master switch
 *   unauthorized.admin.access=true|false  /admin/* probe par flag
 *   failed.logins.threshold=N             N failed logins = flag
 *   failed.logins.window.minutes=M        N kitne minute me
 * </pre>
 *
 * <h2>Restart ke bina kyun badal jaati hai</h2>
 * Har accessor sirf itna karta hai: file ka <code>lastModified</code>
 * time dekho, badla hai to dobara load karo. Isliye:
 * <ul>
 *   <li>Threshold kam karke turant test kar sakte ho (Stage 12 test
 *       aisa hi karta hai)</li>
 *   <li>Production me bina redeploy ke rule tweak ho jaate hain</li>
 *   <li>File unchanged ho to <b>koi I/O nahi</b> - sirf ek
 *       <code>Files.getLastModifiedTime</code> (nanoseconds), har
 *       request par acceptable</li>
 * </ul>
 *
 * <h2>Fail-safe defaults</h2>
 * File missing hai? Koi value kharab hai (abc likha ho)? To <b>default</b>
 * value use hoti hai - detection kabhi <i>chupke se</i> band nahi
 * hoti. Galti se file delete ho jaaye to system waise chalta rahega,
 * bas rules editable nahi rahenge. (Detection OFF karna ek
 * <i>decision</i> hai - woh sirf <code>detection.enabled=false</code>
 * se ho sakta hai, kharab file se nahi.)
 *
 * <h2>Thread safety</h2>
 * Servlet requests parallel aati hain. Values <code>volatile</code>
 * hain aur reload <code>synchronized</code> hai: do thread saath me
 * reload karein to bhi sirf ek baar file padhi jaati hai, aur readers
 * ko hamesha kisi na kisi poori state ka value milta hai (kabhi
 * <code>threshold=5</code> aur <code>window</code> aadha purana nahi).
 */
public final class DetectionRules {

    private static final Logger LOG =
            Logger.getLogger(DetectionRules.class.getName());

    /** Path override (test ya deployment ke liye). */
    public static final String PROPERTY_PATH = "polling.detection.rules";

    /** Project root se relative - yahi Tomcat ka working dir hai. */
    public static final String DEFAULT_PATH = "config/detection-rules.properties";

    /* ---- Defaults (file padhi na jayein to yahi chalte hain) ---- */
    private static final boolean DEF_ENABLED        = true;
    private static final boolean DEF_UNAUTH_ADMIN   = true;
    private static final int     DEF_THRESHOLD      = 5;
    private static final int     DEF_WINDOW_MINUTES = 15;

    /* Clamps - kharab value ko bounded rakhte hain. */
    private static final int MIN_THRESHOLD = 1;
    private static final int MAX_THRESHOLD = 10_000;
    private static final int MIN_WINDOW    = 1;
    private static final int MAX_WINDOW    = 24 * 60;

    private static final DetectionRules INSTANCE = new DetectionRules();

    private final Path path;

    /** File ki last seen mtime; -1 = file thi hi nahi. */
    private long loadedMtime = Long.MIN_VALUE;

    private volatile boolean enabled;
    private volatile boolean unauthorizedAdminAccess;
    private volatile int failedLoginThreshold;
    private volatile int failedLoginWindowMinutes;

    private DetectionRules() {
        String override = System.getProperty(PROPERTY_PATH);
        this.path = Paths.get(override == null || override.isEmpty()
                ? DEFAULT_PATH : override);
        refresh(true);
    }

    public static DetectionRules get() {
        return INSTANCE;
    }

    /* ==========================================================
     *  Accessors - har ek file ka mtime check karta hai
     * ========================================================== */

    /** Master switch. */
    public boolean isEnabled() {
        refresh(false);
        return enabled;
    }

    /** Normal user ke /admin/* probe par flag banana? */
    public boolean flagUnauthorizedAdmin() {
        refresh(false);
        return enabled && unauthorizedAdminAccess;
    }

    /** Kitni failed login par REPEATED_FAILED_LOGIN flag (>= 1). */
    public int failedLoginThreshold() {
        refresh(false);
        return failedLoginThreshold;
    }

    /** Sliding window kitne minute ka hai (>= 1). */
    public int failedLoginWindowMinutes() {
        refresh(false);
        return failedLoginWindowMinutes;
    }

    /** Aaj tak kaunsi file use hui (test + logging ke liye). */
    public String sourcePath() {
        return path.toString();
    }

    /* ==========================================================
     *  Reload logic
     * ========================================================== */

    /**
     * File badli hai to values dobara padhta hai.
     *
     * @param force true = file ka mtime dekhe bina hi (sirf
     *        construction par)
     */
    private synchronized void refresh(boolean force) {
        long mtime = modifiedTime();
        if (!force && mtime == loadedMtime) {
            return;   // unchanged - yahan hi 99.99% requests rukti hain
        }
        loadedMtime = mtime;

        Properties props = new Properties();
        if (mtime >= 0) {
            try (InputStream in = Files.newInputStream(path)) {
                props.load(in);
            } catch (IOException e) {
                LOG.warning("Could not read " + path + " - using defaults: "
                        + e.getMessage());
                props = new Properties();
            }
        }

        boolean wasEnabled = enabled;
        enabled            = bool(props, "detection.enabled", DEF_ENABLED);
        unauthorizedAdminAccess =
                bool(props, "unauthorized.admin.access", DEF_UNAUTH_ADMIN);
        failedLoginThreshold = clamp(intOf(props, "failed.logins.threshold",
                DEF_THRESHOLD), MIN_THRESHOLD, MAX_THRESHOLD);
        failedLoginWindowMinutes = clamp(intOf(props,
                "failed.logins.window.minutes", DEF_WINDOW_MINUTES),
                MIN_WINDOW, MAX_WINDOW);

        if (!wasEnabled || loadedMtime == Long.MIN_VALUE || force) {
            LOG.info("Detection rules from " + path
                    + (mtime < 0 ? " (missing - defaults active)" : "")
                    + ": enabled=" + enabled
                    + " unauthorizedAdmin=" + unauthorizedAdminAccess
                    + " failedLoginThreshold=" + failedLoginThreshold
                    + " windowMin=" + failedLoginWindowMinutes);
        } else {
            LOG.info("Detection rules RELOADED from " + path
                    + ": enabled=" + enabled
                    + " failedLoginThreshold=" + failedLoginThreshold
                    + " windowMin=" + failedLoginWindowMinutes);
        }
    }

    /** -1 = file nahi hai (ya access nahi). */
    private long modifiedTime() {
        try {
            return Files.exists(path)
                    ? Files.getLastModifiedTime(path).toMillis()
                    : -1L;
        } catch (IOException e) {
            return -1L;
        }
    }

    private static boolean bool(Properties p, String key, boolean def) {
        String v = p.getProperty(key);
        if (v == null) {
            return def;
        }
        v = v.trim().toLowerCase();
        if (v.equals("true") || v.equals("yes") || v.equals("on")
                || v.equals("1")) {
            return true;
        }
        if (v.equals("false") || v.equals("no") || v.equals("off")
                || v.equals("0")) {
            return false;
        }
        LOG.warning("Bad boolean for " + key + ": '" + v + "' - using " + def);
        return def;
    }

    private static int intOf(Properties p, String key, int def) {
        String v = p.getProperty(key);
        if (v == null) {
            return def;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            LOG.warning("Bad number for " + key + ": '" + v + "' - using "
                    + def);
            return def;
        }
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
