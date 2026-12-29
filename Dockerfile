# =====================================================================
#  Secure Opinion Polling - Docker image (Render deploy ke liye)
#
#  Stage 1 (build): JDK 21 me sources compile karke WAR banata hai
#                   (scripts/build.bat ke steps, Linux version).
#  Stage 2 (run):   Official Tomcat 10.1 + JRE 21 image me WAR chalta hai.
#
#  Local test:
#    docker build -t secure-polling .
#    docker run -p 8080:8080 -e POLLING_ADMIN_PASSWORD=admin123 secure-polling
#    -> http://localhost:8080/secure-polling/
# =====================================================================

FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /src

# Wahi JARs jo scripts/setup.bat download karta hai (git me nahi hote,
# isliye build ke waqt Maven Central se aate hain).
RUN curl -fsSL -o /tmp/servlet-api.jar \
      https://repo1.maven.org/maven2/org/apache/tomcat/tomcat-servlet-api/10.1.63/tomcat-servlet-api-10.1.63.jar \
 && curl -fsSL -o /tmp/sqlite-jdbc.jar \
      https://repo1.maven.org/maven2/org/xerial/sqlite-jdbc/3.55.0.0/sqlite-jdbc-3.55.0.0.jar

COPY src ./src

# scripts/build.bat ke steps 1-4 (Linux equivalents)
RUN find src/main/java -name '*.java' > sources.txt \
 && javac -encoding UTF-8 -Xlint:all \
      -cp "/tmp/servlet-api.jar:/tmp/sqlite-jdbc.jar" \
      -d classes @sources.txt \
 && mkdir -p war/WEB-INF/classes war/WEB-INF/lib \
 && cp -r src/main/webapp/. war/ \
 && cp /tmp/sqlite-jdbc.jar war/WEB-INF/lib/sqlite-jdbc-3.55.0.0.jar \
 && cp -r classes/. war/WEB-INF/classes/ \
 && find war -name '.gitkeep' -delete \
 && jar --create --file secure-polling.war -C war .

# ---------------------------------------------------------------
#  Runtime stage - sirf JRE + Tomcat, JDK nahi (image chhoti rahe)
# ---------------------------------------------------------------
FROM tomcat:10.1-jre21-temurin

# Default Tomcat apps (ROOT, docs, examples, manager) hatao -
# security review me manager app bahut common target hai.
RUN rm -rf /usr/local/tomcat/webapps/*

COPY --from=build /src/secure-polling.war /usr/local/tomcat/webapps/secure-polling.war

# App ye dono CWD (/app) se resolve karta hai:
#   config/detection-rules.properties -> DetectionRules (live reload)
#   database/schema.sql               -> SchemaInitializer (first boot)
COPY config/detection-rules.properties /app/config/detection-rules.properties
COPY database/schema.sql               /app/database/schema.sql
COPY docker/entrypoint.sh              /entrypoint.sh

# Windows par git checkout CRLF deta hai - shebang toot jaati hai
# (#!/bin/sh -> #!/bin/sh\r). .gitattributes ke baad bhi belt-and-suspenders.
RUN sed -i 's/\r$//' /entrypoint.sh && chmod +x /entrypoint.sh

# DB path EXPLICIT chahiye: warna DbConnection catalina.home se derive
# karke /usr/database/polling.db likh deta (galat jagah).
ENV POLLING_DB_PATH=/app/data/polling.db
# Render free = 512 MB RAM; heap = container RAM ka 50% (256 MB).
ENV CATALINA_OPTS="-XX:MaxRAMPercentage=50.0"

# CWD /app - isliye config/ aur database/ upar isi jagah COPY kiye.
WORKDIR /app
EXPOSE 8080
ENTRYPOINT ["/entrypoint.sh"]
