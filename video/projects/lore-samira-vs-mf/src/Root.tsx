import React from 'react';
import {Composition} from 'remotion';
import {DURATION, FPS, Video} from './Video';

export const RemotionRoot: React.FC = () => (
	<Composition id="lore-samira-vs-mf" component={Video} durationInFrames={DURATION} fps={FPS} width={1080} height={1920} />
);
