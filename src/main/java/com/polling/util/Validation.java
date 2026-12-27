package com.polling.util;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Server-side input validation (PRD NFR: "Server-side validation").
 *
 * <h2>Kyun server par?</h2>
 * Client-side (HTML <code>required</code>, <code>pattern</code>) sirf
 * <b>honest users</b> ke liye hai. Attacker HTML me se attributes hata ke
 * koi bhi request bhej sakta hai. Isliye <b>final check</b> hamesha Java me.
 *
 * <h2>Design</h2>
 * Ek validator har field check karta hai aur <b>saare</b> errors ek saath
 * collect karta hai - user ko ek-ek karke error dekhne ki zaroorat nahi.
 */
public final class Validation {

    /* ---- Patterns ---- */
    // 3-30 chars: letter, digit, underscore. Username me space/special nahi.
    private static final Pattern USERNAME =
            Pattern.compile("^[A-Za-z0-9_]{3,30}$");

    // Practical email pattern - RFC 5322 ka poora regex unreadable hota hai.
    private static final Pattern EMAIL =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    /** Password: kam se kam 8 char, ek letter OR ek digit. */
    private static final int MIN_PASSWORD = 8;
    private static final int MAX_PASSWORD = 128;   // bcrypt 72 ke baad cut karta hai; PBKDF2 nahi, phir bhi limit rakhi

    private Validation() {
    }

    /**
     * Poora registration form validate karta hai.
     *
     * @return list of human-readable errors; <b>khali list = sab valid</b>
     */
    public static List<String> register(String username, String email,
                                        String password, String confirm) {
        List<String> errors = new ArrayList<>();

        if (isBlank(username)) {
            errors.add("Username is required.");
        } else if (!USERNAME.matcher(username.trim()).matches()) {
            errors.add("Username must be 3-30 characters and may only contain "
                     + "letters, numbers and underscore.");
        }

        if (isBlank(email)) {
            errors.add("Email is required.");
        } else if (!EMAIL.matcher(email.trim()).matches()) {
            errors.add("Please enter a valid email address.");
        }

        if (isBlank(password)) {
            errors.add("Password is required.");
        } else {
            if (password.length() < MIN_PASSWORD) {
                errors.add("Password must be at least " + MIN_PASSWORD + " characters.");
            }
            if (password.length() > MAX_PASSWORD) {
                errors.add("Password must be at most " + MAX_PASSWORD + " characters.");
            }
            if (!hasLetter(password) && !hasDigit(password)) {
                errors.add("Password must contain at least one letter and one digit.");
            }
        }

        if (!isBlank(confirm) && !password.equals(confirm)) {
            errors.add("Passwords do not match.");
        }

        return errors;
    }

    /** Login form validation - kam strict (purana account bhi chalna chahiye). */
    public static List<String> login(String identifier, String password) {
        List<String> errors = new ArrayList<>();
        if (isBlank(identifier)) {
            errors.add("Email or username is required.");
        }
        if (isBlank(password)) {
            errors.add("Password is required.");
        }
        return errors;
    }

    /**
     * Poll form validation (Stage 7).
     *
     * @param optionTexts kam se kam 2 options chahiye
     */
    public static List<String> poll(String title, String description,
                                    List<String> optionTexts) {
        List<String> errors = new ArrayList<>();

        if (isBlank(title)) {
            errors.add("Poll title is required.");
        } else if (title.trim().length() > 200) {
            errors.add("Poll title must be 200 characters or fewer.");
        }

        if (description != null && description.length() > 2000) {
            errors.add("Description must be 2000 characters or fewer.");
        }

        if (optionTexts == null || optionTexts.size() < 2) {
            errors.add("A poll needs at least two options.");
        } else {
            int filled = 0;
            for (String o : optionTexts) {
                if (!isBlank(o)) {
                    filled++;
                    if (o.trim().length() > 200) {
                        errors.add("Each option must be 200 characters or fewer.");
                        break;
                    }
                }
            }
            if (filled < 2) {
                errors.add("Please provide at least two non-empty options.");
            }
        }
        return errors;
    }

    /* ---------- helpers ---------- */

    public static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /** Trims karta hai agar non-null ho. */
    public static String trim(String s) {
        return s == null ? null : s.trim();
    }

    private static boolean hasLetter(String s) {
        for (char c : s.toCharArray()) {
            if (Character.isLetter(c)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasDigit(String s) {
        for (char c : s.toCharArray()) {
            if (Character.isDigit(c)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Errors ko ek HTML list me badal deta hai (XSS-safe, Escaper use hota hai).
     */
    public static String toHtml(List<String> errors) {
        if (errors == null || errors.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("<ul class=\"error-list\">");
        for (String e : errors) {
            sb.append("<li>").append(Escaper.html(e)).append("</li>");
        }
        sb.append("</ul>");
        return sb.toString();
    }
}
