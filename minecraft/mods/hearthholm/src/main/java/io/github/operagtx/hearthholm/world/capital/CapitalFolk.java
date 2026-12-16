package io.github.operagtx.hearthholm.world.capital;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.BiConsumer;

/**
 * SPN3: the people of the royal capital - merchants at their stalls, patrons in the tavern, townsfolk strolling the
 * streets, guards at the gates and on the walls. They belong to no town, cannot be hurt, never leave their quarter and
 * talk in speech bubbles; a right click gets a useful word (where the arena, the exchange or the hall of fame is).
 */
public final class CapitalFolk {
    public static final String TAG = "hh_capital_folk";
    private static final String KIND = "hh_capital_kind:", POST = "hh_capital_post:";
    public static final String MERCHANT = "merchant", PATRON = "patron", TOWNSFOLK = "townsfolk", GATE_GUARD = "gate_guard", WALL_GUARD = "wall_guard";
    /** speech lines per kind: gui.hearthholm.spawn.say.<kind>.<n> */
    static final int LINES = 4, HINTS = 6;

    private CapitalFolk() {}

    public static boolean is(SettlerEntity e) {
        return e.entityTags().contains(TAG);
    }

    static String kind(SettlerEntity e) {
        for (String t : e.entityTags()) if (t.startsWith(KIND)) return t.substring(KIND.length());
        return TOWNSFOLK;
    }

    static @Nullable BlockPos post(SettlerEntity e) {
        for (String t : e.entityTags()) {
            if (!t.startsWith(POST)) continue;
            String[] p = t.substring(POST.length()).split(",");
            return new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
        }
        return null;
    }

    /** Queue the cast by chunk: a crowded market must not create every NPC on one server tick. */
    static void plan(ServerLevel level, CapitalMap map, int generation, BiConsumer<BlockPos, Runnable> enqueue) {
        RandomSource rnd = RandomSource.create(map.origin.asLong());
        int index = 0;
        for (JsonElement e : map.marks.getAsJsonArray("npc")) {
            JsonObject o = e.getAsJsonObject();
            BlockPos at = map.world(o.get("pos"));
            String kind = o.get("kind").getAsString();
            int id = index++;
            enqueue.accept(at, () -> spawn(level, kind, at, rnd, id, generation));
        }
        for (int k = 0; k < 4; k++) {
            BlockPos at = map.wall.get(k * map.wall.size() / 4);
            int id = index++;
            enqueue.accept(at, () -> spawn(level, WALL_GUARD, at, rnd, id, generation));
        }
    }

    private static final Identifier[] MERCHANTS = {Professions.COOK.id(), Professions.FARMER.id(), Professions.FISHER.id(), Professions.SMITH.id(), Professions.BEEKEEPER.id()};
    private static final Identifier[] PATRONS = {Professions.BARD.id(), Professions.CARPENTER.id(), Professions.MASON.id(), Professions.HAULER.id()};
    private static final Identifier[] TOWN = {Professions.FARMER.id(), Professions.CARPENTER.id(), Professions.HERDER.id(), Professions.HEALER.id(), Professions.LUMBERJACK.id()};

    private static void spawn(ServerLevel level, String kind, BlockPos pos, RandomSource rnd, int i, int generation) {
        SettlerEntity s = ModEntities.SETTLER.create(level, EntitySpawnReason.EVENT);
        if (s == null) return;
        s.setup(SettlerProfile.random(rnd, false), null);
        boolean guard = kind.equals(GATE_GUARD) || kind.equals(WALL_GUARD);
        s.setCosmeticProfession(guard ? Professions.GUARD.id()
                : kind.equals(MERCHANT) ? MERCHANTS[i % MERCHANTS.length]
                : kind.equals(PATRON) ? PATRONS[i % PATRONS.length] : TOWN[i % TOWN.length]);
        if (guard) {
            s.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SPEAR));
            s.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            s.setDropChance(EquipmentSlot.MAINHAND, 0f);
            s.setDropChance(EquipmentSlot.HEAD, 0f);
        }
        s.markArrived();
        s.setPersistenceRequired();
        s.setPermanentlyInvulnerable(true);
        s.addTag(TAG);
        s.addTag(KIND + kind);
        s.addTag(POST + pos.getX() + "," + pos.getY() + "," + pos.getZ());
        s.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, rnd.nextFloat() * 360f, 0f);
        CapitalActors.add(level, s, generation);
    }

    /** A right click: a useful word about the capital, by kind. */
    public static void onInteract(ServerPlayer p, SettlerEntity e) {
        e.getLookControl().setLookAt(p, 30f, 30f);
        int n = Math.floorMod(p.getRandom().nextInt(HINTS) + e.getId(), HINTS);
        e.showBubble(Capital.text("hint." + n), 120);
    }

    /** The settler brain's activity for capital folk (sits right after arrival in the priority list). */
    public static final class FolkActivity implements Activity {
        private final SettlerEntity s;
        private @Nullable MoveTo walk;
        private int wait;
        private @Nullable BlockPos home;
        private @Nullable String role;

        public FolkActivity(SettlerEntity s) { this.s = s; }

        @Override
        public boolean wants() { return is(s); }

        @Override
        public void stop() {
            if (walk != null) walk.stop(s);
            walk = null;
        }

        @Override
        public boolean tick() {
            if (!(s.level() instanceof ServerLevel sl)) return true;
            s.setFood(SettlerEntity.MAX_FOOD);
            // These tags are immutable for the lifetime of a capital actor.
            if (home == null) home = post(s);
            if (role == null) role = kind(s);
            BlockPos post = home;
            String kind = role;
            if (post == null) return true;
            s.setStatus("capital_" + kind);
            Player near = sl.getNearestPlayer(s, 6.0);
            if (walk != null) {
                if (walk.tick(s) != Task.Status.RUNNING) { walk.stop(s); walk = null; }
            } else if (--wait <= 0) {
                wait = 80 + s.getRandom().nextInt(140);
                BlockPos dest = switch (kind) {
                    case MERCHANT, GATE_GUARD, PATRON -> s.blockPosition().distSqr(post) > 4 ? post : null;
                    case WALL_GUARD -> nextOnWall(sl);
                    default -> post.offset(s.getRandom().nextInt(17) - 8, 0, s.getRandom().nextInt(17) - 8);
                };
                if (dest != null) walk = new MoveTo(Vec3.atBottomCenterOf(dest), 1.5, kind.equals(WALL_GUARD) ? 0.38 : 0.42).noHop();
            }
            if (walk == null && near != null && !kind.equals(WALL_GUARD)) s.getLookControl().setLookAt(near, 30f, 30f);
            if (!s.hasBubble() && near != null && (s.tickCount + s.getId()) % 160 == 0 && s.getRandom().nextInt(3) == 0) {
                String pool = kind.equals(WALL_GUARD) ? GATE_GUARD : kind;
                s.showBubble(Capital.text("say." + pool + "." + s.getRandom().nextInt(LINES)), 90);
            }
            return true;
        }

        private @Nullable BlockPos nextOnWall(ServerLevel sl) {
            CapitalMap map = CapitalState.get(sl.getServer()).map();
            if (map == null) return null;
            BlockPos best = null;
            double bd = Double.MAX_VALUE;
            for (BlockPos p : map.wall) {   // a random point 8..24 blocks along the wall
                double d = p.distSqr(s.blockPosition());
                if (d < 64 || d > 576) continue;
                double score = d + s.getRandom().nextInt(200);
                if (score < bd) { bd = score; best = p; }
            }
            return best;
        }
    }

    static Component name() { return Capital.text("name"); }
}
