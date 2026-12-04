import React from 'react';
import {Composition} from 'remotion';
import {CaitlynVsJinx, FPS, FRAMES} from './CaitlynVsJinx';

export const RemotionRoot: React.FC = () => (
	<Composition id="caitlyn-vs-jinx" component={CaitlynVsJinx} durationInFrames={FRAMES} fps={FPS} width={1080} height={1920} />
);
