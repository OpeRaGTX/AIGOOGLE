"""inbox/words.json (Whisper [word, start, end]) -> src/words.json for the captions + out/voice.wav.

  python3 pipeline/words.py
Copied from lore-aatrox-vs-mordekaiser. Timings are taken as delivered; only the Whisper fixes from NOTES.md are applied:
Руинацию, «Чёрный туман», Бездна (x2), горя (49.2 s), Рунтерре, «лучшее блюдо»; two-token errors are merged into one
word: «из Ольда/из Ольду» -> «Изольда/Изольду»; «есть лицо, голос, улыбку» -> «есть. Лицо. Голос. Улыбку.» (each its
own phrase). The dash tokens «–» are dropped. A phrase id `ph` changes after . ? !
Voice: highpass 70 Hz + two-pass loudnorm -16 LUFS / -1.5 dBTP, NOT sped up, padded to the EDL end.
"""
import json, re, subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / 'inbox/voice.mp3'
EDL = json.loads((ROOT / 'inbox/edl.json').read_text(encoding='utf-8'))
FPS = EDL['fps']
raw = json.loads((ROOT / 'inbox/words.json').read_text(encoding='utf-8'))

FIX = {'руинацию': 'Руинацию', 'чёрный': 'Чёрный', 'бездно': 'Бездна', 'боря': 'горя', 'Рунтере': 'Рунтерре',
       'лучшая': 'лучшее', 'блюда': 'блюдо'}
MERGE = {('из', 'Ольда'): 'Изольда', ('из', 'Ольду'): 'Изольду'}  # Whisper split one name in two
EATING = {'есть': ('есть', '.'), 'лицо': ('Лицо', '.'), 'голос': ('Голос', '.'), 'улыбку': ('Улыбку', '.')}  # 83.2–86.6 s
toks = [t for t in raw if re.search(r'\w', t[0])]  # drop «–»
words, ph, i = [], 0, 0
while i < len(toks):
    tok, s, e = toks[i]
    m = re.match(r'^(.*?\w)([^\w]*)$', tok)
    w, p = m.group(1), m.group(2)
    nxt = toks[i + 1] if i + 1 < len(toks) else None
    if nxt and (w, re.sub(r'[^\w]', '', nxt[0])) in MERGE:
        w, p, e = MERGE[(w, re.sub(r'[^\w]', '', nxt[0]))], re.sub(r'\w', '', nxt[0]), nxt[2]
        i += 1
    w = FIX.get(w, w)
    if 83 < s < 86.5 and w in EATING:
        w, p = EATING[w]
    words.append({'w': w, 'p': p, 's': round(s, 3), 'e': round(e, 3), 'ph': ph, 'q': False})
    if re.search(r'[.?!]', p):
        ph += 1
    i += 1

total = round((EDL['segments'][-1]['start'] + EDL['segments'][-1]['dur']) * FPS)
(ROOT / 'src/words.json').write_text(json.dumps({'fps': FPS, 'frames': total, 'words': words}, ensure_ascii=False, indent=0),
                                    encoding='utf-8')
print(f'{len(words)} words, {ph} phrases, video {total} frames ({total / FPS:.2f}s)')

FX = 'aresample=48000:resampler=soxr,highpass=f=70'
meas = subprocess.run(['ffmpeg', '-hide_banner', '-nostats', '-i', str(SRC), '-af', f'{FX},loudnorm=I=-16:TP=-1.5:LRA=11:print_format=json',
                       '-f', 'null', '-'], capture_output=True, text=True).stderr
m = json.loads(meas[meas.rindex('{'):meas.rindex('}') + 1])
ln = (f"loudnorm=I=-16:TP=-1.5:LRA=11:measured_I={m['input_i']}:measured_TP={m['input_tp']}:measured_LRA={m['input_lra']}"
      f":measured_thresh={m['input_thresh']}:offset={m['target_offset']}:linear=true")
(ROOT / 'out').mkdir(exist_ok=True)
subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', str(SRC), '-af', f'{FX},{ln},aresample=48000,apad', '-t', f'{total / FPS:.3f}',
                '-ac', '2', '-c:a', 'pcm_s16le', str(ROOT / 'out/voice.wav')], check=True)
print('voice -> out/voice.wav')
