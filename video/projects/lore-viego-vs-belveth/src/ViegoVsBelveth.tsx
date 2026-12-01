import React from 'react';
import {AbsoluteFill, Easing, OffthreadVideo, Sequence, interpolate, staticFile, useCurrentFrame} from 'remotion';
import './fonts';
import edl from './edl.json'; // = inbox/edl.json + freeze/mirror marks, written by pipeline/prep_clips.py
import data from './words.json'; // = inbox/words.json + NOTES fixes, written by pipeline/words.py
import {Captions, GOLD, GREEN, LILAC, Word, buildChunks} from './Captions';
import {shakeAt} from './camera';
import {Cam, Key, Stream, camAt, place, toScreen} from './fx';
import {Living} from './Living';

// Copied from lore-aatrox-vs-mordekaiser/src/AatroxVsMordekaiser.tsx: the Veo clips cut by inbox/edl.json
// (pipeline/prep_clips.py -> public/bg.mp4), white flashes + shakes on the hits, word captions, hook plate
// «ВИЕГО vs БЕЛЬВЕТ», end card «Кого столкнуть следующим? 👇» on the closing 00.
// 15.png / 16.png have no Veo clip: drawn as living pictures (Living.tsx from lore-kayn-vs-viego) over the placeholder
// still in bg.mp4 — depth parallax, push 1.0 -> 1.12, 15: gold -> violet particles into Bel'Veth's lips (the second 15
// is mirrored and framed tighter), 16: sea ripples + glints, the mist top left drifts out of frame.
// Accents (NOTES): «врывается» 68.9 flash + shake; «И тонет» 71.9 0.3 s freeze + darkening; «Изольду» 81.0 hush
// around the word + golden flash; «Лицо. Голос. Улыбку.» soft gold -> violet pulse on each word, no shake.
export const FPS = 30;
export const FRAMES = data.frames;

type Seg = (typeof edl.segments)[number] & {freeze?: {at: number; dur: number}; mirror?: boolean};
const SEGS = (edl.segments as Seg[]).map((s) => {
	const f0 = Math.round(s.start * FPS);
	const f1 = Math.round((s.start + s.dur) * FPS);
	return {...s, f0, f1, nHold: Math.round(s.hold * FPS), name: s.file.replace(/\.\w+$/, '')};
});
const t = (sec: number) => Math.round(sec * FPS);
const WORDS = data.words as Word[];
const at = (w: string, after = 0) => WORDS.find((x) => x.w === w && x.s >= after)!.s;
const HOLDS = SEGS.filter((s) => s.nHold >= 3);
const FREEZES = SEGS.filter((s) => s.freeze).map((s) => ({from: t(s.freeze!.at), to: t(s.freeze!.at) + t(s.freeze!.dur), end: s.f1}));
const HOOK_END = SEGS[1].f0; // 0–2.1 s: split 00 x1.3 with the title plate, no captions
const HITS = [t(at('врывается'))];
const FLASHES = [0, ...HITS];
const SHAKES: [number, number][] = HITS.map((f) => [f, 16]);
const SINK = t(at('тонет')); // freeze + darkening
const ISOLDE = t(at('Изольду')); // hush around the word, golden flash on it
const PULSES = ['Лицо', 'Голос', 'Улыбку'].map((w) => t(at(w, 83)));
const CHUNKS = buildChunks(WORDS, FPS);
const CARD_FROM = t(at('Кого', 97)) - 1; // closing 00, on «Кого столкнуть следующим?»

// ---------- living pictures ----------
const C = (z: number, cx: number, cy: number): Cam => ({z, cx, cy});
const LIN = (x: number) => x;
type Def = {cam: (D: number) => Key[]; par: [[number, number], [number, number]]; flow?: number; glow?: number; wave?: number;
	drift?: (k: number) => [number, number]; clear?: (k: number) => number; stream?: boolean};
const LIVING: Record<number, Def> = {
	// 15 «И начинает есть. Лицо. Голос. Улыбку.»: whole picture, push 1.0 -> 1.12 towards the mouth
	18: {cam: (D) => [[0, C(1, 0.45, 0.36)], [D, C(1.12, 0.5, 0.3), LIN]], par: [[-1.2, -0.2], [1.2, 0.2]], flow: 1.2, glow: 0.2, stream: true},
	// 16 «Побеждает Бельвет.»: dawn by the sea, the mist slides out top left
	19: {cam: (D) => [[0, C(1, 0.5, 0.52)], [D, C(1.12, 0.47, 0.5), LIN]], par: [[1.2, 0.2], [-1, -0.2]], flow: 0.8, glow: 0.2, wave: 1,
		drift: (k) => [0.16 * k, 0.1 * k], clear: (k) => Easing.inOut(Easing.sin)(Math.min(1, k * 1.15))},
	// 15 again «а она съела причину этого горя»: mirrored, tighter on Bel'Veth's face
	21: {cam: (D) => [[0, C(1.14, 0.56, 0.3)], [D, C(1.26, 0.6, 0.26), LIN]], par: [[1.2, 0.3], [-1.2, -0.2]], flow: 1.2, glow: 0.25, stream: true},
};
// image points of 15.png (0..1): Isolde's face -> bend of the golden stream -> Bel'Veth's lips
const FACE = [0.24, 0.42] as const;
const BEND = [0.4, 0.26] as const;
const LIPS = [0.635, 0.235] as const;

const LivingSeg: React.FC<{i: number; dur: number; img: string; mirror?: boolean}> = ({i, dur, img, mirror}) => {
	const f = useCurrentFrame();
	const def = LIVING[i];
	const D = dur / FPS;
	const ts = f / FPS;
	const k = Math.min(1, ts / D);
	const cam = camAt(def.cam(D), ts);
	const p = place(cam);
	const e = Easing.inOut(Easing.sin)(k);
	const par: [number, number] = [def.par[0][0] + (def.par[1][0] - def.par[0][0]) * e, def.par[0][1] + (def.par[1][1] - def.par[0][1]) * e];
	const pt = (q: readonly [number, number]) => toScreen(cam, q[0], q[1]);
	return (
		<AbsoluteFill style={{transform: mirror ? 'scaleX(-1)' : undefined}}>
			<Living img={img} t={ts + i} par={par} focus={[cam.cx, cam.cy]} uvOff={[-p.x / p.W, -p.y / p.H]} uvScale={[1080 / p.W, 1920 / p.H]}
				flow={def.flow} glow={def.glow} wave={def.wave} drift={def.drift?.(k)} clear={def.clear?.(k)} red={0} seed={i * 7.3} />
			{def.stream && <Stream t={ts} seed={`s${i}`} n={70} a={pt(FACE)} b={pt(BEND)} c={pt(LIPS)} />}
		</AbsoluteFill>
	);
};

// ---------- plates ----------
const FRAME = {background: 'rgba(10,8,14,0.82)', color: '#fff', fontFamily: 'Montserrat, "Noto Color Emoji"', fontWeight: 900} as const;
const SHADOW = '0 4px 6px rgba(0,0,0,0.6), 0 8px 26px rgba(0,0,0,0.9)';

const HookPlate: React.FC<{f: number}> = ({f}) => {
	if (f >= HOOK_END) return null;
	const pop = (d: number) => interpolate(f - d, [0, 6], [0.5, 1], {extrapolateLeft: 'clamp', extrapolateRight: 'clamp', easing: Easing.out(Easing.back(2.2))});
	const op = (d: number) => interpolate(f - d, [0, 3], [0, 1], {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'});
	const out = interpolate(f, [HOOK_END - 4, HOOK_END], [1, 0], {extrapolateLeft: 'clamp'});
	const line = (text: string, color: string, size: number, d: number) => (
		<div style={{color, fontSize: size, transform: `scale(${pop(d)})`, opacity: op(d), textShadow: `${SHADOW}, 0 0 40px ${color}88`}}>{text}</div>
	);
	return (
		<AbsoluteFill style={{justifyContent: 'center', alignItems: 'center', opacity: out}}>
			<div style={{
				...FRAME, textAlign: 'center', lineHeight: 1.0, letterSpacing: -2, padding: '34px 44px 40px', borderRadius: 32,
				transform: `scale(${pop(0)})`, border: `5px solid ${GREEN}`, boxShadow: `0 0 0 5px ${LILAC}, 0 0 60px rgba(0,0,0,0.8)`,
			}}>
				{line('ВИЕГО', GREEN, 136, 0)}
				{line('vs', '#fff', 90, 10)}
				{line('БЕЛЬВЕТ', LILAC, 128, 18)}
			</div>
		</AbsoluteFill>
	);
};

const EndCard: React.FC<{f: number}> = ({f}) => {
	if (f < 0) return null;
	const s = interpolate(f, [0, 7], [0.6, 1], {extrapolateRight: 'clamp', easing: Easing.out(Easing.back(2))});
	return (
		<div style={{position: 'absolute', left: 0, width: 1080, top: 250, display: 'flex', justifyContent: 'center'}}>
			<div style={{
				...FRAME, transform: `scale(${s})`, opacity: Math.min(1, f / 4), padding: '26px 48px', borderRadius: 28, textAlign: 'center',
				border: `5px solid ${GREEN}`, boxShadow: `0 0 0 5px ${LILAC}, 0 0 50px rgba(199,125,255,0.45)`, fontSize: 66, lineHeight: 1.1, letterSpacing: -1,
			}}>
				КОГО СТОЛКНУТЬ
				<br />
				СЛЕДУЮЩИМ? <span style={{display: 'inline-block', transform: `translateY(${Math.sin(f / 3) * 6}px)`}}>👇</span>
			</div>
		</div>
	);
};

// ---------- accents ----------
const clamp01 = {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'} as const;
const darkAt = (f: number) => Math.max(
	interpolate(f, [SINK, SINK + 4, SINK + 27, SINK + 42], [0, 0.55, 0.55, 0], clamp01), // «И тонет»
	interpolate(f, [ISOLDE - 18, ISOLDE - 2, ISOLDE + 14, ISOLDE + 24], [0, 0.5, 0.5, 0], clamp01), // hush around «Изольду»
);
const Pulse: React.FC<{f: number}> = ({f}) => {
	const d = PULSES.map((p) => f - p).find((x) => x >= 0 && x < 20);
	if (d === undefined) return null;
	const k = d / 20;
	const col = k < 0.45 ? GOLD : LILAC;
	const op = interpolate(d, [0, 3, 20], [0, 0.28, 0]);
	return (
		<AbsoluteFill style={{mixBlendMode: 'screen', opacity: op,
			background: `radial-gradient(ellipse 70% 55% at 50% 40%, ${col}, ${col}55 45%, rgba(0,0,0,0) 80%)`}} />
	);
};

export const ViegoVsBelveth: React.FC = () => {
	const f = useCurrentFrame();
	const hold = HOLDS.find((h) => f >= h.f1 - h.nHold && f < h.f1);
	const fz = FREEZES.find((z) => f >= z.from && f < z.end);
	const zoom = hold
		? interpolate(f, [hold.f1 - hold.nHold, hold.f1 - 1], [1, 1.04], {easing: Easing.inOut(Easing.sin)})
		: fz ? interpolate(f, [fz.from, fz.to], [1, 1.06], {extrapolateRight: 'clamp', easing: Easing.out(Easing.cubic)}) : 1;
	const flash = FLASHES.map((s) => f - s).find((d) => d >= 0 && d < 2);
	const gold = f < ISOLDE ? 0 : interpolate(f - ISOLDE, [0, 2, 14], [0.7, 0.7, 0], {extrapolateRight: 'clamp'});
	const dark = darkAt(f);
	const sh = shakeAt(f, SHAKES);
	const shaking = sh.x !== 0 || sh.y !== 0;
	return (
		<AbsoluteFill style={{background: '#000'}}>
			<AbsoluteFill style={{transform: `translate(${sh.x}px, ${sh.y}px) scale(${shaking ? 1.02 : 1})`}}>
				<AbsoluteFill style={{transform: `scale(${zoom})`}}>
					<OffthreadVideo src={staticFile('bg.mp4')} muted />
				</AbsoluteFill>
				{SEGS.map((s, i) => LIVING[i] && (
					<Sequence key={i} from={s.f0} durationInFrames={s.f1 - s.f0} name={`living ${s.name}`}>
						<LivingSeg i={i} dur={s.f1 - s.f0} img={s.name} mirror={s.mirror} />
					</Sequence>
				))}
			</AbsoluteFill>
			{dark > 0 && <AbsoluteFill style={{background: 'radial-gradient(ellipse at 50% 45%, rgba(0,0,0,0.55), #000 85%)', opacity: dark}} />}
			<Pulse f={f} />
			{gold > 0 && <AbsoluteFill style={{background: `radial-gradient(ellipse at 50% 45%, #fff3c4, ${GOLD} 45%, #8a5a00)`, mixBlendMode: 'screen', opacity: gold}} />}
			{flash !== undefined && <AbsoluteFill style={{background: '#fff', opacity: flash === 0 ? 0.85 : 0.4}} />}
			<HookPlate f={f} />
			<Captions chunks={CHUNKS} from={HOOK_END} />
			<EndCard f={f - CARD_FROM} />
		</AbsoluteFill>
	);
};
