import React from 'react';
import {Composition} from 'remotion';
import {FPS, FRAMES, ShenVsZed} from './ShenVsZed';

export const RemotionRoot: React.FC = () => (
	<Composition id="shen-vs-zed" component={ShenVsZed} durationInFrames={FRAMES} fps={FPS} width={1080} height={1920} />
);
