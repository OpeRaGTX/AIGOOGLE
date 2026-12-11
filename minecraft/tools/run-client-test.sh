#!/usr/bin/env bash
# Runs the NeoForge client tests of a mod (./gradlew runClientGameTest, harness in src/gametest/.../test/harness)
# headless: SDL offscreen + Mesa llvmpipe (needs libegl1 + libgl1-mesa-dri). Pick waves with HH_ONLY_* / HH_FAST_* env vars.
# Screenshots: build/run/clientGameTest/screenshots/. Usage: bash minecraft/tools/run-client-test.sh minecraft/mods/<modid> [log]
set -uo pipefail
cd "${1:?mod dir}"
LOG=${2:-build/client-gametest.log}
mkdir -p "$(dirname "$LOG")"
export JAVA_HOME=${HH_JAVA:-/opt/jdk-25}; export PATH=$JAVA_HOME/bin:$PATH
export SDL_VIDEODRIVER=offscreen LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=llvmpipe
if ! ldconfig -p | grep -q libEGL.so.1; then
  echo "installing Mesa EGL (offscreen rendering)"; (apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -y -qq libegl1 libegl-mesa0 libgl1-mesa-dri) >/dev/null 2>&1
fi
timeout "${HH_TIMEOUT:-3000}" ./gradlew runClientGameTest --no-daemon -q >"$LOG" 2>&1
code=$?
grep -E 'HHTEST|TEST |Caused by|FAILED|AssertionError' "$LOG" | tail -80
grep -q 'HHTEST RESULT PASS' "$LOG" && ! grep -qE 'RESULT: fails=[1-9]' "$LOG" && code=0 || code=${code/#0/1}
echo "exit=$code"
exit $code
