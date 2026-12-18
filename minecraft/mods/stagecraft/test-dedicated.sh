#!/usr/bin/env bash
# Local offline loopback fixture only. Requires a completed client test and its saved world.
set -euo pipefail
export SDL_VIDEODRIVER=offscreen LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=llvmpipe ALSOFT_DRIVERS=null
cd "$(dirname "$0")"
src="build/run/clientGameTest/saves/${1:?Pass the SC_TEST WORLD folder name}"
test -f "$src/level.dat"
dest=$(mktemp -d "$PWD/build/gates-server-XXXXXX")
mkdir "$dest/world"
cp -a "$src"/{level.dat,dimensions,data} "$dest/world/"
cp run/server/eula.txt "$dest/eula.txt"
printf 'server-ip=127.0.0.1\nserver-port=25582\nonline-mode=false\nspawn-protection=0\nview-distance=4\nsimulation-distance=4\n' > "$dest/server.properties"
python3 - "$dest" <<'PY'
import hashlib, json, sys, uuid
user = uuid.UUID(bytes=hashlib.md5(b'OfflinePlayer:Tester').digest(),version=3)
with open(sys.argv[1]+"/whitelist.json","w") as f:
    json.dump([dict(uuid=str(user),name="Tester")],f)
with open(sys.argv[1]+'/ops.json','w') as f:
    json.dump([dict(uuid=str(user), name="Tester", level=4, bypassesPlayerLimit=False)],f)
PY
echo "Server logs in $dest"
./gradlew -PgateDir="$dest" runServer > "$dest/boot.log" 2>&1 &
gradle=$!
stop_fixture() {
    # Match the game process by its unique working directory.
    for p in /proc/[0-9]*/cwd; do
        if [[ "$(readlink "$p" || true)" == "$dest" ]]; then
            pid=${p%/cwd}
            kill -TERM "${pid##*/}" || true
        fi
    done
    wait "$gradle" || true
}
trap stop_fixture EXIT
for ((i=0;i<180;i++)); do
    grep -q 'Done (' "$dest/boot.log" && break
    kill -0 "$gradle" 2>/dev/null || break
    sleep 1
done
grep -q 'Done (' "$dest/boot.log" || { tail -30 "$dest/boot.log"; exit 1; }
SC_DEDICATED=1 ./gradlew runClientGameTest > "$dest/client.log" 2>&1
grep -E 'SC_TEST|HHTEST' "$dest/client.log"
grep -q 'HHTEST RESULT PASS' "$dest/client.log"
