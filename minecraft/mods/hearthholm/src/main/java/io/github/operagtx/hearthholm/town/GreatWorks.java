package io.github.operagtx.hearthholm.town;

import com.mojang.serialization.Codec;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.GreatWorkBlock;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.*;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave G4: the four great buildings. Each has a heart block ({@link GreatWorkBlock}) that registers itself with the settlement
 * it is placed in; the building <b>stands</b> while the heart is in place and at least {@link Kind#minBlocks} built blocks
 * surround it (the blueprint has roughly 1.4x that many), checked every 30 seconds. One of each per settlement.
 * <ul>
 *   <li>cathedral: every resident keeps the thought "cathedral" (+{@link Balance#GREAT_CATHEDRAL_MOOD}), the town gains
 *       {@link Balance#GREAT_CATHEDRAL_RENOWN} renown a day;</li>
 *   <li>lighthouse: raids are seen coming {@link Balance#GREAT_LIGHTHOUSE_WARNING_PERCENT}% earlier and come
 *       {@link Balance#GREAT_LIGHTHOUSE_RAID_PERCENT}% weaker (hooks in {@code Threats});</li>
 *   <li>great forge: once a day every worn tool and armour piece in the storage and on the residents mends
 *       {@link Balance#GREAT_FORGE_REPAIR_PERCENT}% of its durability;</li>
 *   <li>founder's monument: {@link Balance#GREAT_MONUMENT_RENOWN} renown a day and the thought "proud" for everyone.</li>
 * </ul>
 * State: {@code hearthholm:great_works} (settlement id -> kind -> heart pos, plus which ones were announced).
 */
public final class GreatWorks {
    public enum Kind {
        // thresholds: about 70% of what tools/gen_g4_blueprints.py counts around each heart (1090 / 1005 / 867 / 193)
        CATHEDRAL("cathedral", "cathedral", 760, 9, 3, 18),
        LIGHTHOUSE("lighthouse", "lighthouse", 700, 6, 21, 6),
        GREAT_FORGE("great_forge", "great_forge", 600, 8, 2, 13),
        MONUMENT("monument", "founder_monument", 135, 7, 2, 9);

        private final String id, blueprint;
        /** Built blocks needed around the heart, and the counted box: horizontal reach, layers below and above the heart. */
        public final int minBlocks, reach, below, above;

        Kind(String id, String blueprint, int minBlocks, int reach, int below, int above) {
            this.id = id;
            this.blueprint = blueprint;
            this.minBlocks = minBlocks;
            this.reach = reach;
            this.below = below;
            this.above = above;
        }

        public String id() { return id; }
        public String blueprint() { return blueprint; }
        public Component label() { return Component.translatable("great_work.hearthholm." + id); }

        public static @Nullable Kind byId(String id) {
            for (Kind k : values()) if (k.id.equals(id)) return k;
            return null;
        }
    }

    private GreatWorks() {}

    // ---- saved state --------------------------------------------------------------------------------------------------------------------

    public static final class State extends SavedData {
        private static final Codec<Map<String, Map<String, BlockPos>>> HEARTS =
                Codec.unboundedMap(Codec.STRING, Codec.unboundedMap(Codec.STRING, BlockPos.CODEC));
        public static final Codec<State> CODEC = com.mojang.serialization.codecs.RecordCodecBuilder.create(i -> i.group(
                HEARTS.optionalFieldOf("hearts", Map.of()).forGetter(s -> s.hearts),
                Codec.STRING.listOf().optionalFieldOf("standing", List.of()).forGetter(s -> List.copyOf(s.standing)),
                Codec.unboundedMap(Codec.STRING, Codec.LONG).optionalFieldOf("last_day", Map.of()).forGetter(s -> s.lastDay)
        ).apply(i, State::new));
        private static final SavedDataType<State> TYPE = new SavedDataType<>(Hearthholm.id("great_works"), State::new, CODEC,
                DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

        final Map<String, Map<String, BlockPos>> hearts = new HashMap<>();
        /** "settlementId/kind" of the buildings that stand (announced once when they first stand). */
        final Set<String> standing = new LinkedHashSet<>();
        /** Last day the daily effects ran, per settlement. */
        final Map<String, Long> lastDay = new HashMap<>();

        public State() {}

        State(Map<String, Map<String, BlockPos>> h, List<String> st, Map<String, Long> ld) {
            h.forEach((k, v) -> hearts.put(k, new HashMap<>(v)));
            standing.addAll(st);
            lastDay.putAll(ld);
        }

        public Set<String> standing() { return Collections.unmodifiableSet(standing); }

        /** Tests: pretend the daily effects last ran on {@code day}. */
        public void setLastDay(Settlement s, long day) {
            lastDay.put(s.id.toString(), day);
            setDirty();
        }

        public static State get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(TYPE);
        }
    }

    // ---- registration and standing check --------------------------------------------------------------------------------------------------

    public static void onHeartPlaced(ServerLevel level, BlockPos pos, Kind kind) {
        Settlement s = SettlementManager.get(level.getServer()).at(level.dimension(), pos);
        if (s == null) return;
        State st = State.get(level.getServer());
        Map<String, BlockPos> mine = st.hearts.computeIfAbsent(s.id.toString(), k -> new HashMap<>());
        BlockPos old = mine.get(kind.id);
        // a second heart of the same kind never takes over from a building that stands (one of each per town)
        if (old != null && !old.equals(pos) && stands(level.getServer(), s, kind) && level.isLoaded(old)
                && level.getBlockState(old).getBlock() instanceof GreatWorkBlock g && g.kind() == kind) return;
        mine.put(kind.id, pos.immutable());
        st.setDirty();
        check(level, s);   // a builder may place the heart last: count at once
    }

    /** True while this settlement's building of {@code kind} stands. */
    public static boolean stands(MinecraftServer server, Settlement s, Kind kind) {
        return State.get(server).standing.contains(s.id + "/" + kind.id);
    }

    /** Built blocks in the box around a heart (natural ground, plants and air do not count). */
    public static int builtBlocks(ServerLevel level, BlockPos heart, Kind kind) {
        int n = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = -kind.below; y <= kind.above; y++) {
            for (int x = -kind.reach; x <= kind.reach; x++) {
                for (int z = -kind.reach; z <= kind.reach; z++) {
                    m.set(heart.getX() + x, heart.getY() + y, heart.getZ() + z);
                    if (isBuilt(level.getBlockState(m))) n++;
                }
            }
        }
        return n;
    }

    public static boolean isBuilt(BlockState b) {   // wave T4: also counts the pier around a mooring post
        if (b.isAir() || !b.getFluidState().isEmpty() || b.canBeReplaced()) return false;
        return !(b.is(BlockTags.DIRT) || b.is(BlockTags.BASE_STONE_OVERWORLD) || b.is(BlockTags.SAND) || b.is(BlockTags.LEAVES)
                || b.is(Blocks.GRAVEL) || b.is(BlockTags.SNOW) || b.is(BlockTags.FLOWERS) || b.is(BlockTags.SAPLINGS)
                || b.is(Blocks.FARMLAND) || b.is(Blocks.DIRT_PATH));
    }

    /** Re-checks every registered heart of {@code s}; announces a building the first time it stands, and a lost one. */
    public static void check(ServerLevel level, Settlement s) {
        State st = State.get(level.getServer());
        Map<String, BlockPos> mine = st.hearts.get(s.id.toString());
        if (mine == null || mine.isEmpty()) return;
        for (Map.Entry<String, BlockPos> e : List.copyOf(mine.entrySet())) {
            Kind kind = Kind.byId(e.getKey());
            BlockPos p = e.getValue();
            if (kind == null || !level.isLoaded(p)) continue;
            String key = s.id + "/" + kind.id;
            boolean heartHere = level.getBlockState(p).getBlock() instanceof GreatWorkBlock g && g.kind() == kind;
            if (!heartHere) {
                mine.remove(e.getKey());
                st.setDirty();
            }
            boolean up = heartHere && s.contains(level.dimension(), p) && builtBlocks(level, p, kind) >= kind.minBlocks;
            if (up && st.standing.add(key)) {
                st.setDirty();
                announce(level, s, kind, p);
            } else if (!up && st.standing.remove(key)) {
                st.setDirty();
                SettlementService.notify(level, s, Component.translatable("message.hearthholm.great_work_lost", kind.label())
                        .withStyle(ChatFormatting.RED));
            }
        }
    }

    private static void announce(ServerLevel level, Settlement s, Kind kind, BlockPos p) {
        s.addRenown(Balance.GREAT_WORK_RENOWN);
        SettlementService.manager(level).setDirty();
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_GREAT_WORK,
                Component.translatable("chronicle.hearthholm.great_work", kind.label()), null,
                s.ownerName, "great_work.hearthholm." + kind.id());
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.great_work_done", kind.label(),
                Component.translatable("great_work.hearthholm." + kind.id + ".effect"), Balance.GREAT_WORK_RENOWN).withStyle(ChatFormatting.GOLD));
        Fx.levelUp(level, p, true);
        level.playSound(null, p, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.NEUTRAL, 1.0f, 1.0f);
    }

    // ---- effects --------------------------------------------------------------------------------------------------------------------------

    /** Once a second from {@code SettlementEvents} for each loaded settlement. */
    public static void tick(ServerLevel level, Settlement s) {
        if (level.getGameTime() % 600 == 37) check(level, s);
        State st = State.get(level.getServer());
        boolean cathedral = stands(level.getServer(), s, Kind.CATHEDRAL), monument = stands(level.getServer(), s, Kind.MONUMENT),
                forge = stands(level.getServer(), s, Kind.GREAT_FORGE);
        if (!cathedral && !monument && !forge) return;
        if (level.getGameTime() % 100 == 0) {
            for (ResidentRecord r : s.residents) {
                if (!(level.getEntity(r.uuid) instanceof SettlerEntity e) || !e.isAlive()) continue;
                if (cathedral && !e.hasThought("cathedral")) {
                    e.addThought("cathedral", Balance.GREAT_CATHEDRAL_MOOD, 24000);
                    level.sendParticles(ParticleTypes.END_ROD, e.getX(), e.getY() + 2.1, e.getZ(), 3, 0.2, 0.1, 0.2, 0.01);
                }
                if (monument && !e.hasThought("proud")) e.addThought("proud", Balance.GREAT_MONUMENT_MOOD, 24000);
            }
        }
        long day = SettlementService.day(level);
        Long last = st.lastDay.get(s.id.toString());
        if (last != null && last >= day) return;
        st.lastDay.put(s.id.toString(), day);
        st.setDirty();
        if (last == null) return;   // first sighting: effects start tomorrow
        int renown = (cathedral ? Balance.GREAT_CATHEDRAL_RENOWN : 0) + (monument ? Balance.GREAT_MONUMENT_RENOWN : 0);
        if (renown > 0) {
            s.addRenown(renown);
            SettlementService.manager(level).setDirty();
        }
        if (forge) mendAll(level, s);
    }

    /** Great forge: one round of mending over the storage and the residents' gear; returns the number of mended items. */
    public static int mendAll(ServerLevel level, Settlement s) {
        int mended = 0;
        for (Container c : Storage.resolve(level, s.storagePositions())) {
            for (int i = 0; i < c.getContainerSize(); i++) {
                if (mend(c.getItem(i))) mended++;
            }
            c.setChanged();
        }
        for (ResidentRecord r : s.residents) {
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e)) continue;
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                if (mend(e.getItemBySlot(slot))) mended++;
            }
        }
        return mended;
    }

    private static boolean mend(ItemStack st) {
        if (st.isEmpty() || !st.isDamageableItem() || !st.isDamaged()) return false;
        int fix = Math.max(1, st.getMaxDamage() * Balance.GREAT_FORGE_REPAIR_PERCENT / 100);
        st.setDamageValue(Math.max(0, st.getDamageValue() - fix));
        return true;
    }

    // ---- hooks ----------------------------------------------------------------------------------------------------------------------------

    /** Threats: the warning time of a raid on {@code s}. */
    public static int raidWarningTicks(MinecraftServer server, Settlement s, int ticks) {
        return stands(server, s, Kind.LIGHTHOUSE) ? ticks * (100 + Balance.GREAT_LIGHTHOUSE_WARNING_PERCENT) / 100 : ticks;
    }

    /** Threats: the strength of a raid on {@code s}. */
    public static int raidStrength(MinecraftServer server, Settlement s, int strength) {
        if (!stands(server, s, Kind.LIGHTHOUSE)) return strength;
        return Math.max(1, strength - Math.max(1, strength * Balance.GREAT_LIGHTHOUSE_RAID_PERCENT / 100));
    }

    public static int standingCount(MinecraftServer server, Settlement s) {
        int n = 0;
        for (Kind k : Kind.values()) if (stands(server, s, k)) n++;
        return n;
    }

    /** Overview line: the great buildings that stand, or {@code null} when none. */
    public static @Nullable Component overview(MinecraftServer server, Settlement s) {
        MutableComponent out = null;
        for (Kind k : Kind.values()) {
            if (!stands(server, s, k)) continue;
            if (out == null) out = Component.empty().append(k.label());
            else out.append(", ").append(k.label());
        }
        return out;
    }
}
