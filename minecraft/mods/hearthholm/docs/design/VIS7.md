# VIS7 — carried loads

A settler walking with a full bag carries its main goods item in both arms: a log, a block of cobblestone, a sheaf of wheat.

## Server (`entity/CarryLoad`, `SettlerEntity.updateCarry`)
- Runs every 10 ticks (staggered by entity id).
- Goods are anything in the work inventory that is not damageable (tools, weapons), not the profession's tool and not equippable (armour).
- From `MIN_GOODS` = 8 items on, the most plentiful goods item becomes the load (`DATA_CARRY`, an item stack of count 1, synced, not saved).
- **Shown only while walking:** the settler has a path, or moved 0.3+ blocks since the last check.
- **Not shown** when the settler has a target, is a passenger, a child, asleep, working at a station, or stealthed.
- After stopping, the load stays for `GRACE_TICKS` = 30, so it doesn't flicker between path legs.

## Client
- `CarryLayer` draws the load in front of the chest, following the body: `FIXED` item display, about half a block, with a small walking bob.
- `SettlerModel` holds both forearms forward under the load (slight inward turn and sway, no arm swing) and leans the body back a touch.
- While carrying, the hands hold nothing else: the hand item states are cleared and the arm poses are reset.

## Test
- `HH_FAST_VIS7=1` (`WaveVIS7Test`) checks the rules: tools, armour and weapons are no load; five logs are below the threshold; the most plentiful item wins.
- Three carriers (logs, cobblestone, wheat) and an empty-handed walker walk toward the camera. On the client the three carry and the walker doesn't.
- The lumberjack's load is a log, and stopped settlers put the load down after the grace time.
- Screenshot: `docs/screenshots/hh_vis7_carry.png`.
