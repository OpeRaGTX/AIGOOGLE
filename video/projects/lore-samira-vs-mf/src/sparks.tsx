import React from 'react';
import {AbsoluteFill, interpolate, random} from 'remotion';

// Copied from lore-kayn-vs-viego/src/fx.tsx (only the spark burst): bullets shattering into sparks on «искрами».
// Spark bursts at given local seconds from a screen point (with gravity)
export const Sparks: React.FC<{t: number; seed: string; at: number[]; x: number; y: number; n?: number}> = ({t, seed, at, x, y, n = 22}) => (
	<AbsoluteFill style={{pointerEvents: 'none'}}>
		{at.flatMap((t0, b) => {
			const age = t - t0;
			if (age < 0 || age > 0.7) return [];
			return Array.from({length: n}, (_, i) => {
				const r = (k: string) => random(`${seed}-sp-${b}-${i}-${k}`);
				const a = r('a') * Math.PI * 2;
				const v = 350 + r('v') * 800;
				const px = x + Math.cos(a) * v * age;
				const py = y + Math.sin(a) * v * age + 900 * age * age;
				const s = [6, 9][Math.floor(r('s') * 2)];
				const c = ['#ffffff', '#ffd27a', '#ff6a3a', '#ff3b3b'][Math.floor(r('c') * 4)];
				return (
					<div key={`${b}-${i}`} style={{
						position: 'absolute', left: Math.round(px / 3) * 3, top: Math.round(py / 3) * 3, width: s, height: s,
						background: c, boxShadow: `0 0 ${s * 2}px ${c}`, opacity: interpolate(age, [0, 0.5, 0.7], [1, 0.8, 0]),
					}} />
				);
			});
		})}
	</AbsoluteFill>
);

