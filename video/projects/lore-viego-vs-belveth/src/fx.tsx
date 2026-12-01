import React from 'react';
import {AbsoluteFill, Easing, interpolate, random} from 'remotion';

// Camera over an oversized still (copied from lore-kayn-vs-viego/src/fx.tsx) + the particle stream of 15.png.
export const IW = 1242; // public/*.png = cover 1080x1920 x1.15
export const IH = 2208;

export type Cam = {z: number; cx: number; cy: number}; // zoom over the oversized still, focus point (0..1 of image)
export type Key = [number, Cam, ((t: number) => number)?]; // [local seconds, camera, easing into this key]

const clamp = (v: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, v));
const SMOOTH = Easing.inOut(Easing.cubic);

export const camAt = (keys: Key[], t: number): Cam => {
	if (t <= keys[0][0]) return keys[0][1];
	for (let i = 1; i < keys.length; i++) {
		const [t1, c1, ease] = keys[i];
		const [t0, c0] = keys[i - 1];
		if (t <= t1) {
			const p = (ease ?? SMOOTH)(clamp((t - t0) / Math.max(1e-6, t1 - t0), 0, 1));
			return {z: c0.z + (c1.z - c0.z) * p, cx: c0.cx + (c1.cx - c0.cx) * p, cy: c0.cy + (c1.cy - c0.cy) * p};
		}
	}
	return keys[keys.length - 1][1];
};

// image placement in the 1080x1920 frame for a camera; keeps a 4 % margin so shader parallax/flow never hits the edge
const M = 0.04;
export const place = (c: Cam) => {
	const W = IW * c.z;
	const H = IH * c.z;
	return {W, H, x: clamp(540 - c.cx * W, 1080 - W * (1 - M), -W * M), y: clamp(960 - c.cy * H, 1920 - H * (1 - M), -H * M)};
};
export const toScreen = (c: Cam, px: number, py: number) => {
	const p = place(c);
	return {x: p.x + px * p.W, y: p.y + py * p.H};
};

// Particle stream along a quadratic curve a -> b -> c (screen px): gold at the start turning violet at the end.
// Scene 15: Isolde's golden face drifts into Bel'Veth's lips.
type P = {x: number; y: number};
const mixHex = (a: string, b: string, k: number) => {
	const ch = (h: string, i: number) => parseInt(h.slice(1 + i * 2, 3 + i * 2), 16);
	return `rgb(${[0, 1, 2].map((i) => Math.round(ch(a, i) + (ch(b, i) - ch(a, i)) * k)).join(',')})`;
};
export const Stream: React.FC<{t: number; seed: string; n: number; a: P; b: P; c: P; from?: string; to?: string; spread?: number}> = ({
	t, seed, n, a, b, c, from = '#F5C542', to = '#C77DFF', spread = 70,
}) => (
	<AbsoluteFill style={{pointerEvents: 'none'}}>
		{Array.from({length: n}, (_, i) => {
			const r = (k: string) => random(`${seed}-st-${i}-${k}`);
			const life = 1.3 + r('l') * 1.1;
			const p = ((t + r('ph') * life) % life) / life;
			const e = Easing.in(Easing.quad)(p);
			const q = 1 - e;
			const x0 = q * q * a.x + 2 * q * e * b.x + e * e * c.x;
			const y0 = q * q * a.y + 2 * q * e * b.y + e * e * c.y;
			const sp = spread * (1 - e) * (0.4 + r('s') * 0.6);
			const x = x0 + Math.sin(t * (2 + r('f') * 3) + r('p') * 6.28) * sp * 0.4 + (r('dx') - 0.5) * sp;
			const y = y0 + (r('dy') - 0.5) * sp;
			const s = [5, 7, 9, 11][Math.floor(r('z') * 4)] * (1 - 0.5 * e);
			const col = mixHex(from, to, Math.min(1, e * 1.25));
			const op = interpolate(p, [0, 0.12, 0.85, 1], [0, 1, 0.9, 0]);
			return (
				<div key={i} style={{
					position: 'absolute', left: Math.round(x / 3) * 3, top: Math.round(y / 3) * 3, width: s, height: s,
					background: col, boxShadow: `0 0 ${s * 2}px ${col}`, opacity: op * (0.75 + 0.25 * Math.sin(t * 11 + i)),
				}} />
			);
		})}
	</AbsoluteFill>
);
