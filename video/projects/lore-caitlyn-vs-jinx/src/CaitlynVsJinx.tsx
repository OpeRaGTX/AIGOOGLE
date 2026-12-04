import React from 'react';
import {AbsoluteFill, Easing, OffthreadVideo, interpolate, staticFile, useCurrentFrame} from 'remotion';
import './fonts';
import edl from './edl.json'; // = inbox/edl.json + freeze marks, written by pipeline/prep_clips.py
import data from './words.json'; // = inbox/words.json + NOTES fixes, written by pipeline/words.py
import {Captions, GOLD, PINK, Word, buildChunks} from './Captions';
import {shakeAt} from './camera';

// Copied from lore-aatrox-vs-mordekaiser/src/AatroxVsMordekaiser.tsx: the Veo clips cut by inbox/edl.json
// (pipeline/prep_clips.py -> public/bg.mp4), white flashes + shakes on the hits, word captions, hook plate
// «КЕЙТЛИН vs ДЖИНКС» over the 00 split, end card «Кого столкнуть следующим? 👇» on the closing 00.
// Accents (NOTES): «Она считает.» 65.6 — 0.3 s freeze + slight push, quiet (picture dimmed a little, no flash/shake);
// «стреляет» 71.1 — golden flash + shake; «Взрыв» 76.3 — full white flash + heavy shake; «Щелчок наручников» 80.5 —
// short freeze + a metallic glint sweeping across the frame.
export const FPS = 30;
export const FRAMES = data.frames;

type Seg = (typeof edl.segments)[number] & {freeze?: {at: number; dur: number}};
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
const HOOK_END = SEGS[1].f0; // 0–1.58 s: split 00 x1.3 with the title plate, no captions
const COUNT = FREEZES[0]; // «Она считает.»
const SHOT = t(at('стреляет', 70));
const BOOM = t(at('Взрыв'));
const CLICK = t(at('Щелчок'));
const FLASHES = [0];
const SHAKES: [number, number][] = [[SHOT, 16], [BOOM, 30]];
const CHUNKS = buildChunks(WORDS, FPS);
const CARD_FROM = t(at('Кого', 92)) - 1; // closing 00, on «Кого столкнуть следующим?»

const Glint: React.FC<{f: number}> = ({f}) => {
	const d = f - CLICK;
	if (d < 0 || d > 12) return null;
	const x = interpolate(d, [0, 12], [-15, 115], {easing: Easing.inOut(Easing.cubic)});
	return (
		<AbsoluteFill style={{mixBlendMode: 'screen', opacity: interpolate(d, [0, 2, 10, 12], [0, 1, 1, 0]),
			background: `linear-gradient(115deg, rgba(0,0,0,0) ${x - 22}%, rgba(180,200,225,0.45) ${x - 8}%, rgba(255,255,255,1) ${x - 1}%, rgba(255,255,255,1) ${x + 1}%, rgba(180,200,225,0.45) ${x + 8}%, rgba(0,0,0,0) ${x + 22}%)`}} />
	);
};

const FRAME = {background: 'rgba(10,8,12,0.82)', color: '#fff', fontFamily: 'Montserrat, "Noto Color Emoji"', fontWeight: 900} as const;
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
				transform: `scale(${pop(0)})`, border: `5px solid ${GOLD}`, boxShadow: `0 0 0 5px ${PINK}, 0 0 60px rgba(0,0,0,0.8)`,
			}}>
				{line('КЕЙТЛИН', GOLD, 132, 0)}
				{line('vs', '#fff', 90, 10)}
				{line('ДЖИНКС', PINK, 140, 18)}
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
				border: `5px solid ${GOLD}`, boxShadow: `0 0 0 5px ${PINK}, 0 0 50px rgba(255,79,216,0.45)`, fontSize: 66, lineHeight: 1.1, letterSpacing: -1,
			}}>
				КОГО СТОЛКНУТЬ
				<br />
				СЛЕДУЮЩИМ? <span style={{display: 'inline-block', transform: `translateY(${Math.sin(f / 3) * 6}px)`}}>👇</span>
			</div>
		</div>
	);
};

export const CaitlynVsJinx: React.FC = () => {
	const f = useCurrentFrame();
	const hold = HOLDS.find((h) => f >= h.f1 - h.nHold && f < h.f1);
	const fz = FREEZES.find((z) => f >= z.from && f < z.end);
	const zoom = hold
		? interpolate(f, [hold.f1 - hold.nHold, hold.f1 - 1], [1, 1.04], {easing: Easing.inOut(Easing.sin)})
		: fz ? interpolate(f, [fz.from, fz.to], [1, fz === COUNT ? 1.06 : 1.03], {extrapolateRight: 'clamp', easing: Easing.out(Easing.cubic)}) : 1;
	const flash = FLASHES.map((s) => f - s).find((d) => d >= 0 && d < 2);
	const gold = f < SHOT ? 0 : interpolate(f - SHOT, [0, 2, 10], [0.75, 0.75, 0], {extrapolateRight: 'clamp'});
	const boom = f < BOOM ? 0 : interpolate(f - BOOM, [0, 2, 10], [1, 1, 0], {extrapolateRight: 'clamp'});
	const hush = interpolate(f, [COUNT.from - 3, COUNT.from + 3, COUNT.to, COUNT.end], [0, 0.3, 0.3, 0], {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'});
	const sh = shakeAt(f, SHAKES);
	const shaking = sh.x !== 0 || sh.y !== 0;
	return (
		<AbsoluteFill style={{background: '#000'}}>
			<AbsoluteFill style={{transform: `translate(${sh.x}px, ${sh.y}px) scale(${shaking ? 1.02 : 1})`}}>
				<AbsoluteFill style={{transform: `scale(${zoom})`}}>
					<OffthreadVideo src={staticFile('bg.mp4')} muted />
				</AbsoluteFill>
			</AbsoluteFill>
			{hush > 0 && <AbsoluteFill style={{background: 'radial-gradient(ellipse at 50% 45%, rgba(0,0,0,0.4), #000 85%)', opacity: hush}} />}
			<Glint f={f} />
			{gold > 0 && <AbsoluteFill style={{background: `radial-gradient(ellipse at 50% 45%, #fff3c4, ${GOLD} 45%, #8a5a00)`, mixBlendMode: 'screen', opacity: gold}} />}
			{flash !== undefined && <AbsoluteFill style={{background: '#fff', opacity: flash === 0 ? 0.85 : 0.4}} />}
			{boom > 0 && <AbsoluteFill style={{background: '#fff', opacity: boom}} />}
			<HookPlate f={f} />
			<Captions chunks={CHUNKS} from={HOOK_END} />
			<EndCard f={f - CARD_FROM} />
		</AbsoluteFill>
	);
};
