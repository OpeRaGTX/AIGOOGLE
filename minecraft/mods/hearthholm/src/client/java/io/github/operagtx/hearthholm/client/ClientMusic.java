package io.github.operagtx.hearthholm.client;

import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.TownMusic;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.Music;
import net.minecraft.sounds.Musics;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.SelectMusicEvent;

/**
 * Wave VIS5: plays Hearthholm's own music (tools/gen_music.py) in place of the overworld tracks while the
 * player is in a settlement: a morning tune by day, a lantern waltz at night, a frost tune in winter, the
 * market jig during a festival and war drums during a raid. The server sends the mood ({@link TownMusic}).
 * Also the fireflies of a settlement's warm nights ({@link #tickAmbience}).
 */
public final class ClientMusic {
    private static int mood = TownMusic.NONE;
    private static Music day, night, winter, festival, battle;

    private ClientMusic() {}

    public static void setMood(int m) { mood = m; }
    public static int mood() { return mood; }
    public static void reset() { mood = TownMusic.NONE; }

    private static void build() {
        if (day != null) return;
        day = new Music(ModSounds.MUSIC_TOWN_DAY, 1200, 6000, false);
        night = new Music(ModSounds.MUSIC_TOWN_NIGHT, 1200, 6000, false);
        winter = new Music(ModSounds.MUSIC_TOWN_WINTER, 1200, 6000, false);
        festival = new Music(ModSounds.MUSIC_FESTIVAL, 100, 400, true);
        battle = new Music(ModSounds.MUSIC_BATTLE, 0, 40, true);
    }

    /** The settlement track for the current mood, season and hour, or null to leave vanilla music alone. */
    public static Music pick() {
        Minecraft mc = Minecraft.getInstance();
        if (mood == TownMusic.NONE || mc.level == null || mc.level.dimension() != Level.OVERWORLD) return null;
        build();
        if (mood == TownMusic.BATTLE) return battle;
        if (mood == TownMusic.FESTIVAL) return festival;
        if (ClientSeason.enabled() && ClientSeason.season() == Seasons.Season.WINTER) return winter;
        long t = mc.level.getOverworldClockTime() % 24000L;
        return t >= 13000 && t < 23000 ? night : day;
    }

    /**
     * Client-only ambience in a settlement: fireflies drift around the player on spring, summer and autumn nights (VIS5);
     * by day butterflies flutter over flowers in spring and summer, and autumn leaves fall from the trees (VIS8).
     */
    public static void tickAmbience(Minecraft mc) {
        if (mc.level == null || mc.player == null || mc.isPaused() || mc.level.dimension() != Level.OVERWORLD) return;
        if (mood != TownMusic.TOWN && mood != TownMusic.FESTIVAL) return;
        if (mc.level.isRaining()) return;
        Seasons.Season season = ClientSeason.enabled() ? ClientSeason.season() : null;
        if (season == Seasons.Season.WINTER) return;
        long t = mc.level.getOverworldClockTime() % 24000L;
        boolean night = t >= 13000 && t < 23000;
        if (night) { fireflies(mc); return; }
        if (t < 12000 && season != Seasons.Season.AUTUMN) butterflies(mc);
        if (season == Seasons.Season.AUTUMN) leaves(mc);   // green leaves fall all year round in vanilla already
    }

    private static void fireflies(Minecraft mc) {
        var rnd = mc.level.getRandom();
        if (io.github.operagtx.hearthholm.client.particle.HearthParticles.Firefly.alive >= 40 || rnd.nextFloat() > 0.35f) return;
        double x = mc.player.getX() + (rnd.nextDouble() - 0.5) * 24, z = mc.player.getZ() + (rnd.nextDouble() - 0.5) * 24;
        int ground = mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, net.minecraft.util.Mth.floor(x), net.minecraft.util.Mth.floor(z));
        double y = ground + 0.4 + rnd.nextDouble() * 2.2;
        if (Math.abs(y - mc.player.getY()) > 10) return;
        var pos = net.minecraft.core.BlockPos.containing(x, y, z);
        if (!mc.level.getBlockState(pos).isAir()) return;
        mc.level.addParticle(io.github.operagtx.hearthholm.registry.ModParticles.FIREFLY, x, y, z, 0, 0, 0);
    }

    /** A few random columns around the player each tick; a butterfly appears over a flower it finds (at most 14 at once). */
    private static void butterflies(Minecraft mc) {
        var rnd = mc.level.getRandom();
        if (io.github.operagtx.hearthholm.client.particle.HearthParticles.Butterfly.alive >= 14 * ClientPerf.ambient()
                || rnd.nextFloat() > 0.3f * ClientPerf.ambient()) return;   // PERF4: light mode, half as many
        for (int i = 0; i < 6; i++) {
            int x = net.minecraft.util.Mth.floor(mc.player.getX()) + rnd.nextInt(33) - 16, z = net.minecraft.util.Mth.floor(mc.player.getZ()) + rnd.nextInt(33) - 16;
            int y = mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
            if (Math.abs(y - mc.player.getY()) > 12) continue;
            var st = mc.level.getBlockState(new net.minecraft.core.BlockPos(x, y, z));
            if (!st.is(net.minecraft.tags.BlockTags.FLOWERS) && !st.is(net.minecraft.tags.BlockTags.SMALL_FLOWERS)) continue;
            mc.level.addParticle(io.github.operagtx.hearthholm.registry.ModParticles.BUTTERFLY,
                    x + 0.5, y + 0.8 + rnd.nextDouble() * 0.6, z + 0.5, 0, 0, 0);
            return;
        }
    }

    /** Leaves drift down from the underside of the canopy around the player (at most 36 at once). */
    private static void leaves(Minecraft mc) {
        int tries = 4;
        var rnd = mc.level.getRandom();
        for (int i = 0; i < tries; i++) {
            if (io.github.operagtx.hearthholm.client.particle.HearthParticles.FallingLeaf.alive >= 36 * ClientPerf.ambient()) return;   // PERF4
            int x = net.minecraft.util.Mth.floor(mc.player.getX()) + rnd.nextInt(41) - 20, z = net.minecraft.util.Mth.floor(mc.player.getZ()) + rnd.nextInt(41) - 20;
            int top = mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z) - 1;
            if (Math.abs(top - mc.player.getY()) > 20) continue;
            var p = new net.minecraft.core.BlockPos(x, top, z);
            if (!mc.level.getBlockState(p).is(net.minecraft.tags.BlockTags.LEAVES)) continue;
            // walk down to the canopy's underside
            int y = top;
            while (y > top - 6 && mc.level.getBlockState(new net.minecraft.core.BlockPos(x, y - 1, z)).is(net.minecraft.tags.BlockTags.LEAVES)) y--;
            if (!mc.level.getBlockState(new net.minecraft.core.BlockPos(x, y - 1, z)).isAir()) continue;
            mc.level.addParticle(io.github.operagtx.hearthholm.registry.ModParticles.FALLING_LEAF,
                    x + rnd.nextDouble(), y - 0.1, z + rnd.nextDouble(), 0, 0, 0);
        }
    }

    public static void onSelect(SelectMusicEvent e) {
        Music orig = e.getOriginalMusic();
        if (orig == null || orig == Musics.UNDER_WATER || orig == Musics.END_BOSS || orig == Musics.CREDITS) return;
        Music m = pick();
        if (m != null) e.setMusic(m);
    }
}
