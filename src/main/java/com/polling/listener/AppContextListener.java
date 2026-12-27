package com.polling.listener;

import com.polling.util.DbConnection;
import com.polling.util.SchemaInitializer;

import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.annotation.WebListener;

import java.sql.Connection;
import java.sql.DatabaseMetaData;

/**
 * Application start hote hi database taiyaar karta hai.
 *
 * <h2>Yeh class kya karti hai</h2>
 * Tomcat WAR deploy karta hai &rarr; {@link #contextInitialized} call hota hai
 * &rarr; hum schema lagate hain aur connection verify karte hain.
 * Agar DB theek se open nahi hui to error log hota hai (aur app clearly
 * batata hai ki kya bigda).
 *
 * <h2>Why a Listener?</h2>
 * Har servlet me DB init karwana padta - galat approach.
 * ServletContextListener <b>ek hi baar</b> context start hone par chalta hai.
 *
 * <h2>@WebListener</h2>
 * Annotation-based registration. web.xml me manually likhne ki zaroorat nahi
 * (hum web.xml phir bhi rakh rahe hain kyunki PRD structure me hai).
 */
@WebListener
public class AppContextListener implements ServletContextListener {

    /** Context band hone par koi khaas cleanup nahi - connections already close. */
    @Override
    public void contextDestroyed(ServletContextEvent sce) {
        System.out.println("[AppContextListener] Application shutting down.");
    }

    /** App start par: schema create + connectivity verify. */
    @Override
    public void contextInitialized(ServletContextEvent sce) {
        long start = System.currentTimeMillis();
        try {
            SchemaInitializer.init();

            try (Connection c = DbConnection.get()) {
                DatabaseMetaData md = c.getMetaData();
                System.out.println("[AppContextListener] DB connected: "
                        + md.getDatabaseProductName() + " "
                        + md.getDatabaseProductVersion());
                System.out.println("[AppContextListener] File: " + DbConnection.getDbPath());
            }

            long ms = System.currentTimeMillis() - start;
            System.out.println("[AppContextListener] Startup complete in " + ms + " ms");

        } catch (Exception e) {
            // Secure error handling: detail sirf server log me, browser ko nahi.
            System.err.println("[AppContextListener] DATABASE INITIALISATION FAILED");
            e.printStackTrace();
            // Re-throw karte hain taaki app "half-working" state me na chale.
            throw new IllegalStateException("Database initialisation failed - see server log", e);
        }
    }
}
