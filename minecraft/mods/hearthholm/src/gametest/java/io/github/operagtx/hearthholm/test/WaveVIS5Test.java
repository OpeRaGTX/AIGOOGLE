package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.client.ClientMusic;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.TownMusic;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.threat.RaidState;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.Music;

import java.util.ArrayList;
import java.util.List;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * VIS5: settlement music and interface sounds. The seven new sounds resolve to files; the server's music mood
 * follows the player (town, festival, raid, outside) and the client picks the matching track (day, night, jig,
 * drums) and actually starts the raid drums.
 */
final class WaveVIS5Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveVIS5Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("VIS5 FAIL: " + m);
        }
    }

    private static int clientMood(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ClientMusic.mood());
    }

    private static boolean picks(ClientGameTestContext ctx, net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent> want) {
        return ctx.computeOnClient(mc -> {
            Music m = ClientMusic.pick();
            return want == null ? m == null : m != null && m.sound().value() == want.value();
        });
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        String[] names = {"music.town_day", "music.town_night", "music.town_winter", "music.festival", "music.battle", "ui.click", "ui.open"};
        String[] files = {"music/town_day", "music/town_night", "music/town_winter", "music/festival", "music/battle", "ui/click", "ui/open"};
        for (int i = 0; i < names.length; i++) {
            final int k = i;
            boolean ok = ctx.computeOnClient(mc -> mc.getSoundManager().getSoundEvent(Hearthholm.id(names[k])) != null
                    && mc.getResourceManager().getResource(Identifier.fromNamespaceAndPath(Hearthholm.MOD_ID, "sounds/" + files[k] + ".ogg")).isPresent());
            check(ok, "sound " + names[k] + " is registered and its file " + files[k] + ".ogg exists");
        }
        check(ctx.computeOnClient(mc -> net.minecraft.locale.Language.getInstance().has("hearthholm.music.town_day")), "the now-playing toast has a track name");

        final net.minecraft.core.BlockPos[] centre = new net.minecraft.core.BlockPos[1];
        sp.getServer().runOnServer(s -> {   // start outside, so walking in shows the banner
            Settlement t = town(s);
            player(s).teleportTo(s.overworld(), t.center.getX() + 900.5, t.center.getY() + 1, t.center.getZ() + 0.5, java.util.Set.of(), 0f, 0f, false);
        });
        ctx.waitTicks(30);
        ctx.runOnClient(mc -> io.github.operagtx.hearthholm.client.TownBanner.reset());
        sp.getServer().runOnServer(s -> {
            Settlement t = town(s);
            centre[0] = t.center;
            t.raid.phase = RaidState.NONE;
            t.festivalEnd = -1;
            ServerLevel l = s.overworld();
            player(s).teleportTo(l, t.center.getX() + 0.5, t.center.getY() + 1, t.center.getZ() + 0.5, java.util.Set.of(), 0f, 0f, false);
        });
        sp.getServer().runCommand("time set 1000");
        ctx.waitTicks(45);
        check(clientMood(ctx) == TownMusic.TOWN, "inside the town the mood is TOWN, got " + clientMood(ctx));
        check(ctx.computeOnClient(mc -> io.github.operagtx.hearthholm.client.TownBanner.visible()), "walking into the town shows its banner");
        sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> {
            mc.setScreenAndShow(null);
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
        ctx.getInput().lookAt(0f, 10f);
        ctx.waitTicks(2);
        ctx.takeScreenshot("hh_vis5_banner");
        check(picks(ctx, ModSounds.MUSIC_TOWN_DAY), "by day the town plays Hearth Morning");
        sp.getServer().runCommand("time set 18000");
        ctx.waitTicks(3);
        check(picks(ctx, ModSounds.MUSIC_TOWN_NIGHT), "at night the town plays the Lantern Waltz");
        sp.getServer().runCommand("weather clear");
        ctx.waitTicks(80);
        boolean winter = ctx.computeOnClient(mc -> io.github.operagtx.hearthholm.client.ClientSeason.enabled()
                && io.github.operagtx.hearthholm.client.ClientSeason.season() == io.github.operagtx.hearthholm.world.Seasons.Season.WINTER);
        int flies = ctx.computeOnClient(mc -> io.github.operagtx.hearthholm.client.particle.HearthParticles.Firefly.alive);
        log("VIS5 fireflies alive=" + flies + " winter=" + winter);
        if (!winter) check(flies > 0 && flies <= 40, "warm nights in town bring fireflies (1..40), got " + flies);

        sp.getServer().runOnServer(s -> {
            Settlement t = town(s);
            t.festivalEnd = s.overworld().getGameTime() + 4000;
        });
        ctx.waitTicks(45);
        check(clientMood(ctx) == TownMusic.FESTIVAL, "during a festival the mood is FESTIVAL, got " + clientMood(ctx));
        check(picks(ctx, ModSounds.MUSIC_FESTIVAL), "a festival plays the Market Jig");

        final java.util.UUID[] raider = new java.util.UUID[1];
        sp.getServer().runOnServer(s -> {   // a still, unhurt raider keeps the raid going while the drums are checked
            Settlement t = town(s);
            ServerLevel l = s.overworld();
            var r = io.github.operagtx.hearthholm.registry.ModEntities.ASH_RAIDER.create(l, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            r.snapTo(t.center.getX() + 6.5, t.center.getY() + 1, t.center.getZ() + 0.5, 0f, 0f);
            r.setNoAi(true);
            r.setPermanentlyInvulnerable(true);
            r.joinRaid(t.id, t.center);
            l.addFreshEntity(r);
            raider[0] = r.getUUID();
            t.raid.raiders.add(r.getUUID());
            t.raid.wavesLeft = 0;
            t.raid.phaseEnd = l.getGameTime() + 20000;
            t.raid.phase = RaidState.ACTIVE;
        });
        ctx.waitTicks(45);
        check(clientMood(ctx) == TownMusic.BATTLE, "during a raid the mood is BATTLE, got " + clientMood(ctx));
        check(picks(ctx, ModSounds.MUSIC_BATTLE), "a raid plays the war drums");
        // the container has no audio device, so check the event hook itself rather than the playing sound
        boolean hooked = ctx.computeOnClient(mc -> {
            var ev = new net.neoforged.neoforge.client.event.SelectMusicEvent(net.minecraft.sounds.Musics.GAME, null);
            ClientMusic.onSelect(ev);
            var under = new net.neoforged.neoforge.client.event.SelectMusicEvent(net.minecraft.sounds.Musics.UNDER_WATER, null);
            ClientMusic.onSelect(under);
            return ev.getMusic() != null && ev.getMusic().sound().value() == ModSounds.MUSIC_BATTLE.value() && ev.getMusic().replaceCurrentMusic()
                    && under.getMusic() == net.minecraft.sounds.Musics.UNDER_WATER;
        });
        check(hooked, "SelectMusicEvent: overworld music becomes the war drums (replacing the song), underwater music stays");
        ctx.runOnClient(mc -> mc.getSoundManager().play(SimpleSoundInstance.forUI(ModSounds.UI_CLICK, 1f)));

        sp.getServer().runOnServer(s -> {
            Settlement t = town(s);
            if (s.overworld().getEntity(raider[0]) != null) s.overworld().getEntity(raider[0]).discard();
            io.github.operagtx.hearthholm.threat.Threats.endRaid(s.overworld(), t, true);
            t.festivalEnd = -1;
            ServerLevel l = s.overworld();
            player(s).teleportTo(l, t.center.getX() + 900.5, t.center.getY() + 1, t.center.getZ() + 0.5, java.util.Set.of(), 0f, 0f, false);
        });
        ctx.waitTicks(45);
        check(clientMood(ctx) == TownMusic.NONE, "far from any town the mood is NONE, got " + clientMood(ctx));
        check(picks(ctx, null), "outside towns vanilla music stays");
        sp.getServer().runOnServer(s -> {
            player(s).teleportTo(s.overworld(), centre[0].getX() + 0.5, centre[0].getY() + 1, centre[0].getZ() + 0.5, java.util.Set.of(), 0f, 0f, false);
        });
        sp.getServer().runCommand("time set 1000");
        ctx.waitTicks(20);
        gestures(ctx, sp);
        log("VIS5 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }

    /** Five settlers in a row, one per gesture; a speech bubble picks its gesture; the gesture syncs and clears. */
    private static void gestures(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final net.minecraft.core.BlockPos a = O.offset(-12, 0, -6);
        final io.github.operagtx.hearthholm.entity.Gestures[] kinds = {io.github.operagtx.hearthholm.entity.Gestures.WAVE,
                io.github.operagtx.hearthholm.entity.Gestures.TALK, io.github.operagtx.hearthholm.entity.Gestures.CHEER,
                io.github.operagtx.hearthholm.entity.Gestures.ANGRY, io.github.operagtx.hearthholm.entity.Gestures.SAD};
        final int[] ids = new int[kinds.length];
        final boolean[] fromBubble = new boolean[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            for (int x = -6; x <= 6; x++)
                for (int z = -2; z <= 8; z++) {
                    l.setBlock(a.offset(x, -1, z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                    for (int y = 0; y < 4; y++) l.setBlock(a.offset(x, y, z), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                }
            for (int i = 0; i < kinds.length; i++) {
                var e = io.github.operagtx.hearthholm.registry.ModEntities.SETTLER.create(l, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                e.setup(io.github.operagtx.hearthholm.settlement.SettlerProfile.random(l.getRandom()), null);
                e.snapTo(a.getX() - 4 + i * 2 + 0.5, a.getY(), a.getZ() + 4.5, 180f, 0f);
                e.setYHeadRot(180f);
                e.setYBodyRot(180f);
                e.setNoAi(true);
                l.addFreshEntity(e);
                e.setGesture(kinds[i], 400);
                // VIS9: three speech bubbles (every other settler, so they do not overlap) for the screenshot
                if (i == 0) e.showBubble(net.minecraft.network.chat.Component.literal("Доброе утро, основатель!"), 400);
                if (i == 2) e.showBubble(net.minecraft.network.chat.Component.literal("Хорошо живём!").withStyle(net.minecraft.ChatFormatting.GREEN), 400);
                if (i == 4) e.showBubble(net.minecraft.network.chat.Component.literal("Опять дождь будет…").withStyle(net.minecraft.ChatFormatting.BLUE), 400);
                ids[i] = e.getId();
            }
            var probe = io.github.operagtx.hearthholm.registry.ModEntities.SETTLER.create(l, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            probe.setup(io.github.operagtx.hearthholm.settlement.SettlerProfile.random(l.getRandom()), null);
            probe.snapTo(a.getX() + 0.5, a.getY(), a.getZ() + 7.5, 180f, 0f);
            probe.setNoAi(true);
            l.addFreshEntity(probe);
            io.github.operagtx.hearthholm.social.Social.say(probe, "greet", 99);
            fromBubble[0] = probe.gesture() == io.github.operagtx.hearthholm.entity.Gestures.WAVE;
            probe.discard();
            player(s).teleportTo(l, a.getX() + 0.5, a.getY(), a.getZ() - 1.6, java.util.Set.of(), 0f, 8f, false);
        });
        check(fromBubble[0], "a greeting bubble makes the settler wave");
        sp.getServer().runCommand("time set 6000");
        ctx.runOnClient(mc -> {
            mc.setScreenAndShow(null);
            mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
        ctx.getInput().lookAt(0f, 8f);
        ctx.waitTicks(25);
        boolean synced = ctx.computeOnClient(mc -> {
            for (int i = 0; i < kinds.length; i++)
                if (!(mc.level.getEntity(ids[i]) instanceof io.github.operagtx.hearthholm.entity.SettlerEntity e) || e.gesture() != kinds[i]) return false;
            return true;
        });
        check(synced, "each settler's gesture reaches the client");
        ctx.runOnClient(mc -> mc.gui.toastManager().clear());
        ctx.waitTicks(2);
        ctx.takeScreenshot("hh_vis5_gestures");
        sp.getServer().runOnServer(s -> {
            for (int id : ids) if (s.overworld().getEntity(id) instanceof io.github.operagtx.hearthholm.entity.SettlerEntity e)
                e.setGesture(io.github.operagtx.hearthholm.entity.Gestures.NONE, 0);
        });
        ctx.waitTicks(3);
        boolean cleared = ctx.computeOnClient(mc -> {
            for (int id : ids) if (mc.level.getEntity(id) instanceof io.github.operagtx.hearthholm.entity.SettlerEntity e
                    && e.gesture() != io.github.operagtx.hearthholm.entity.Gestures.NONE) return false;
            return true;
        });
        check(cleared, "the gesture clears on the client");
        sp.getServer().runCommand("time set 18000");   // the same yard at night: fireflies
        ctx.waitTicks(100);
        sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> {
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
        ctx.getInput().lookAt(0f, -5f);
        ctx.waitTicks(2);
        ctx.takeScreenshot("hh_vis5_fireflies");
        sp.getServer().runOnServer(s -> {
            for (int id : ids) if (s.overworld().getEntity(id) != null) s.overworld().getEntity(id).discard();
        });
    }
}
