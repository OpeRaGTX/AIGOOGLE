"""Word timings for a lore-battle voice-over.
Usage: python3 asr_words.py inbox/voice.mp3 inbox/words.json
Needs: pip install faster-whisper; SSL_CERT_FILE=/root/.ccr/ca-bundle.crt in the cloud (model download)."""
import sys, json, subprocess, numpy as np
from faster_whisper import WhisperModel
pcm = subprocess.run(["ffmpeg", "-v", "error", "-i", sys.argv[1], "-ac", "1", "-ar", "16000", "-f", "f32le", "-"],
                     capture_output=True, check=True).stdout
a = np.frombuffer(pcm, dtype=np.float32)
m = WhisperModel("small", device="cpu", compute_type="int8")
segs, _ = m.transcribe(a, language="ru", word_timestamps=True)
w = [(x.word.strip(), round(x.start, 2), round(x.end, 2)) for s in segs for x in s.words]
json.dump(w, open(sys.argv[2], "w"), ensure_ascii=False)
print(len(w), "words")
print(" ".join(f"{x[0]}[{x[1]}]" for x in w))
