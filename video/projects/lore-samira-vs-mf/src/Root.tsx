import React from 'react';
import {Composition} from 'remotion';
import {FPS, FRAMES, SamiraVsMF} from './SamiraVsMF';

export const RemotionRoot: React.FC = () => (
	<Composition id="samira-vs-mf" component={SamiraVsMF} durationInFrames={FRAMES} fps={FPS} width={1080} height={1920} />
);
