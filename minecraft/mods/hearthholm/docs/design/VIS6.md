# VIS6 — detailed zone and territory maps

The maps now show the ground at one pixel per block, so houses, roofs, paths, ponds, fields and trees are recognisable.
Before this, one column was sampled per cell (2–4 blocks), which turned houses into coloured blobs.

## Server
- `zone/MapSampler.surface(level, originX, originZ, blocks)`: vanilla packed map colours, one per block.
  - Shading comes from the height step to the block north of it, as on a vanilla map. A drop of 3 or more blocks is `LOWEST` (building shadows).
  - Water is shaded by depth.
  - Areas wider than `MAX_DETAIL` (384 blocks) send no detail; the map keeps the cell colours.
- `ZoneMapData.detail`: surface maps only; a miner's layer view sends none. `hasDetail()` checks the size.
- `TerritoryMapData.detail` and `towns`.
  - `TownLabel(name, x, z, own)` covers this town and every neighbour whose hall is on the map.
- Territory snapshot cost: 336×336 blocks takes about 45–55 ms, once per request (requests are already throttled).

## Client (`ZoneMapWidget`)
- The map texture is `n * cell` pixels when detail is present. It is re-created when the resolution changes (surface vs. mine layer).
- Relief contrast is stronger than vanilla: lit slopes are 12% lighter, shaded ones darker.
- Unknown land gets a faint dotted texture.
- Zone, land and closed-place fills are lighter and even over the detail. The crisp VIS3 borders carry the outline, and grid lines are fainter.
- The detail shows trees itself, so trunk squares are drawn only without detail.
- Residents (client-side `SettlerEntity`s on the map) are drawn as dots in their profession colour, about two blocks wide at any zoom.
  - The site's worker gets a white ring.
  - Hovering a dot shows the name and profession.
- Town names are written above their halls: gold for this town, red for neighbours. A label that would cover another one moves below.
- On the detailed overview, beds and chests are small pins below 8 px per cell, so they don't cover houses.
- A soft vignette frames the map.
- The zone legend gains "Residents".

## Test
- `HH_FAST_VIS6=1` (`WaveVIS6Test`) builds a village west of the hall: four roofed cottages, a path, a pond, a hill, trees, a wheat field and six residents.
- It checks:
  - the detail size (one pixel per block);
  - the snapshot time (< 250 ms);
  - that the own town label comes first;
  - that the pond is water and the brick roof has the brick colour;
  - that the zone snapshot carries detail.
- Screenshots: `docs/screenshots/hh_vis6_territory.png`, `hh_vis6_territory_zoom.png`, `hh_vis6_zone.png`, `hh_vis6_zone_zoom.png`.
