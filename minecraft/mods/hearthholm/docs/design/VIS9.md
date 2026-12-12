# VIS9 — speech bubbles

A settler's line is one parchment panel instead of a dark name-tag strip per row
(`SettlerRenderer.submitBubble`):

- rows wrapped at 18 characters, centred, dark ink; the panel is as wide as the longest row;
- a 1-pixel rounded border and a stepped tail toward the speaker; the border takes the line's colour mixed
  with brown (green cheer, blue worry, red anger), plain lines get a brown border;
- always fully lit, so bubbles read at night; drawn at 70% of name-tag size; not seen through walls.
- Built from `submitTextBackground` quads (border one step behind the paper) plus `submitText`.
- Test: `HH_FAST_VIS5=1` gives three gesture settlers bubbles; screenshot `docs/screenshots/hh_vis5_gestures.png`.
