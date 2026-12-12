# VIS10 — redrawn furniture, racks, stakes, particles and old items

The old 16x16 art scaled up to 32x32 looked soft and smeared. VIS10 draws it again by hand at 32x32
(`tools/gen_vis10_tex.py`, the pixel-art-studio library). The masters live in `tools/tex32/block/` and `tools/tex32/item/`;
`hd_tex.py` copies masters as they are, so the old generators can no longer blur them.

- **Wood set**, one oak and one walnut ramp, lit from the top left. Planks have their own tone, a dark seam, a warm lit
  edge, grain streaks, butt joints, knots and a few nails. Textures: table (aprons, legs, round top with a turned rim,
  long top), chair, bench, stool seat (end grain with rings and a crack), shelf, counter (polished top, framed side, front
  with a brass coin plate), crates (frame and a nailed brace; a lighter crate for the market stall), flower box, barrel
  (staves with iron hoops and rivets, a lid with an iron rim and a bung).
- **Weapon rack:** walnut boards; a sword, an axe and a spear on the back board.
- **Stakes:** the boundary stake atlas (axed pale post, rope band, a crimson pennant with a gold token and a forked tail),
  the post shared by every marker and banner, the construction sign (hammer over a hazard band) and the patrol sign
  (a shield with a gold cross).
- **Particles (8x8):** the embers are coal flakes that cool from white-hot to red, then fall as grey ash. The hearth
  sparks are four-pointed: they flare, then break into motes. The building dust is a lumpy puff that grows and thins out.
  The frames carry their own colours, so their tint in `HearthParticles` is now white.
- **Items:** apple, berry, meat, fish and honey pies in a tin dish (lattice, steam, fish heads, honeycomb); a honey bun,
  a rye loaf and a field bread; a cheese wedge, sausages and a steel rod; folded cloth, a lute and a fishing net.
- Unused sign textures (farm, fishing, forest, mine, territory) were left as they were.
- Test: `HH_FAST_VIS10=1` (`WaveVIS10Test`). It sets out three rows of furniture, racks and street things outside the
  town, shot with a 50° lens. It also shoots the three particles right after they appear and puts the new items in the
  hotbar.

![Sheet](../screenshots/hh_vis10_sheet.png)
![Furniture](../screenshots/hh_vis10_furniture.png)
![Racks and stakes](../screenshots/hh_vis10_racks.png)
![Particles](../screenshots/hh_vis10_particles.png)
![Items](../screenshots/hh_vis10_items.png)
