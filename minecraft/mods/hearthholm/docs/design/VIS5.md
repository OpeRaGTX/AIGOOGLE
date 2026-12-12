# VIS5 — music, interface sounds, town banner, fireflies and body language (NeoForge)

## Music
`tools/gen_music.py` synthesises five streamed stereo tracks with numpy (no samples, every note written in the script):
plucked lute (Karplus-Strong with a body resonance), breathy flute, harp, celesta, bowed fiddle, warm pad, frame
drum, taiko and horn, mixed through a convolution hall.

| Sound event | Title (now-playing toast) | When |
|---|---|---|
| `music.town_day` | Hearth Morning (D dorian, lute + flute) | in a settlement by day |
| `music.town_night` | Lantern Waltz (A minor, harp + low flute) | in a settlement at night (13000–23000) |
| `music.town_winter` | Frost on the Eaves (E minor, celesta) | in a settlement in winter |
| `music.festival` | Market Jig (G major 6/8, fiddle + drum) | during its festival |
| `music.battle` | Drums at the Palisade (D minor, taiko + horn) | a raid on a settlement within 48 blocks |

- Server: `settlement/TownMusic` works out the mood once a second and sends `MusicMood` only when it changes
  (resent after a rejoin).
- Client: `ClientMusic.onSelect` (NeoForge `SelectMusicEvent`) replaces the overworld music only. Underwater, boss and
  credits music stay as they are.
  - Town tracks: 1–5 min apart, and they do not cut a song that is already playing.
  - Festival and battle tracks replace the current song at once.
- Titles: `tools/vis_texts.py` → `hearthholm.music.*`.

## Town banner
`client/TownBanner` slides a themed panel down under the boss bars when the player walks into a settlement:
- the name in gold at 2×, a gold rule with a diamond, then "Residents: N · Founded by X";
- it holds for 3 s;
- it does not show again for the same town until the player has been away for a minute.

The data comes with `MusicMood`.

## Fireflies
`hearthholm:firefly` is a client-only particle. It glows at full brightness, blinks on its own rhythm and drifts on a
slow random walk. `ClientMusic.tickAmbience` spawns fireflies near the player when all of these hold:
- the player is in a settlement (town or festival mood);
- it is night;
- it is not winter;
- it is not raining.

At most 40 are alive at once.

## Interface sounds
- `ui.click`: a soft wooden tock for every widget on a Hearthholm screen (`mixin/client/HhClickSoundMixin`, no event exists).
- `ui.open`: a paper swish with a small chime when a Hearthholm panel opens (`HhScreen.added`, at most once per 0.4 s).

## Body language
`entity/Gestures` is a synced byte (not saved) set by `Social.say` from the bubble's situation:

| Gesture | Situations | Duration |
|---|---|---|
| WAVE | greetings | 2.5 s |
| CHEER | festival, level up, tasty | 3 s |
| ANGRY | quarrel | up to 4.5 s |
| SAD | hunger, no bed, rain, cold | up to 4.5 s |
| TALK | everything else | up to 4.5 s |

`SettlerModel.gesture` animates only while standing, never over a work pose, a cockpit or a mount.

Test: `HH_FAST_VIS5` covers:
- sounds and files exist;
- mood for town, night, festival, raid and outside;
- the SelectMusicEvent hook picks the drums and leaves underwater music alone (the container has no audio device);
- gestures sync and clear, and a greeting makes a settler wave;
- the banner shows on walking in;
- fireflies appear at night.

Screenshots: `docs/screenshots/hh_vis5_gestures.png`, `hh_vis5_banner.png`, `hh_vis5_fireflies.png`, `hh_vis5_items.png` (hand-drawn 32×32 masters: samurai blade, construction hammer, founder's whistle; old art on top).
