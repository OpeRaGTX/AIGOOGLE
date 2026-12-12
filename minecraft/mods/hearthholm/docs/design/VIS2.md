# VIS2 — the builder's ghost (NeoForge)

The blueprint preview (construction stakes, the builder's hammer, the build queue) was a cloud of flat camera-facing
particles. Now `client/render/GhostRenderer` draws the real block models of the cells that are not built yet:
- translucent, tinted blueprint blue; tinted blocks (leaves, grass) keep their colour;
- the lowest unbuilt layer (the next one to build) is brighter, pulses and has a gold outline; the layers above fade with height;
- faces between two ghost cubes, or against a real solid block, are skipped, so walls read as walls;
- a thin pulsing frame marks the whole build;
- drawn camera-relative in double precision, so far-away worlds stay sharp.

`GhostPreview` still decides which cells to show (nearest 600, renewed every 10 ticks); `GhostRenderer.put` keeps each
for 14 ticks. Test: `HH_ONLY_L3` (screenshot `docs/screenshots/hh_vis2_ghost.png`).
