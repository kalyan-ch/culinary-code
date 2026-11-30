#!/bin/sh
# Builds culinaryCode (API + UI) and runs both as launchd agents: they start at login, restart
# if they crash, and keep the Mac awake (on power) while running. Postgres is the
# docker-compose container (restart: always), so Docker Desktop must start at login.
#   ./deploy/install-macos.sh            install or update
#   ./deploy/install-macos.sh uninstall  stop and remove
#
# Ports are offset from dev (3000/8090) so `next dev` and bootRun still work alongside,
# and from cheapify (3000). Only the UI listens on the network; the API stays on 127.0.0.1
# because the UI proxies /api/* to it. Both share the dev database.
set -eu
cd "$(dirname "$0")/.."
API_DIR="$(pwd)"
UI_DIR="${UI_DIR:-$API_DIR/../culinary-code-ui}"
UI_DIR="$(cd "$UI_DIR" && pwd)"
UI_PORT=3100
API_PORT=8091
HOST="$(scutil --get LocalHostName).local"
URL="http://$HOST:$UI_PORT"
AGENTS="$HOME/Library/LaunchAgents"
LOG="$HOME/Library/Logs/culinarycode.log"
DOMAIN="gui/$(id -u)"

for name in api ui; do
  launchctl bootout "$DOMAIN" "$AGENTS/com.culinarycode.$name.plist" 2>/dev/null || true
done

if [ "${1:-}" = "uninstall" ]; then
  rm -f "$AGENTS"/com.culinarycode.api.plist "$AGENTS"/com.culinarycode.ui.plist
  echo "culinaryCode services removed. The Postgres container and its data are untouched."
  exit 0
fi

docker compose up -d
./gradlew --quiet bootJar -x test
JAR="$(ls build/libs/*.jar | grep -v plain | head -1)"
JAVA="$(/usr/libexec/java_home)/bin/java"
NODE="$(command -v node)"

[ -d "$UI_DIR/node_modules" ] || (cd "$UI_DIR" && npm ci)
(cd "$UI_DIR" && NEXT_DIST_DIR=.next-home API_ORIGIN="http://127.0.0.1:$API_PORT" npx next build)

# agent <name> <workdir> <env plist xml> <program args...>
agent() {
  name="$1" dir="$2" env="$3"; shift 3
  args=""; for a in "$@"; do args="$args<string>$a</string>"; done
  cat > "$AGENTS/com.culinarycode.$name.plist" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>Label</key><string>com.culinarycode.$name</string>
  <key>ProgramArguments</key><array>$args</array>
  <key>EnvironmentVariables</key><dict>$env</dict>
  <key>WorkingDirectory</key><string>$dir</string>
  <key>RunAtLoad</key><true/>
  <key>KeepAlive</key><true/>
  <key>StandardOutPath</key><string>$LOG</string>
  <key>StandardErrorPath</key><string>$LOG</string>
</dict>
</plist>
EOF
  launchctl bootstrap "$DOMAIN" "$AGENTS/com.culinarycode.$name.plist"
}

mkdir -p "$AGENTS" "$(dirname "$LOG")"
agent api "$API_DIR" "
  <key>PORT</key><string>$API_PORT</string>
  <key>SERVER_ADDRESS</key><string>127.0.0.1</string>
  <key>APP_FRONTEND_URL</key><string>$URL</string>
  <key>APP_CORS_ALLOWED_ORIGINS</key><string>$URL</string>" \
  "$JAVA" -jar "$API_DIR/$JAR"
agent ui "$UI_DIR" "
  <key>NEXT_DIST_DIR</key><string>.next-home</string>
  <key>API_ORIGIN</key><string>http://127.0.0.1:$API_PORT</string>" \
  /usr/bin/caffeinate -is "$NODE" "$UI_DIR/node_modules/next/dist/bin/next" start -H 0.0.0.0 -p "$UI_PORT"

echo "culinaryCode is running."
echo "  Open:  $URL"
echo "  Logs:  tail -f $LOG"
