package io.github.operagtx.hearthholm.client.particle;

import io.github.operagtx.hearthholm.registry.ModParticles;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Wave L3: the client side of {@link ModParticles}: one small class per particle and one registration method. All four are camera-facing quads;
 * sparks, embers and dust take their frames from a sprite set by age, the ghost block shows a block's own sprite at 30% opacity.
 */
public final class HearthParticles {
    private HearthParticles() {}

    public static void register(RegisterParticleProvidersEvent r) {
        r.registerSpriteSet(ModParticles.HEARTH_SPARK, sprites -> (ParticleProvider<SimpleParticleType>) (type, level, x, y, z, dx, dy, dz, rnd) ->
                new Rising(level, x, y, z, dx, dy, dz, sprites, 18, 0.045f, 0.14f, 1f, 1f, 1f, true));   // VIS10: the frames carry their own colours
        r.registerSpriteSet(ModParticles.ASH_EMBER, sprites -> (ParticleProvider<SimpleParticleType>) (type, level, x, y, z, dx, dy, dz, rnd) ->
                new Rising(level, x, y, z, dx, dy, dz, sprites, 26, 0.02f, 0.10f, 1f, 1f, 1f, true));
        r.registerSpriteSet(ModParticles.BUILD_DUST, sprites -> (ParticleProvider<SimpleParticleType>) (type, level, x, y, z, dx, dy, dz, rnd) ->
                new Rising(level, x, y, z, dx, dy, dz, sprites, 16, -0.002f, 0.16f, 1f, 1f, 1f, false));
        r.registerSpecial(ModParticles.GHOST_BLOCK, new GhostBlockParticle.Provider());
        r.registerSpriteSet(ModParticles.FIREFLY, sprites -> (ParticleProvider<SimpleParticleType>) (type, level, x, y, z, dx, dy, dz, rnd) ->
                new Firefly(level, x, y, z, sprites));   // VIS5
        r.registerSpriteSet(ModParticles.BUTTERFLY, sprites -> (ParticleProvider<SimpleParticleType>) (type, level, x, y, z, dx, dy, dz, rnd) ->
                new Butterfly(level, x, y, z, sprites));   // VIS8
        r.registerSpriteSet(ModParticles.FALLING_LEAF, sprites -> (ParticleProvider<SimpleParticleType>) (type, level, x, y, z, dx, dy, dz, rnd) ->
                new FallingLeaf(level, x, y, z, sprites));   // VIS8
    }

    /**
     * Rises (or settles for negative lift) and fades out; the sprite follows the age. {@code glow}: full brightness regardless of the light level.
     * One class serves the spark, the ember and the dust: they differ by lifetime, lift, size, tint and glow only.
     */
    private static final class Rising extends SingleQuadParticle {
        private final SpriteSet sprites;
        private final boolean glow;
        private final float baseSize;

        Rising(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, int life, float lift, float size,
               float r, float g, float b, boolean glow) {
            super(level, x, y, z, sprites.first());
            this.sprites = sprites;
            this.glow = glow;
            this.lifetime = life + random.nextInt(Math.max(1, life / 3));
            this.xd = dx * 0.4 + (random.nextDouble() - 0.5) * 0.02;
            this.yd = dy * 0.4 + lift * 1.6;
            this.zd = dz * 0.4 + (random.nextDouble() - 0.5) * 0.02;
            this.friction = 0.94f;
            this.gravity = 0f;
            this.hasPhysics = false;
            this.baseSize = size * (0.8f + random.nextFloat() * 0.5f);
            this.quadSize = baseSize;
            this.rCol = r; this.gCol = g; this.bCol = b;
            setSpriteFromAge(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            if (removed) return;
            setSpriteFromAge(sprites);
            float t = age / (float) lifetime;
            this.alpha = t < 0.15f ? t / 0.15f : 1f - (t - 0.15f) / 0.85f;
            this.alpha *= glow ? 0.95f : 0.6f;
            this.quadSize = glow ? baseSize * (1f - 0.35f * t) : baseSize * (1f + 0.9f * t);   // sparks shrink, dust swells
        }

        @Override public float getQuadSize(float partial) { return quadSize; }
        @Override protected int getLightCoords(float partial) { return glow ? 15728880 : super.getLightCoords(partial); }
        @Override protected Layer getLayer() { return Layer.TRANSLUCENT; }
    }

    /**
     * Wave VIS5: a firefly drifts on a slow random walk, blinks on its own rhythm and glows at full brightness.
     * {@link #alive} counts the living ones (the spawner keeps the swarm small, the test reads it).
     */
    public static final class Firefly extends SingleQuadParticle {
        public static int alive;
        private final SpriteSet sprites;
        private final float phase, speed;

        Firefly(ClientLevel level, double x, double y, double z, SpriteSet sprites) {
            super(level, x, y, z, sprites.first());
            this.sprites = sprites;
            this.lifetime = 90 + random.nextInt(90);
            this.gravity = 0f;
            this.friction = 0.96f;
            this.hasPhysics = true;
            this.quadSize = 0.09f + random.nextFloat() * 0.05f;
            this.phase = random.nextFloat() * 6.28f;
            this.speed = 0.10f + random.nextFloat() * 0.12f;
            this.rCol = 0.92f; this.gCol = 1f; this.bCol = 0.5f + random.nextFloat() * 0.15f;
            this.alpha = 0f;
            alive++;
        }

        @Override
        public void tick() {
            super.tick();
            if (removed) return;
            xd += (random.nextDouble() - 0.5) * 0.006;
            yd += (random.nextDouble() - 0.5) * 0.004;
            zd += (random.nextDouble() - 0.5) * 0.006;
            float blink = 0.5f + 0.5f * net.minecraft.util.Mth.sin(age * speed + phase);
            blink = blink * blink;
            float t = age / (float) lifetime;
            float fade = t < 0.1f ? t / 0.1f : t > 0.85f ? (1f - t) / 0.15f : 1f;
            this.alpha = Math.max(0.05f, blink) * fade;
            setSprite(sprites.get(blink > 0.5f ? 0 : 1, 1));
        }

        @Override
        public void remove() {
            if (!removed) alive = Math.max(0, alive - 1);
            super.remove();
        }

        @Override public float getQuadSize(float partial) { return quadSize; }
        @Override protected int getLightCoords(float partial) { return 15728880; }
        @Override protected Layer getLayer() { return Layer.TRANSLUCENT; }
    }

    /** A block's own picture at 30% opacity (or dimmer when {@code alpha > 0} is requested), still, for {@code lifetime} ticks: the ghost blueprint preview. */
    /**
     * Wave VIS8: a butterfly flutters around the flower it was spawned over: it beats its wings (two frames), wanders on a
     * springy leash back to its home, bobs up and down and fades in and out. One of six wing colours, lit by the world.
     */
    public static final class Butterfly extends SingleQuadParticle {
        public static int alive;
        private static final float[][] WINGS = {
                {1f, 0.62f, 0.18f}, {1f, 1f, 0.96f}, {1f, 0.9f, 0.3f}, {0.45f, 0.62f, 1f}, {0.95f, 0.5f, 0.8f}, {0.92f, 0.35f, 0.2f}};
        private final SpriteSet sprites;
        private final double homeX, homeY, homeZ;
        private final int beat;

        Butterfly(ClientLevel level, double x, double y, double z, SpriteSet sprites) {
            super(level, x, y, z, sprites.first());
            this.sprites = sprites;
            this.homeX = x; this.homeY = y; this.homeZ = z;
            this.lifetime = 220 + random.nextInt(160);
            this.gravity = 0f;
            this.friction = 0.9f;
            this.hasPhysics = true;
            this.quadSize = 0.14f + random.nextFloat() * 0.04f;
            this.beat = 2 + random.nextInt(2);
            float[] c = WINGS[random.nextInt(WINGS.length)];
            this.rCol = c[0]; this.gCol = c[1]; this.bCol = c[2];
            this.alpha = 0f;
            alive++;
        }

        @Override
        public void tick() {
            super.tick();
            if (removed) return;
            xd += (random.nextDouble() - 0.5) * 0.05 + (homeX - x) * 0.004;
            zd += (random.nextDouble() - 0.5) * 0.05 + (homeZ - z) * 0.004;
            yd += (random.nextDouble() - 0.5) * 0.03 + (homeY - y) * 0.006 + (age % 12 < 6 ? 0.006 : -0.004);
            float t = age / (float) lifetime;
            this.alpha = t < 0.06f ? t / 0.06f : t > 0.9f ? (1f - t) / 0.1f : 1f;
            setSprite(sprites.get((age / beat) % 2, 1));
            oRoll = roll;
            roll = (float) net.minecraft.util.Mth.clamp(-xd * 4, -0.5, 0.5);
        }

        @Override
        public void remove() {
            if (!removed) alive = Math.max(0, alive - 1);
            super.remove();
        }

        @Override public float getQuadSize(float partial) { return quadSize; }
        @Override protected Layer getLayer() { return Layer.TRANSLUCENT; }
    }

    /**
     * Wave VIS8: a leaf drifts down from the canopy in autumn: it sways from side to side, spins slowly, settles on the ground
     * for a moment and fades. Tinted in one of five autumn colours.
     */
    public static final class FallingLeaf extends SingleQuadParticle {
        public static int alive;
        private static final float[][] AUTUMN = {
                {0.95f, 0.55f, 0.15f}, {0.85f, 0.25f, 0.12f}, {0.95f, 0.78f, 0.2f}, {0.62f, 0.38f, 0.18f}, {0.75f, 0.6f, 0.2f}};
        private final float swayPhase, swaySpeed, spin;
        private int grounded;

        FallingLeaf(ClientLevel level, double x, double y, double z, SpriteSet sprites) {
            super(level, x, y, z, sprites.get(level.getRandom()));
            this.lifetime = 200 + random.nextInt(100);
            this.gravity = 0f;
            this.friction = 1f;
            this.hasPhysics = true;
            this.quadSize = 0.13f + random.nextFloat() * 0.05f;
            this.swayPhase = random.nextFloat() * 6.28f;
            this.swaySpeed = 0.08f + random.nextFloat() * 0.06f;
            this.spin = (random.nextFloat() - 0.5f) * 0.12f;
            this.roll = random.nextFloat() * 6.28f;
            this.oRoll = roll;
            float[] c = AUTUMN[random.nextInt(AUTUMN.length)];
            this.rCol = c[0]; this.gCol = c[1]; this.bCol = c[2];
            alive++;
        }

        @Override
        public void tick() {
            super.tick();
            if (removed) return;
            oRoll = roll;
            if (onGround) {
                xd = zd = 0;
                if (++grounded > 40) { alpha -= 0.05f; if (alpha <= 0f) remove(); }
                return;
            }
            float s = net.minecraft.util.Mth.sin(age * swaySpeed + swayPhase);
            xd = s * 0.035;
            zd = net.minecraft.util.Mth.cos(age * swaySpeed * 0.7f + swayPhase) * 0.02;
            yd = -0.03 - 0.015 * (1 - Math.abs(s));
            roll += spin + s * 0.04f;
        }

        @Override
        public void remove() {
            if (!removed) alive = Math.max(0, alive - 1);
            super.remove();
        }

        @Override public float getQuadSize(float partial) { return quadSize; }
        @Override protected Layer getLayer() { return Layer.TRANSLUCENT; }
    }

    public static final class GhostBlockParticle extends SingleQuadParticle {
        public static final float ALPHA = 0.30f;

        GhostBlockParticle(ClientLevel level, double x, double y, double z, BlockState state, float alpha) {
            super(level, x, y, z, Minecraft.getInstance().getModelManager().getBlockStateModelSet().getParticleMaterial(state).sprite());
            this.lifetime = 14;
            this.gravity = 0f;
            this.hasPhysics = false;
            this.xd = 0; this.yd = 0; this.zd = 0;
            this.quadSize = 0.5f;
            this.alpha = alpha > 0f ? alpha : ALPHA;
        }

        @Override public float getQuadSize(float partial) { return 0.5f; }
        @Override protected int getLightCoords(float partial) { return 15728880; }
        @Override protected Layer getLayer() { return Layer.TRANSLUCENT_TERRAIN; }

        public static final class Provider implements ParticleProvider<BlockParticleOption> {
            @Override
            public @Nullable Particle createParticle(BlockParticleOption o, ClientLevel level, double x, double y, double z, double dx, double dy, double dz, RandomSource rnd) {
                return new GhostBlockParticle(level, x, y, z, o.getState(), (float) dx);
            }
        }
    }
}
