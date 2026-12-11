#!/usr/bin/env bash
# Boots the NeoForge dedicated server of a mod (./gradlew runServer), stops it once "Done (" or a crash shows up,
# and prints only the interesting lines. Usage: bash minecraft/tools/run-neoforge-server.sh minecraft/mods/<modid> [log]
set -uo pipefail
MOD=${1:?mod dir}; LOG=${2:-/tmp/srv.log}
export JAVA_HOME=${HH_JAVA:-/opt/jdk-25}; export PATH=$JAVA_HOME/bin:$PATH
cd "$MOD" || exit 1
mkdir -p run/server && echo 'eula=true' > run/server/eula.txt
[ -f run/server/server.properties ] || printf 'online-mode=false\nspawn-protection=0\n' > run/server/server.properties
: > "$LOG"
NAME=$(basename "$PWD")
# Gradle does not forward stdin to the game, so the watcher stops the server with SIGTERM (a clean, saving shutdown)
(while ! grep -qE 'Done \(|Crash report|BUILD FAILED|Failed to start|FatalStartupException' "$LOG"; do sleep 3; done
 sleep "${HH_LINGER:-5}"; pkill -TERM -f "fml.modFolders=$NAME%%" ) &
WATCH=$!
timeout "${HH_TIMEOUT:-900}" ./gradlew --no-daemon -q runServer >> "$LOG" 2>&1
echo "exit=$?"
kill $WATCH 2>/dev/null
grep -E 'Done \(|\[main/FATAL\]|/ERROR\]|Exception|Caused by|Hearthholm ready|What went wrong' "$LOG" | grep -v 'Unable to read property' | head -${HH_LINES:-30} | cut -c1-260
