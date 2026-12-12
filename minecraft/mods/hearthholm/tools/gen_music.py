#!/usr/bin/env python3
"""Synthesises Hearthholm's music (stereo OGG, streamed) with numpy: plucked lute (Karplus-Strong),
breathy flute, harp, celesta bells, bowed fiddle, warm pad, frame drum, taiko and horn, mixed through
a convolution hall.  Every note is written out below, nothing is random except humanisation (seeded).
Run from the mod folder: python3 tools/gen_music.py   (needs numpy and ffmpeg with libvorbis)
Tracks: music/town_day, town_night, town_winter, festival, battle."""
import os, subprocess, tempfile, wave
import numpy as np

RATE = 32000
OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "sounds", "music")
NOTE = {"C": 0, "D": 2, "E": 4, "F": 5, "G": 7, "A": 9, "B": 11}


def midi(n):
    """'A4', 'C#5', 'Bb3' -> midi number; ints pass through."""
    if isinstance(n, (int, np.integer)):
        return int(n)
    acc = 1 if "#" in n else -1 if "b" in n[1:] else 0
    return 12 * (int(n[-1]) + 1) + NOTE[n[0]] + acc


def hz(m):
    return 440.0 * 2 ** ((m - 69) / 12)


def chord(name, octave=3):
    """'Dm' -> [root, third, fifth] midi notes with the root in the given octave."""
    minor = name.endswith("m")
    root = name[:-1] if minor else name
    r = 12 * (octave + 1) + NOTE[root[0]] + (1 if "#" in root else -1 if "b" in root else 0)
    return [r, r + (3 if minor else 4), r + 7]


# ---------------------------------------------------------------- instruments (mono float arrays)

def adsr(n, a, d, s, r, rate=RATE):
    a, d, r = max(1, int(a * rate)), max(1, int(d * rate)), max(1, int(r * rate))
    e = np.full(n, s, dtype=np.float64)
    e[:min(a, n)] = np.linspace(0, 1, a)[:min(a, n)]
    if a < n:
        k = min(d, n - a)
        e[a:a + k] = np.linspace(1, s, d)[:k]
    rel = min(r, n)
    e[n - rel:] *= np.linspace(1, 0, rel)
    return e


def lowpass(x, cutoff):
    """One-pole low-pass done in the frequency domain (fast, zero-phase-ish)."""
    f = np.fft.rfftfreq(len(x), 1 / RATE)
    return np.fft.irfft(np.fft.rfft(x) / np.sqrt(1 + (f / cutoff) ** 4), len(x))


def bandpass(x, centre, q):
    f = np.fft.rfftfreq(len(x), 1 / RATE)
    g = 1 / (1 + (q * (f / centre - centre / np.maximum(f, 1))) ** 2)
    return np.fft.irfft(np.fft.rfft(x) * g, len(x))


def pluck(m, dur, rng, bright=0.5, decay=0.996):
    """Karplus-Strong string, block-vectorised; bright 0..1 colours the excitation."""
    f = hz(m)
    n = int((dur + 0.6) * RATE)
    p = max(2, int(round(RATE / f)))
    y = np.zeros(n + p + 1)
    exc = rng.uniform(-1, 1, p)
    exc = bright * exc + (1 - bright) * np.convolve(exc, np.ones(4) / 4, "same")
    y[:p] = exc
    i = p
    while i < n + p:
        j = min(i + p - 1, n + p)
        y[i:j] = decay * 0.5 * (y[i - p:j - p] + y[i - p - 1:j - p - 1] if i - p - 1 >= 0 else y[i - p:j - p] * 2)
        i = j
    out = y[:n]
    out[-int(0.08 * RATE):] *= np.linspace(1, 0, int(0.08 * RATE))
    return out * 0.6


def lute(m, dur, rng, vel=1.0):
    s = pluck(m, dur, rng, 0.35, 0.9965)
    body = bandpass(s, 220, 0.7) * 0.6 + bandpass(s, 520, 1.2) * 0.3
    return (s * 0.7 + body) * vel


def harp(m, dur, rng, vel=1.0):
    s = pluck(m, dur * 1.6, rng, 0.15, 0.9985)
    return lowpass(s, 2600) * vel


def flute(m, dur, rng, vel=1.0):
    f = hz(m)
    n = int((dur + 0.12) * RATE)
    t = np.arange(n) / RATE
    vib = 1 + 0.004 * np.sin(2 * np.pi * 5.2 * t) * np.clip((t - 0.18) / 0.3, 0, 1)
    ph = 2 * np.pi * np.cumsum(f * vib) / RATE
    tone = np.sin(ph) + 0.22 * np.sin(2 * ph) + 0.07 * np.sin(3 * ph)
    breath = bandpass(rng.normal(0, 1, n), f * 2, 3.0) * 0.18
    chiff = np.exp(-t / 0.025) * bandpass(rng.normal(0, 1, n), f * 3, 1.5) * 0.4
    return (tone + breath + chiff) * adsr(n, 0.05, 0.1, 0.85, 0.11) * 0.35 * vel


def celesta(m, dur, rng, vel=1.0):
    f = hz(m)
    n = int((dur + 1.8) * RATE)
    t = np.arange(n) / RATE
    out = np.zeros(n)
    for ratio, amp, dec in ((1, 1.0, 1.4), (2.0, 0.35, 0.6), (3.01, 0.18, 0.35), (4.17, 0.08, 0.2), (5.43, 0.04, 0.12)):
        out += amp * np.sin(2 * np.pi * f * ratio * t) * np.exp(-t / dec)
    out *= np.clip(t / 0.003, 0, 1)
    return out * 0.28 * vel


def fiddle(m, dur, rng, vel=1.0):
    f = hz(m)
    n = int((dur + 0.08) * RATE)
    t = np.arange(n) / RATE
    vib = 1 + 0.006 * np.sin(2 * np.pi * 5.8 * t) * np.clip((t - 0.12) / 0.2, 0, 1)
    ph = np.cumsum(f * vib) / RATE
    saw = 2 * (ph % 1) - 1
    s = bandpass(saw, 900, 0.8) * 0.6 + bandpass(saw, 2400, 1.4) * 0.3 + saw * 0.08
    bow = 1 + 0.08 * rng.normal(0, 1, n) * np.exp(-t / 0.05)
    return s * bow * adsr(n, 0.03, 0.08, 0.8, 0.07) * 0.32 * vel


def horn(m, dur, rng, vel=1.0):
    f = hz(m)
    n = int((dur + 0.2) * RATE)
    t = np.arange(n) / RATE
    ph = np.cumsum(f * (1 + 0.002 * np.sin(2 * np.pi * 4.5 * t))) / RATE
    saw = 2 * (ph % 1) - 1
    s = lowpass(saw, 700) * 0.8 + lowpass(saw, 1600) * 0.25
    return s * adsr(n, 0.09, 0.15, 0.8, 0.2) * 0.35 * vel


def pad(notes, dur, rng, vel=1.0):
    n = int((dur + 1.2) * RATE)
    t = np.arange(n) / RATE
    out = np.zeros(n)
    for m in notes:
        for det in (-0.12, 0.0, 0.11):
            f = hz(m + det / 1.0)
            ph = (f * t + rng.uniform(0, 1)) % 1
            out += (2 * ph - 1)
    out = lowpass(out, 900) / (3 * len(notes))
    return out * adsr(n, 0.9, 0.5, 0.85, 1.2) * 0.3 * vel


def frame_drum(dur, rng, vel=1.0, low=True):
    n = int(0.6 * RATE)
    t = np.arange(n) / RATE
    f0 = 95 if low else 180
    body = np.sin(2 * np.pi * np.cumsum(f0 * (1 + 0.8 * np.exp(-t / 0.02))) / RATE) * np.exp(-t / (0.22 if low else 0.08))
    slap = bandpass(rng.normal(0, 1, n), 1800 if low else 3200, 1.0) * np.exp(-t / 0.012)
    return (body * 0.8 + slap * 0.35) * 0.55 * vel


def taiko(dur, rng, vel=1.0):
    n = int(1.4 * RATE)
    t = np.arange(n) / RATE
    body = np.sin(2 * np.pi * np.cumsum(58 * (1 + 1.2 * np.exp(-t / 0.03))) / RATE) * np.exp(-t / 0.45)
    skin = lowpass(rng.normal(0, 1, n), 900) * np.exp(-t / 0.05)
    return (body + 0.4 * skin) * 0.8 * vel


def shaker(dur, rng, vel=1.0):
    n = int(0.12 * RATE)
    t = np.arange(n) / RATE
    return bandpass(rng.normal(0, 1, n), 7000, 1.0) * np.exp(-t / 0.03) * 0.12 * vel


# ---------------------------------------------------------------- arrangement

class Track:
    def __init__(self, bpm, bar_beats, bars, seed):
        self.beat = 60.0 / bpm
        self.bar_beats = bar_beats
        self.len = int((bars * bar_beats * self.beat + 4.0) * RATE)
        self.L = np.zeros(self.len)
        self.R = np.zeros(self.len)
        self.rng = np.random.default_rng(seed)

    def add(self, sig, beat_pos, pan=0.0, gain=1.0, human=0.012):
        t = beat_pos * self.beat + self.rng.uniform(-human, human)
        i = max(0, int(t * RATE))
        j = min(self.len, i + len(sig))
        if j <= i:
            return
        sig = sig[:j - i] * gain
        self.L[i:j] += sig * np.sqrt(0.5 * (1 - pan))
        self.R[i:j] += sig * np.sqrt(0.5 * (1 + pan))

    def melody(self, inst, notes, start_bar, pan=0.0, gain=1.0, octave_shift=0, legato=1.0):
        """notes: list of (note or None, beats)."""
        pos = start_bar * self.bar_beats
        for n, b in notes:
            if n is not None:
                vel = 0.9 + 0.2 * self.rng.random()
                self.add(inst(midi(n) + octave_shift, b * self.beat * legato, self.rng, vel), pos, pan, gain)
            pos += b

    def arp(self, inst, chords, start_bar, pattern, step, pan=0.0, gain=1.0, octave=3):
        """pattern indexes into [root, 3rd, 5th, oct, 10th, 12th]; None = rest."""
        for k, c in enumerate(chords):
            r, th, fi = chord(c, octave)
            tones = [r, th, fi, r + 12, th + 12, fi + 12, r - 12]
            for s, idx in enumerate(pattern):
                if idx is None:
                    continue
                pos = (start_bar + k) * self.bar_beats + s * step
                accent = 1.0 if s == 0 else 0.75 + 0.15 * self.rng.random()
                self.add(inst(tones[idx], step * self.beat * 1.5, self.rng, accent), pos, pan, gain)

    def pads(self, chords, start_bar, pan=0.0, gain=1.0, octave=3, bars_each=1):
        for k, c in enumerate(chords):
            dur = self.bar_beats * self.beat * bars_each
            self.add(pad(chord(c, octave), dur, self.rng), (start_bar + k * bars_each) * self.bar_beats, pan, gain, 0)

    def drums(self, inst, hits, start_bar, bars, pan=0.0, gain=1.0):
        """hits: list of (beat offset in bar, velocity)."""
        for b in range(bars):
            for off, v in hits:
                self.add(inst(0, self.rng, v), (start_bar + b) * self.bar_beats + off, pan, gain, 0.006)

    def render(self, name, hall=2.2, wet=0.22, fade_in=0.0):
        mix = np.stack([self.L, self.R])
        rev = reverb(mix, hall)
        out = mix * (1 - wet) + rev * wet
        tail = int(3.0 * RATE)
        out[:, -tail:] *= np.linspace(1, 0, tail) ** 2
        if fade_in:
            k = int(fade_in * RATE)
            out[:, :k] *= np.linspace(0, 1, k)
        peak = np.max(np.abs(out))
        out = out / peak * 0.80
        write_ogg(name, out)
        rms = np.sqrt(np.mean(out ** 2))
        print(f"{name}: {out.shape[1] / RATE:.1f}s rms={20 * np.log10(rms):.1f} dBFS")


def reverb(mix, seconds):
    """Convolution hall: decorrelated decaying noise per channel, darker as it decays."""
    rng = np.random.default_rng(7)
    n = int(seconds * RATE)
    t = np.arange(n) / RATE
    out = []
    for ch in range(2):
        ir = rng.normal(0, 1, n) * np.exp(-6.9 * t / seconds)
        ir = 0.6 * lowpass(ir, 2500) + 0.4 * lowpass(ir, 900)
        ir[: int(0.012 * RATE)] = 0
        ir /= np.sqrt(np.sum(ir ** 2))
        size = mix.shape[1] + n
        nfft = 1 << (size - 1).bit_length()
        y = np.fft.irfft(np.fft.rfft(mix[ch], nfft) * np.fft.rfft(ir, nfft), nfft)[: mix.shape[1]]
        out.append(y)
    return np.stack(out)


def write_ogg(name, stereo):
    os.makedirs(OUT, exist_ok=True)
    pcm = (np.clip(stereo.T, -1, 1) * 32767).astype("<i2")
    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tmp:
        path = tmp.name
    with wave.open(path, "wb") as w:
        w.setnchannels(2)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(pcm.tobytes())
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", path, "-c:a", "libvorbis", "-q:a", "2",
                    os.path.join(OUT, name + ".ogg")], check=True)
    os.unlink(path)


# ---------------------------------------------------------------- the pieces

def town_day():
    """'Hearth Morning': D dorian, 84 bpm, lute arpeggios with a flute tune; intro, A, B, A', outro."""
    T = Track(84, 4, 32, 11)
    A = ["Dm", "C", "G", "Dm", "Dm", "F", "C", "Am"]
    B = ["F", "C", "G", "Dm", "F", "C", "Am", "G"]
    form = ["Dm", "C", "G", "Dm"] + A + B + A + ["Dm", "C", "G", "Dm"]
    T.arp(lute, form, 0, [6, 2, 3, 1, 2, 3, 1, 2], 0.5, pan=-0.25, gain=0.85)
    tune_a = [("A4", 1.5), ("G4", .5), ("A4", 1), ("D5", 1),
              ("C5", 1.5), ("B4", .5), ("G4", 2),
              ("B4", 1), ("D5", 1), ("C5", .5), ("B4", .5), ("A4", 1),
              ("A4", 3), (None, 1),
              ("D5", 1), ("E5", .5), ("F5", .5), ("E5", 1), ("D5", 1),
              ("C5", 1.5), ("A4", .5), ("C5", 1), ("F5", 1),
              ("E5", 1.5), ("D5", .5), ("C5", 1), ("G4", 1),
              ("A4", 1), ("C5", 1), ("D5", 2)]
    tune_b = [("A5", 2), ("G5", 1), ("F5", 1),
              ("E5", 2), ("G5", 1), ("E5", 1),
              ("D5", 1.5), ("E5", .5), ("D5", 1), ("B4", 1),
              ("A4", 3), (None, 1),
              ("F5", 1), ("G5", 1), ("A5", 1), ("C6", 1),
              ("G5", 2), ("E5", 1), ("C5", 1),
              ("E5", 1), ("D5", 1), ("C5", 1), ("B4", 1),
              ("B4", 2), ("D5", 1), (None, 1)]
    T.melody(flute, tune_a, 4, pan=0.2, gain=0.9)
    T.melody(flute, tune_b, 12, pan=0.2, gain=0.9)
    T.melody(flute, tune_a, 20, pan=0.2, gain=0.85)
    T.melody(harp, tune_a, 20, pan=-0.45, gain=0.35, octave_shift=-12)   # counter-voice in A'
    T.pads(B + A, 12, gain=0.55, octave=3)
    T.pads(["Dm", "C", "G", "Dm"], 28, gain=0.45, octave=3)
    T.melody(harp, [("D5", 2), ("A4", 2), ("D4", 4)], 31, pan=0.1, gain=0.5)
    T.render("town_day", hall=2.4, wet=0.24)


def town_night():
    """'Lantern Night': A minor waltz, 66 bpm, harp arpeggios, low flute, pad."""
    T = Track(66, 3, 28, 23)
    prog = ["Am", "F", "C", "G", "Am", "F", "E", "Am"]
    form = ["Am", "F", "Am", "F"] + prog + prog + ["F", "G", "Am", "Am"] + ["Am", "F", "E", "Am"]
    T.arp(harp, form, 0, [6, 2, 3, 4, 2, 3], 0.5, pan=-0.2, gain=0.8)
    T.pads(form, 0, gain=0.5, octave=3)
    tune = [("E5", 2), ("D5", 1), ("C5", 2), ("A4", 1), ("G4", 1.5), ("A4", .5), ("C5", 1), ("B4", 3),
            ("A4", 2), ("C5", 1), ("F5", 2), ("E5", 1), ("D5", 1.5), ("C5", .5), ("B4", 1), ("A4", 3)]
    tune2 = [("C5", 2), ("D5", 1), ("E5", 2), ("G5", 1), ("F5", 1.5), ("E5", .5), ("D5", 1), ("E5", 3),
             ("A5", 2), ("G5", 1), ("F5", 2), ("D5", 1), ("E5", 1.5), ("D5", .5), ("B4", 1), ("A4", 3)]
    T.melody(flute, tune, 4, pan=0.25, gain=0.75, octave_shift=-12)
    T.melody(flute, tune2, 12, pan=0.25, gain=0.75, octave_shift=-12)
    T.melody(celesta, [("E5", 3), ("C5", 3), ("A4", 6)], 20, pan=0.35, gain=0.5)
    T.melody(celesta, [("A5", 3), ("E5", 3), ("C5", 3), ("A4", 3)], 24, pan=0.35, gain=0.45)
    T.render("town_night", hall=3.0, wet=0.32, fade_in=1.5)


def town_winter():
    """'Frost Hearth': E minor, 72 bpm, celesta tune over a slow pad and sparse lute."""
    T = Track(72, 4, 24, 37)
    prog = ["Em", "C", "G", "D", "Em", "C", "Am", "B"]
    form = ["Em", "C", "Em", "C"] + prog + prog + ["C", "D", "Em", "Em"]
    T.pads(form, 0, gain=0.6, octave=3)
    T.arp(lute, form, 0, [6, None, 2, None, 3, None, 2, None], 0.5, pan=-0.3, gain=0.55)
    tune = [("B4", 1.5), ("E5", .5), ("G5", 1), ("F#5", 1), ("E5", 2), ("G4", 2),
            ("B4", 1), ("D5", 1), ("A5", 1.5), ("G5", .5), ("F#5", 4),
            ("E5", 1.5), ("G5", .5), ("B5", 1), ("A5", 1), ("G5", 2), ("E5", 2),
            ("C5", 1), ("E5", 1), ("A5", 1), ("G5", 1), ("F#5", 2), ("D#5", 2)]
    T.melody(celesta, tune, 4, pan=0.2, gain=0.85)
    T.melody(celesta, tune, 12, pan=0.2, gain=0.8)
    T.melody(flute, tune, 12, pan=-0.1, gain=0.45, octave_shift=-12)
    T.melody(celesta, [("E5", 4), ("B4", 4), ("G4", 4), ("E4", 4)], 20, pan=0.1, gain=0.6)
    T.render("town_winter", hall=3.2, wet=0.34, fade_in=1.0)


def festival():
    """'Market Jig': G major 6/8 (bar = 6 eighths), fiddle tune, lute bum-chick, frame drum, shaker."""
    T = Track(330, 6, 24, 51)   # one "beat" = an eighth note at ~110 dotted-quarter bpm
    prog = ["G", "C", "G", "D", "G", "C", "D", "G"]
    form = prog + prog + prog
    T.arp(lute, form, 0, [6, None, None, 2, 3, None], 1.0, pan=-0.3, gain=0.7)
    T.drums(lambda m, r, v: frame_drum(0, r, v, True), [(0, 1.0), (3, 0.7)], 0, 24, pan=0.0, gain=0.7)
    T.drums(lambda m, r, v: frame_drum(0, r, v, False), [(2, 0.5), (5, 0.6)], 8, 16, pan=0.1, gain=0.6)
    T.drums(lambda m, r, v: shaker(0, r, v), [(i, 0.6 + 0.4 * (i % 3 == 0)) for i in range(6)], 8, 16, pan=0.4, gain=1.0)
    a = [("D5", 2), ("B4", 1), ("G4", 2), ("B4", 1), ("C5", 2), ("E5", 1), ("G5", 2), ("E5", 1),
         ("D5", 2), ("B4", 1), ("G4", 1), ("A4", 1), ("B4", 1), ("A4", 3), ("D4", 3),
         ("D5", 2), ("B4", 1), ("G4", 2), ("B4", 1), ("C5", 2), ("E5", 1), ("G5", 2), ("E5", 1),
         ("F#5", 1), ("E5", 1), ("D5", 1), ("A4", 1), ("B4", 1), ("C5", 1), ("B4", 3), ("G4", 3)]
    b = [("G5", 1), ("F#5", 1), ("G5", 1), ("E5", 3), ("C5", 1), ("D5", 1), ("E5", 1), ("G5", 3),
         ("B5", 2), ("A5", 1), ("G5", 1), ("F#5", 1), ("E5", 1), ("D5", 3), ("A4", 3),
         ("G5", 1), ("F#5", 1), ("G5", 1), ("E5", 3), ("C5", 1), ("D5", 1), ("E5", 1), ("G5", 3),
         ("F#5", 1), ("A5", 1), ("F#5", 1), ("D5", 1), ("E5", 1), ("F#5", 1), ("G5", 3), (None, 3)]
    T.melody(fiddle, a, 0, pan=0.2, gain=0.9, legato=0.92)
    T.melody(fiddle, b, 8, pan=0.2, gain=0.9, legato=0.92)
    T.melody(fiddle, a, 16, pan=0.2, gain=0.9, legato=0.92)
    T.melody(flute, a, 16, pan=-0.2, gain=0.5, octave_shift=12, legato=0.9)
    T.render("festival", hall=1.6, wet=0.16)


def battle():
    """'Drums at the Palisade': D minor, 100 bpm, taiko pattern, horn calls, tense pad and low strings."""
    T = Track(100, 4, 20, 67)
    T.drums(lambda m, r, v: taiko(0, r, v), [(0, 1.0), (1.5, 0.6), (2, 0.85), (3.5, 0.55)], 0, 20, pan=0.0, gain=0.9)
    T.drums(lambda m, r, v: frame_drum(0, r, v, False), [(i * 0.5, 0.35 + 0.25 * (i % 2 == 0)) for i in range(8)], 4, 16, pan=0.3, gain=0.55)
    prog = ["Dm", "Dm", "Bb", "C", "Dm", "Dm", "Bb", "A"]
    T.pads(["Dm", "Dm", "Dm", "Dm"] + prog + prog, 0, gain=0.6, octave=2)
    T.arp(fiddle, ["Dm", "Dm", "Bb", "C", "Dm", "Dm", "Bb", "A"] * 2, 4, [6, 0, 6, 0, 6, 0, 2, 0], 0.5, pan=-0.35, gain=0.45, octave=2)
    call = [("D4", 1.5), ("A4", .5), ("A4", 2), ("F4", 1), ("G4", 1), ("A4", 2),
            ("Bb4", 1.5), ("A4", .5), ("G4", 1), ("F4", 1), ("E4", 2), ("A3", 2)]
    T.melody(horn, call, 4, pan=0.15, gain=0.9)
    T.melody(horn, call, 12, pan=0.15, gain=0.9)
    T.melody(horn, call, 12, pan=-0.15, gain=0.55, octave_shift=-12)
    T.render("battle", hall=2.0, wet=0.2)


def write_mono(folder, name, x):
    path_dir = os.path.join(OUT, "..", folder)
    os.makedirs(path_dir, exist_ok=True)
    x = x / np.max(np.abs(x)) * 0.8
    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tmp:
        path = tmp.name
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes((x * 32767).astype("<i2").tobytes())
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", path, "-c:a", "libvorbis", "-q:a", "4",
                    os.path.join(path_dir, name + ".ogg")], check=True)
    os.unlink(path)


def ui():
    """Interface: a soft wooden tock for buttons, a paper swish with a tiny chime for opening a panel."""
    rng = np.random.default_rng(3)
    n = int(0.09 * RATE)
    t = np.arange(n) / RATE
    tock = np.sin(2 * np.pi * np.cumsum(820 * (1 + 0.3 * np.exp(-t / 0.004))) / RATE) * np.exp(-t / 0.018)
    tock += bandpass(rng.normal(0, 1, n), 2600, 1.2) * np.exp(-t / 0.006) * 0.5
    tock[:16] *= np.linspace(0, 1, 16)
    write_mono("ui", "click", tock)
    n = int(0.75 * RATE)
    t = np.arange(n) / RATE
    noise = rng.normal(0, 1, n)
    swish = np.zeros(n)
    for k, c in enumerate((1600, 2400, 3400, 4600)):
        swish += bandpass(noise, c, 1.5) * np.exp(-((t - 0.05 - 0.03 * k) / 0.05) ** 2)
    chime = celesta(midi("E6"), 0.3, rng) + 0.6 * celesta(midi("B6"), 0.3, rng)
    chime = np.concatenate([np.zeros(int(0.07 * RATE)), chime])[:n]
    chime = np.pad(chime, (0, n - len(chime)))
    write_mono("ui", "open", swish * 0.5 + chime * 1.4)
    print("ui sounds written")


if __name__ == "__main__":
    import sys
    only = set(sys.argv[1:])
    for fn in (town_day, town_night, town_winter, festival, battle, ui):
        if not only or fn.__name__ in only:
            fn()
