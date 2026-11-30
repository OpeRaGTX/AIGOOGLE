"""EDL -> one frame-exact 30 fps background video (public/bg.mp4) + src/edl.json (merged list) for Remotion.

  python3 pipeline/prep_clips.py   
Each segment: clip from src_in, speed (setpts, no frame interpolation: fps filter picks nearest frames 24->30),
cover 1080x1920, then the last frame is held for `hold` s (the slow 1.00->1.04 push on holds is done in Remotion).
Segment i covers frames [round(start*30), round((start+dur)*30)) so the cuts land exactly on the EDL times.
Clips are 720x1280 Veo, scaled up to 1080x1920 with lanczos. Copied from lore-aatrox-vs-mordekaiser.
Shen vs Zed extras (NOTES, inbox/edl.json stays untouched): the second 02 in a row (seg 5, 14.36 s) is mirrored and cropped
x1.15 so it does not read as a repeat; the twist «Это была тень» (seg 16) freezes 0.3 s on «тень» (67.78 s) via the loop
filter, the slow push on it is done in Remotion. Both are written into src/edl.json (`mirror`, `freeze`).
"""
import json, subprocess, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / 'pipeline'))
from edl import load_edl  # noqa: E402
edl = load_edl(ROOT)  # inbox/edl.json (+ optional cold open pipeline/intro.json)
FPS = edl['fps']
MIRROR = {5}                 # segment index -> hflip + crop x1.15
FREEZE = {16: (67.78, 0.3)}  # segment index -> (timeline s, freeze s)
for i, s in enumerate(edl['segments']):
    if i in MIRROR:
        s['mirror'] = True
    if i in FREEZE:
        s['freeze'] = {'at': FREEZE[i][0], 'dur': FREEZE[i][1]}
work = ROOT / 'work/seg'
work.mkdir(parents=True, exist_ok=True)
out = ROOT / 'public'
out.mkdir(parents=True, exist_ok=True)

lst = []
for i, s in enumerate(edl['segments']):
    f0, f1 = round(s['start'] * FPS), round((s['start'] + s['dur']) * FPS)
    n_hold = round(s['hold'] * FPS)
    n = f1 - f0
    fz = s.get('freeze')
    n_fz = round(fz['dur'] * FPS) if fz else 0
    play_src = (n - n_hold - n_fz) / FPS * (s.get('speed') or 1)  # seconds of source consumed
    seg = work / f'{i:02d}.mp4'
    src = ROOT / 'inbox' / s['file']
    cover = 'scale=1080:1920:force_original_aspect_ratio=increase:flags=lanczos,crop=1080:1920,setsar=1'
    if s.get('mirror'):
        cover = 'hflip,scale=1242:2208:flags=lanczos,crop=1080:1920,setsar=1'  # 720x1280 * 1.725 = 1080x1920 * 1.15
    if fz:  # repeat the frame on the cue n_fz extra times, the rest of the clip plays on after it
        cover += f",loop=loop={n_fz}:size=1:start={round(fz['at'] * FPS) - f0}"
    if s.get('type') == 'image':  # placeholder still; Remotion draws the living picture over it
        subprocess.run(['ffmpeg', '-v', 'error', '-y', '-loop', '1', '-i', str(src), '-vf', f'{cover},fps={FPS}', '-frames:v', str(n),
                        '-c:v', 'libx264', '-preset', 'fast', '-crf', '12', '-pix_fmt', 'yuv420p', '-r', str(FPS), str(seg)], check=True)
    else:
        vf = f"setpts=(PTS-STARTPTS)/{s['speed']},fps={FPS},{cover},tpad=stop_mode=clone:stop={n_hold + FPS}"
        subprocess.run(['ffmpeg', '-v', 'error', '-y', '-ss', f"{s['src_in']:.3f}", '-t', f'{play_src + 0.2:.3f}',
                        '-i', str(src), '-an', '-vf', vf, '-frames:v', str(n),
                        '-c:v', 'libx264', '-preset', 'fast', '-crf', '12', '-pix_fmt', 'yuv420p', '-r', str(FPS), str(seg)], check=True)
    got = int(subprocess.run(['ffprobe', '-v', 'error', '-count_frames', '-select_streams', 'v', '-show_entries',
                              'stream=nb_read_frames', '-of', 'csv=p=0', str(seg)], capture_output=True, text=True).stdout)
    print(f"{i:2d} {s.get('file', s.get('clip'))} {s['cue']:<15} frames {f0}-{f1} ({n}, hold {n_hold}) src {s['src_in']}+{play_src:.2f}s x{s.get('speed')}"
          + ('' if got == n else f'  !! got {got}'))
    lst.append(f"file '{seg}'")
(work / 'list.txt').write_text('\n'.join(lst))
subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 'concat', '-safe', '0', '-i', str(work / 'list.txt'), '-c', 'copy',
                str(out / 'bg.mp4')], check=True)
(ROOT / 'src/edl.json').write_text(json.dumps(edl, ensure_ascii=False, indent=1), encoding='utf-8')
print('->', out / 'bg.mp4')
