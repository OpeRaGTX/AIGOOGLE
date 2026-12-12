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

    /** Fireflies drift around the player on spring, summer and autumn nights in a settlement (client-only ambience). */
    public static void tickAmbience(Minecraft mc) {
        if (mc.level == null || mc.player == null || mc.isPaused() || mc.level.dimension() != Level.OVERWORLD) return;
        if (mood != TownMusic.TOWN && mood != TownMusic.FESTIVAL) return;
        long t = mc.level.getOverworldClockTime() % 24000L;
        if (t < 13000 || t >= 23000 || mc.level.isRaining()) return;
        if (ClientSeason.enabled() && ClientSeason.season() == Seasons.Season.WINTER) return;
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

    public static void onSelect(SelectMusicEvent e) {
        Music orig = e.getOriginalMusic();
        if (orig == null || orig == Musics.UNDER_WATER || orig == Musics.END_BOSS || orig == Musics.CREDITS) return;
        Music m = pick();
        if (m != null) e.setMusic(m);
    }
}
