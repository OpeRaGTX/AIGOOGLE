import React from 'react';
import {Composition} from 'remotion';
import {FPS, FRAMES, ViegoVsBelveth} from './ViegoVsBelveth';

export const RemotionRoot: React.FC = () => (
	<Composition id="viego-vs-belveth" component={ViegoVsBelveth} durationInFrames={FRAMES} fps={FPS} width={1080} height={1920} />
);
