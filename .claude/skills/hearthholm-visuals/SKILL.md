---
name: hearthholm-visuals
description: Make Hearthholm look its best - item and block art (16x16 sources -> 32x32 HD), hand-drawn 32x32 masters, entity models and skins, particles, HUD and screens in the dark modern theme, world gizmos - and prove it with screenshots from a client test wave. Use for any new or reworked visual in the mod (new item, block, mob, siege engine, banner, particle, screen, map overlay) or when the owner asks for "красивый визуал".
---

# Hearthholm visuals

Router and house style. The drawing itself is done with `pixel-art-studio` (2D sprites, palettes, animation),
`pixel-art-expert` (craft rules: patterns, sharp edges, validations), `pixel-art-code` (icons/particles in code) and
`3dixel` (Blockbench-style cube models); this skill says where the art goes in the mod and how it must look.

## House style
- Light from the top left. Hue-shifted ramps: shadows cooler and more saturated, highlights warmer. 3–5 tones per
  material; one-pixel dark outline on items (never pure black: the darkest tone of the material).
- Materials read at a glance: wood = warm brown with grain lines, iron = cool grey with one bright specular pixel,
  gold = yellow-orange ramp, cloth = flat with a fold shadow, leather = red-brown with stitches.
- No semitransparent pixels in item/block textures (alpha 0 or 255); particles may fade by tint alpha instead.
- Faction colours: player town gold/brown; raiders and war things dark red + iron; allies teal; traitor mark purple.

## Pipelines
| Asset | Where | How |
|---|---|---|
| Item / block texture | `tools/gen_<wave>_tex.py` draws 16x16 into assets | then `python3 tools/hd_tex.py <paths>` → 32x32 (Scale2x + rim light + grain); the 16x16 source moves to `tools/tex16/` |
| Showcase item (weapon, banner, horn) | hand-drawn 32x32 master in `tools/tex32/` (see `gen_vis_tex.py`) | copied as is by `hd_tex.py` |
| Particle | 8x8 greyscale frames, tinted in code (`tools/gen_ambience_tex.py`) | `particles/<id>.json` + `ModParticles` + `HearthParticles` provider |
| Entity model | `client/render/*Model.java` (`LayerDefinition`, cubes) | design with `3dixel`, texture with `pixel-art-studio`; renderer + render state |
| Settler look | layered tinted skins (`SettlerTextures`) | add layers, never a flat new skin |
| Screen / HUD | `client/screen/HhTheme` (dark panels, gold accents), `HhScreen` | reuse theme widgets; text via `tools/gen_lang.py` + `tools/<wave>_texts.py` |
| World overlay | `SubmitCustomGeometryEvent` gizmos, `GhostRenderer` | translucent, always readable at night |

## Loop (mandatory)
1. Draw → `python3` the generator → open the PNG (zoom 8x) and fix: silhouette, contrast, ramp, outline.
2. In game: a client wave that places the thing and calls `ctx.takeScreenshot("hh_<wave>_<what>")`
   (`HH_FAST_<WAVE>=1 bash ../../tools/run-client-test.sh . /tmp/ct.log`), clear chat/titles/toasts first.
3. Look at the screenshot; fix scale, position, lighting; repeat at least twice.
4. Copy the final shot to `docs/screenshots/` and link it from `docs/design/<WAVE>.md`.
