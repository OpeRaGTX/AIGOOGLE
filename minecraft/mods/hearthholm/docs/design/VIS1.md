# VIS1 — work poses (NeoForge)

Settlers crafting at a workshop station animate their arms instead of the plain swing.

- `SettlerEntity.DATA_WORK_POSE` (synced byte, not saved): `Workshop.ordinal() + 1`, or 0 for none.
  `CraftAtStation` sets it while crafting and clears it when it finishes, fails or stops.
- `entity/WorkPoses` maps a workshop to its pose:
  - HAMMER (smithy, masonry, carpentry): 8-tick lift, 4-tick strike, timed to the 12-tick station sound; the left hand steadies the piece.
  - STIR (kitchen, herbalism, laboratory): the right hand circles over the pot.
  - SHUTTLE (weaving, tailoring): both hands pass a shuttle left and right.
  - none (barracks, tavern, theatre): the old arm swing.
- `client/render/SettlerModel.work`: the head looks down at the work. The pose is ignored while walking, so a stale
  pose never freezes the arms.
- Test: `HH_FAST_VIS1=1` (`WaveVIS1Test`) checks the pose syncs to the client and clears; screenshot
  `docs/screenshots/hh_vis1_work.png`.
