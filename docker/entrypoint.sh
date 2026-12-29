#!/bin/sh
# ==============================================================
#  Container startup.
#
#  Render har web service ko PORT env deta hai (default 10000)
#  aur expects ki app USI port par listen kare. Stock Tomcat
#  server.xml me port="8080" likha hai - startup se pehle badal
#  do. Local `docker run` me PORT unset hota hai -> 8080 (jaisa
#  hamara Windows setup bhi hai).
#
#  Last line: catalina.sh run -> saara Tomcat log stdout par,
#  jise Render Dashboard ke "Logs" tab me dekh sakte ho.
# ==============================================================
set -e
PORT="${PORT:-8080}"
SERVER_XML="$CATALINA_HOME/conf/server.xml"

if [ "$PORT" != "8080" ]; then
  sed -i "s/port=\"8080\"/port=\"$PORT\"/" "$SERVER_XML"
fi

if grep -q "port=\"$PORT\"" "$SERVER_XML"; then
  echo "[entrypoint] Tomcat listening on port $PORT"
else
  echo "[entrypoint] WARNING: port $PORT not found in server.xml - health check fail hoga"
fi
echo "[entrypoint] DB path = ${POLLING_DB_PATH:-unset}"

exec "$CATALINA_HOME/bin/catalina.sh" run
