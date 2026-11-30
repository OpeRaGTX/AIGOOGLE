package io.github.operagtx.hearthholm.quest;

import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.expedition.Expeditions;
import io.github.operagtx.hearthholm.expedition.ExpeditionRewards;
import io.github.operagtx.hearthholm.party.Party;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.Memorials;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Wave N6: everything the player sees and gets from the story - chapter titles and chat lines, rewards, the Town Hall data
 * ({@link StoryView}), the validated desk actions, and the use of the lair map and the shard compass (a short particle trail).
 */
public final class StoryUi {
    /** Town Hall story button actions (the {@code arg} of {@code TownHallAction.STORY}). */
    public static final int A_NONE = 0, A_DELIVER = 1, A_MAP = 2;
    private static final long DAY = 24000L;

    private record Trail(BlockPos target, long end) {}

    private static final Map<UUID, Trail> TRAILS = new HashMap<>();

    private StoryUi() {}

    static void reset() {
        TRAILS.clear();
    }

    // ---- chat, title, sound ----------------------------------------------------------------------------------------

    static void msg(ServerLevel level, Settlement s, String key) {
        SettlementService.notify(level, s, Component.translatable(key).withStyle(ChatFormatting.GOLD));
    }

    /** Action bar line "objective (n/m)" for the online managers. */
    static void progress(ServerLevel level, Settlement s, String objKey, int cur, int req) {
        Component line = Component.translatable("story.hearthholm." + objKey).append(Component.literal(" (" + cur + "/" + req + ")")).withStyle(ChatFormatting.YELLOW);
        for (ServerPlayer p : SettlementService.onlineManagers(level, s)) p.sendOverlayMessage(line);
    }

    private static void title(ServerLevel level, Settlement s, Component title, Component sub, net.minecraft.sounds.SoundEvent sound) {
        for (ServerPlayer p : SettlementService.onlineManagers(level, s)) {
            p.connection.send(new ClientboundSetTitlesAnimationPacket(10, 80, 25));
            p.connection.send(new ClientboundSetTitleTextPacket(title));
            p.connection.send(new ClientboundSetSubtitleTextPacket(sub));
            Seasons.playTo(p, sound, 0.8f, 1.0f);   // only the player who reads the title hears it
        }
    }

    static void chapterStarted(ServerLevel level, Settlement s, StoryChapter ch) {
        title(level, s, Component.translatable("story.hearthholm.chapter_n", ch.number()).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal(": ")).append(ch.title()), ch.subtitle().copy().withStyle(ChatFormatting.GRAY), ModSounds.BELL);
        SettlementService.notify(level, s, Component.translatable("story.hearthholm.msg.start", ch.number(), ch.title()).withStyle(ChatFormatting.GOLD));
        SettlementService.notify(level, s, ch.desc().copy().withStyle(ChatFormatting.GRAY));
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_STORY, Component.translatable("chronicle.hearthholm.story.start", ch.number(), ch.title()), null);
    }

    static void chapterFinished(ServerLevel level, Settlement s, StoryChapter ch, @Nullable ServerPlayer actor) {
        BlockPos hall = s.center;
        switch (ch) {
            case CH1 -> { s.addRenown(Balance.STORY_RENOWN_CH1); giveMarks(level, s, Balance.STORY_MARKS_CH1); }
            case CH2 -> {
                s.addRenown(Balance.STORY_RENOWN_CH2);
                // wave S1: a real plan if one is still locked (the cheapest rare plan first - the manor stays for the finale - then the watchtower), else marks
                String plan = null;
                for (String id : ExpeditionRewards.RARE_BLUEPRINT_IDS) {
                    if (!BlueprintLibrary.isUnlocked(io.github.operagtx.hearthholm.Hearthholm.id(id), s.tier().index(), s.civic.unlocked)) { plan = id; break; }
                }
                if (plan == null && !BlueprintLibrary.isUnlocked(io.github.operagtx.hearthholm.Hearthholm.id("watchtower"), s.tier().index(), s.civic.unlocked)) plan = "watchtower";
                if (plan != null) {
                    s.civic.unlocked.add(plan);   // the plan scroll
                    SettlementService.notify(level, s, Component.translatable("message.hearthholm.expedition_blueprint", Component.translatable("blueprint.hearthholm." + plan)).withStyle(ChatFormatting.GOLD));
                } else giveMarks(level, s, Balance.STORY_MARKS_CH2);
            }
            case CH3 -> s.addRenown(Balance.STORY_RENOWN_CH3);
            case CH4 -> finale(level, s, actor);
            default -> {}
        }
        s.count("story_chapters", 1);
        Fx.levelUp(level, hall, ch == StoryChapter.CH4);
        boolean last = ch == StoryChapter.CH4;
        title(level, s, last ? Component.translatable("story.hearthholm.title.defender").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                        : Component.translatable("story.hearthholm.chapter_done", ch.number()).withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD),
                Component.translatable("story.hearthholm." + ch.key() + ".done").withStyle(ChatFormatting.GRAY),
                last ? SoundEvents.UI_TOAST_CHALLENGE_COMPLETE : ModSounds.QUEST_DONE);
        SettlementService.notify(level, s, Component.translatable("story.hearthholm.msg.done", ch.number(), ch.title(), ch.reward()).withStyle(ChatFormatting.GREEN));
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_STORY, Component.translatable("chronicle.hearthholm.story.done." + ch.key()), null);
    }

    /** The chieftain is dead: big renown, marks, the trophy, a rare plan, the title "Защитник Хартхольма" (chapter 5 = the title). */
    private static void finale(ServerLevel level, Settlement s, @Nullable ServerPlayer actor) {
        s.addRenown(Balance.STORY_RENOWN_FINALE);
        giveMarks(level, s, Balance.STORY_MARKS_FINALE);
        ItemStack trophy = new ItemStack(ModItems.CHIEFTAIN_TROPHY);
        if (actor != null && !actor.getInventory().add(trophy)) actor.spawnAtLocation(level, trophy);
        else if (actor == null) give(level, s, trophy);
        String pick = null;   // the rarest plan the settlement still lacks: the manor first
        for (String id : ExpeditionRewards.RARE_BLUEPRINT_IDS) {
            if (BlueprintLibrary.isUnlocked(io.github.operagtx.hearthholm.Hearthholm.id(id), s.tier().index(), s.civic.unlocked)) continue;
            if (pick == null || id.equals("manor")) pick = id;
        }
        if (pick == null) {
            giveMarks(level, s, Balance.STORY_MARKS_CH2);   // every rare plan is already open: marks instead
            return;
        }
        s.civic.unlocked.add(pick);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.expedition_blueprint", Component.translatable("blueprint.hearthholm." + pick)).withStyle(ChatFormatting.GOLD));
    }

    // ---- items -----------------------------------------------------------------------------------------------------

    /** Stat key of marks owed to the warehouse while the town hall is far away (the finale happens at the lair); paid by {@link #flushDue}. */
    public static final String DUE = "story_marks_due";

    /** Hearth marks into the warehouse, the rest on the floor at the desk; when the hall's chunk is not loaded the marks are owed until it is. */
    static void giveMarks(ServerLevel level, Settlement s, int n) {
        if (!level.isLoaded(s.center)) {
            s.stats.merge(DUE, n, Integer::sum);
            return;
        }
        ItemStack rest = Storage.insert(Storage.resolve(level, s.storagePositions()), new ItemStack(ModItems.HEARTH_MARK, n));
        if (!rest.isEmpty()) level.addFreshEntity(new ItemEntity(level, s.center.getX() + 0.5, s.center.getY() + 1, s.center.getZ() + 0.5, rest));
    }

    /** Pays owed marks (called by the per-second tick, which only runs while the hall is loaded). */
    static void flushDue(ServerLevel level, Settlement s) {
        Integer due = s.stats.get(DUE);
        if (due == null) return;
        s.stats.remove(DUE);
        giveMarks(level, s, due);
        StoryChain.dirty(level);
    }

    /** A story item for the owner (or another online manager); nobody online: into the warehouse (or on the floor at the lair when the hall is far). */
    static void give(ServerLevel level, Settlement s, ItemStack stack) {
        ServerPlayer p = StoryChain.firstManager(level, s);
        if (p != null) {
            if (!p.getInventory().add(stack)) p.spawnAtLocation(level, stack);
        } else if (level.isLoaded(s.center)) {
            ItemStack rest = Storage.insert(Storage.resolve(level, s.storagePositions()), stack);
            if (!rest.isEmpty()) level.addFreshEntity(new ItemEntity(level, s.center.getX() + 0.5, s.center.getY() + 1, s.center.getZ() + 0.5, rest));
        } else if (s.story.lairPos != null && level.isLoaded(s.story.lairPos)) {
            level.addFreshEntity(new ItemEntity(level, s.story.lairPos.getX() + 0.5, s.story.lairPos.getY() + 1, s.story.lairPos.getZ() + 0.5, stack));
        }
    }

    /** Test hook: number of lair-map / compass trails running. */
    public static int trailCount() {
        return TRAILS.size();
    }

    // ---- the Town Hall data ----------------------------------------------------------------------------------------

    private static StoryView.Obj obj(String key, int cur, int req, boolean done) {
        return new StoryView.Obj(Component.translatable("story.hearthholm." + key), done ? req : cur, req, done);
    }

    private static Component t(String key, Object... args) {
        return Component.translatable("story.hearthholm." + key, args);
    }

    public static StoryView view(ServerLevel level, Settlement s) {
        StoryState st = s.story;
        if (st.chapter == 0) return StoryView.NONE;
        long now = level.getGameTime();
        List<StoryView.Obj> o = new ArrayList<>();
        Component status = Component.empty();
        int action = A_NONE;
        boolean enabled = false;
        Component label = Component.empty();
        boolean active = st.stage >= StoryChain.S_ACTIVE;
        int[] c = st.counters;
        switch (st.chapterEnum()) {
            case CH1 -> {
                o.add(obj("ch1.obj1", Math.min(c[StoryChain.C_KILLS], Balance.STORY_KILLS), Balance.STORY_KILLS, c[StoryChain.C_RAID] == 1 || c[StoryChain.C_KILLS] >= Balance.STORY_KILLS));
                o.add(obj("ch1.obj2", c[StoryChain.C_SIGILS], Balance.STORY_SIGILS, StoryChain.sigilsDone(st)));
                action = A_DELIVER;
                label = t("ch1.button");
                enabled = active && !StoryChain.sigilsDone(st);
            }
            case CH2 -> {
                o.add(obj("ch2.obj1", Math.min(c[StoryChain.C_RIFTS], Balance.STORY_RIFTS), Balance.STORY_RIFTS, c[StoryChain.C_RIFTS] >= Balance.STORY_RIFTS));
                o.add(obj("ch2.obj2", 0, 0, false));
                if (!active) status = t("ch2.need_tier");
                else if (st.stage == StoryChain.S_NEED_HERBALIST) status = t("ch2.need_herbalist");
                else if (st.stage == StoryChain.S_STUDYING) status = t("ch2.studying", Expeditions.formatEta(st.timer - now));
                else if (!s.rift.open()) status = t("ch2.no_rift");
            }
            case CH3 -> {
                o.add(obj("ch3.obj1", 0, 0, StoryChain.scarUnderway(s) || c[StoryChain.C_MAP] == 1));
                o.add(obj("ch3.obj2", 0, 0, c[StoryChain.C_MAP] == 1));
                status = !active ? t("ch3.need_table") : StoryChain.scarUnderway(s) ? t("ch3.underway") : t("ch3.send");
            }
            case CH4 -> {
                int party = s.owner == null ? 0 : Party.members(level.getServer(), s.owner).size();
                o.add(obj("ch4.obj1", 0, 0, st.stage >= StoryChain.S_ENCOUNTER));
                o.add(obj("ch4.obj2", Math.min(party, Balance.STORY_PARTY_MIN), Balance.STORY_PARTY_MIN, party >= Balance.STORY_PARTY_MIN));
                o.add(obj("ch4.obj3", 0, 0, false));
                if (!active) status = t("ch4.need_tier");
                else if (st.stage == StoryChain.S_ENCOUNTER) status = t("ch4.fight");
                else if (st.stage == StoryChain.S_LOSING) status = t("ch4.lost");
                else if (st.retryAfter > now) status = t("ch4.retry", Expeditions.formatEta(st.retryAfter - now));
                else status = t("ch4.go");
                action = A_MAP;
                label = t("ch4.button");
                enabled = active && st.lairPos != null;
            }
            default -> status = t("done.status");
        }
        return new StoryView(st.chapter, st.stage, List.copyOf(o), status, action, label, enabled);
    }

    // ---- the validated desk action (C2S) ----------------------------------------------------------------------------

    public static void handleAction(ServerPlayer player, ServerLevel level, Settlement s, BlockPos desk, int action) {
        if (!SettlementService.canManage(player, s) || player.distanceToSqr(Vec3.atCenterOf(desk)) > 64) return;
        StoryState st = s.story;
        if (action == A_DELIVER) {
            if (st.chapter != 1 || st.stage != StoryChain.S_ACTIVE || st.counters[StoryChain.C_SIGILS] >= Balance.STORY_SIGILS) return;
            int need = Balance.STORY_SIGILS - st.counters[StoryChain.C_SIGILS], got = 0;
            for (int i = 0; i < player.getInventory().getContainerSize() && got < need; i++) {
                ItemStack stack = player.getInventory().getItem(i);
                if (!stack.is(ModItems.ASH_SIGIL)) continue;
                int k = Math.min(need - got, stack.getCount());
                stack.shrink(k);
                got += k;
            }
            if (got < need) {   // the guards bring loot to the warehouse: the sigils may lie there
                List<Container> storage = Storage.resolve(level, s.storagePositions());
                got += Storage.take(storage, x -> x.is(ModItems.ASH_SIGIL), need - got).getCount();
            }
            if (got == 0) {
                SettlementService.say(player, "story_no_sigils", need);
                return;
            }
            st.counters[StoryChain.C_SIGILS] += got;
            progress(level, s, "ch1.obj2", st.counters[StoryChain.C_SIGILS], Balance.STORY_SIGILS);
            Fx.quest(level, player.blockPosition());
            StoryChain.dirty(level);
            StoryChain.checkChapter1(level, s);
        } else if (action == A_MAP) {
            if (st.chapter != 4 || st.stage < StoryChain.S_ACTIVE || st.lairPos == null) return;
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                if (player.getInventory().getItem(i).is(ModItems.LAIR_MAP)) {
                    SettlementService.say(player, "story_has_map");
                    return;
                }
            }
            ItemStack map = new ItemStack(ModItems.LAIR_MAP);   // to the one who asked (the duplicate check above looked at his inventory, not the owner's)
            if (!player.getInventory().add(map)) player.spawnAtLocation(level, map);
        }
    }

    // ---- lair map and shard compass ----------------------------------------------------------------------------------

    private static Component direction(BlockPos from, BlockPos to) {
        double a = Math.atan2(to.getX() - from.getX(), -(to.getZ() - from.getZ()));
        return Component.translatable("direction.hearthholm.to." + Math.floorMod((int) Math.round(a / (Math.PI / 4)), 8));
    }

    private static int distance(BlockPos a, BlockPos b) {
        return (int) Math.round(Math.sqrt(a.distSqr(new BlockPos(b.getX(), a.getY(), b.getZ()))));
    }

    /** Use of the lair map: direction and distance of the lair in chat and a 10 second particle trail. */
    public static void useMap(ServerPlayer p, ServerLevel level) {
        Settlement best = null;
        for (Settlement s : SettlementManager.get(level.getServer()).all()) {
            if (s.story.lairPos != null && s.dimension.equals(level.dimension()) && SettlementService.canManage(p, s)) { best = s; break; }
        }
        if (best == null) {
            SettlementService.say(p, "story_map_blank");
            return;
        }
        BlockPos lair = best.story.lairPos;
        p.sendSystemMessage(Component.translatable("story.hearthholm.msg.map_use", distance(p.blockPosition(), lair), direction(p.blockPosition(), lair)).withStyle(ChatFormatting.GOLD));
        TRAILS.put(p.getUUID(), new Trail(lair, level.getGameTime() + Balance.STORY_TRAIL_TICKS));
    }

    /** Use of the shard compass: the nearest open rift of the player's settlement, else a quiet hum. */
    public static void useCompass(ServerPlayer p, ServerLevel level) {
        Settlement best = null;
        double bd = Double.MAX_VALUE;
        for (Settlement s : SettlementManager.get(level.getServer()).all()) {
            double d = s.center.distSqr(p.blockPosition());
            if (s.dimension.equals(level.dimension()) && d < bd && SettlementService.canManage(p, s)) { bd = d; best = s; }
        }
        if (best == null || !best.rift.open()) {
            p.sendSystemMessage(Component.translatable("story.hearthholm.msg.compass_quiet").withStyle(ChatFormatting.GRAY));
            return;
        }
        BlockPos core = best.rift.core;
        p.sendSystemMessage(Component.translatable("story.hearthholm.msg.compass_use", distance(p.blockPosition(), core), direction(p.blockPosition(), core)).withStyle(ChatFormatting.LIGHT_PURPLE));
        TRAILS.put(p.getUUID(), new Trail(core, level.getGameTime() + Balance.STORY_TRAIL_TICKS / 2));
    }

    /** Once per second: the dots of the active trails (only the user sees them) and the distance on the action bar. */
    static void tickTrails(MinecraftServer server) {
        if (TRAILS.isEmpty()) return;
        Iterator<Map.Entry<UUID, Trail>> it = TRAILS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Trail> e = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            Trail t = e.getValue();
            if (p == null || !p.isAlive() || p.level().getGameTime() >= t.end()) {
                it.remove();
                continue;
            }
            double dx = t.target().getX() + 0.5 - p.getX(), dz = t.target().getZ() + 0.5 - p.getZ();
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len < 2) continue;
            ServerLevel level = p.level();
            for (int k = 3; k <= 30; k += 3) {
                double f = Math.min(k, len) / len;
                level.sendParticles(p, ParticleTypes.END_ROD, true, true, p.getX() + dx * f, p.getY() + 0.4, p.getZ() + dz * f, 1, 0.05, 0.05, 0.05, 0.0);
            }
            p.sendOverlayMessage(Component.translatable("story.hearthholm.msg.trail", (int) len).withStyle(ChatFormatting.GOLD));
        }
    }
}
