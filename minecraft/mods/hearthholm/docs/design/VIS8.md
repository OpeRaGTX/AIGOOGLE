# VIS8 — daytime ambience: butterflies and falling leaves

Client-only particles in a settlement (music mood TOWN or FESTIVAL), never in rain or winter.

- **Butterflies** (`hearthholm:butterfly`): spring and summer mornings and afternoons (time 0..12000). Each tick a
  few random columns within 16 blocks of the player are tested; over a flower (`#minecraft:flowers` /
  `#minecraft:small_flowers`) a butterfly appears. It beats its wings (two frames), wanders on a springy leash
  around its flower, bobs and fades in/out; one of six wing colours. At most 14 at once.
- **Falling leaves** (`hearthholm:falling_leaf`): in autumn only, from the underside of a leaf canopy within 20
  blocks, orange, red, yellow and brown (vanilla already drops green leaves all year). A leaf sways, spins, settles on the ground for 2 s and fades. At most 36 at once.
- Night keeps the VIS5 fireflies. Sprites: 8x8 greyscale, tinted by the particle (`tools/gen_ambience_tex.py`).
- Code: `ClientMusic.tickAmbience` (spawner), `HearthParticles.Butterfly` / `FallingLeaf`, `ModParticles`.
- Test: `HH_FAST_VIS8=1` (fakes the client season; spring → butterflies and no autumn leaves, autumn → leaves, winter and rain → none).
