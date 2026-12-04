"""Build edl.json for a lore battle from a cue plan.
Usage: python3 edl_build.py inbox/words.json inbox plan.json inbox/edl.json
plan.json: [["cue words", "05.mp4", src_in, back(optional, word offset)], ...] — the segment starts at the first word
of the cue (searched in order, 4-letter prefix match). Files ending .png become image segments.
Speed rule: clip slower/faster in 0.75–1.3 to fill the segment, freeze last frame (hold) if still short."""
import sys, json, subprocess, os
w = json.load(open(sys.argv[1])); base = sys.argv[2]; plan = json.load(open(sys.argv[3]))
words = [x[0].lower().strip('.,—–!?«»:-') for x in w]
def find(seq, after=0):
    s = seq.split()
    for i in range(after, len(words) - len(s) + 1):
        if all(words[i + j].startswith(s[j][:4]) for j in range(len(s))): return i
    raise SystemExit('cue not found: ' + seq)
idx = 0; segs = []
for p in plan:
    cue, f, src = p[:3]; back = p[3] if len(p) > 3 else 0
    idx = find(cue, idx); t = 0.0 if not segs else round(w[idx + back][1] - 0.08, 2); idx += 1
    segs.append(dict(start=t, file=f, src_in=src, cue=cue))
end = round(w[-1][2] + 1.2, 2)
for k, s in enumerate(segs):
    nxt = segs[k + 1]['start'] if k + 1 < len(segs) else end
    s['dur'] = round(nxt - s['start'], 2)
    if s['file'].endswith('.png'):
        s.update(type='image', speed=None, hold=0)
    else:
        s['type'] = 'video'
        avail = float(subprocess.check_output(['ffprobe', '-v', 'error', '-show_entries', 'format=duration', '-of',
                                               'csv=p=0', os.path.join(base, s['file'])])) - s['src_in']
        sp = avail / s['dur']
        s['speed'] = 1.0 if 1.0 <= sp < 1.6 else (round(min(sp, 1.3), 2) if sp >= 1.6 else round(max(sp, 0.75), 2))
        s['hold'] = round(max(0, s['dur'] - avail / s['speed']), 2)
    print(f"{s['start']:6.2f} {s['dur']:5.2f}s {s['file']:<8} {s['type']:<5} speed {s['speed']} hold {s['hold']} «{s['cue']}»")
json.dump(dict(fps=30, voice='voice.mp3', voice_end=end, segments=segs), open(sys.argv[4], 'w'), ensure_ascii=False, indent=1)
print('end', end)
