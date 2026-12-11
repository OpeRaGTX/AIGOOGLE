---
name: minecraft-launcher-run
description: >
  Build a NeoForge mod (Hearthholm) in this cloud container and hand the player a zip that runs
  from the official Minecraft Launcher (NeoForge installer profile + mods folder). Use when the
  user asks to "собери мод", "дай jar", "как запустить мод", "установи в лаунчер", "проверь что
  мод грузится", or after finishing a mod feature that the user will want to play. Router for the
  whole Minecraft mod toolchain in this repo.
---

# Build → package → play in the official launcher

Mods live in `minecraft/mods/<modid>/` (one Gradle project each). Player zips go to `minecraft/dist/`.
Hearthholm is a **NeoForge** mod (ModDevGradle) since branch `neoforge-port`; the Fabric version is
frozen on `claude/lucid-hypatia-ri79og`. The `fabric-*` skills still help for general modding ideas
(mixins, networking concepts), but NeoForge APIs differ: look them up (`mc-source-lookup`).

## Which skill for what (load only what the step needs)

| Step | Skill |
|---|---|
| Detect loader/versions of a project | `mc-project-detect` |
| Build files, loader APIs | `minecraft-modding` (NeoForge section) |
| Check a real 26.x API before using it | `mc-source-lookup` (never write MC/NeoForge code from memory) |
| Blocks, items, recipes, lang | `mc-blocks-items`, `minecraft-modding` |
| Mobs and behavior (AI goals, brains, spawns) | `mc-entities`; decision design: `game-ai`, `ai-behavior-trees-utility-ai` |
| Change vanilla code | a NeoForge event first; else `fabric-mixins` (same Mixin + MixinExtras) |
| Textures 16×16 PNG | `pixel-art-studio`; models/blockstates/item defs: `minecraft-resource-pack` |
| Blocky mob/prop models | `3dixel` (then port the cubes to an `EntityModel`/JSON model) |
| Recipes, loot, tags, worldgen JSON | `minecraft-datapack`, `minecraft-world-generation` |
| Build errors, crashes, logs | `mc-build-loop`, `fabric-crash-debugging` (reading logs/mixin errors) |
| Game tests, CI, releases | `minecraft-testing`, `minecraft-ci-release` |

## 1. Toolchain (once per container)

```bash
bash minecraft/tools/setup-jdk.sh          # Temurin JDK 25 -> /opt/jdk-25 (falls back to the GitHub release)
export JAVA_HOME=/opt/jdk-25 PATH=/opt/jdk-25/bin:$PATH
```

Hosts: `maven.neoforged.net` must be in the environment allowlist (plus Mojang hosts, Maven Central).
Versions come from `maven.neoforged.net` (`net/neoforged/neoforge/maven-metadata.xml`), never from memory
(checked 2026-12: MC 26.3, NeoForge 26.3.0.119, ModDevGradle 2.0.150, Gradle 9.8.2).

## 2. Build and prove it loads

```bash
cd minecraft/mods/<modid> && ./gradlew build --no-daemon -q > /tmp/b.log 2>&1; grep -iE 'error|FAIL' /tmp/b.log | head
bash ../../tools/run-neoforge-server.sh .       # dedicated server: waits for "Done (", stops it, greps errors
```

- **Client check without a display**: `HH_FAST_<WAVE>=1 bash minecraft/tools/run-client-test.sh minecraft/mods/hearthholm /tmp/ct.log`
  runs one wave of the client test (`runClientGameTest`, mod `hearthholm_test` in `src/gametest/`) with SDL's offscreen
  driver + Mesa llvmpipe; exit 0 = `HHTEST RESULT PASS` and no `RESULT: fails=N`. Screenshots land in
  `build/run/clientGameTest/screenshots/` — read them, this is how GUI/render bugs are found. Never run the whole suite at once.
- NeoForge's early window needs EGL: the script apt-installs `libegl1 libegl-mesa0 libgl1-mesa-dri libgles2` if missing.
  Xvfb does NOT work for 26.x (SDL3 wants an sRGB GLX visual).
- The harness (`test/harness/`) mimics Fabric's client game test API: lockstep (one server + one client tick per
  `waitTick`), screenshots with partial tick 1, real keyboard/mouse/focus ignored.
- Gradle does not forward stdin to `runServer`, so the server script stops it with SIGTERM.
- Never report "works" without a passing build; paste the first real error otherwise.

## 3. Package for the player

```bash
bash minecraft/tools/package-mod.sh minecraft/mods/<modid>
```

Produces `minecraft/dist/<name>-<ver>-mc<mc>-neoforge.zip` = mod jar + `УСТАНОВКА.txt` in Russian (NeoForge itself
is installed by the player). Do not download the NeoForge installer without the user's permission. Commit the zip
to the work branch and push; the user downloads it from GitHub (file → "Download raw file").

## 4. What the player does (tell the user in short)

1. NeoForge installer for Minecraft `<mc>` from neoforged.net → Install client. The launcher gets a `neoforge-<ver>` profile.
2. `%appdata%\.minecraft\mods` (Win+R) → copy the jar; remove the old Fabric Hearthholm jar and Fabric API.
3. Back up the world folder in `saves` before the first start with an old world (ids and save format are unchanged).
4. Launcher → pick the NeoForge profile → Play. Check first that no Minecraft is running (`Get-Process javaw`).

Crash on start → ask for `.minecraft/logs/latest.log` or `crash-reports/*.txt`.

## Gotchas

- `src/main/templates/META-INF/neoforge.mods.toml` (expanded from `gradle.properties`) lists the mixin configs.
  `src/client` is an extra source dir of `main`; client classes only from `@Mod(value = ..., dist = Dist.CLIENT)`.
- Vanilla registries are unfrozen inside `RegisterEvent`, so plain `Registry.register` there keeps ids/order.
- NeoForge drops `abilities.flying` when `mayfly` is false (creative-flight attribute): set both in tests.
- Natural spawns go through `EventHooks.checkSpawnPosition` (`MobSpawnEvent.PositionCheck`), not only `checkSpawnRules`.
- NeoForge adds parameters to some vanilla methods (e.g. `FireBlock.checkBurnOut` has a `Direction`): mixin
  descriptors from Fabric may need updating — read the patched sources in `build/moddev/artifacts/*-sources.jar`.
- 26.3 API traps met in practice: blocks have no `codec()`; beds have no BlockEntity (find them via
  `LevelChunkSection.maybeHas`); `Level.canSeeSky` is light-based (use the heightmap for roofs);
  `mc.gui.screen()` / `mc.setScreenAndShow()`; GUI draws via `GuiGraphicsExtractor` in `extractRenderState`;
  a mob whose render state extends `AvatarRenderState` is drawn by the PLAYER renderer (Steve skin) —
  use `HumanoidRenderState` + `HumanoidModel` built from `ModelLayers.PLAYER`; colored blocks live in
  `Blocks.BED.red()`-style `ColorCollection`s; `GameRenderer.mainCamera()`.
- Texture paths: `assets/<modid>/textures/item|block|entity/*.png`, lowercase names, PNG RGBA.
