package io.github.operagtx.hearthholm.town.infirmary;

import com.mojang.serialization.Codec;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.perf.ServerConfig;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.settlement.BuiltStructure;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.war.Assault;
import io.github.operagtx.hearthholm.town.war.WarRules;
import io.github.operagtx.hearthholm.town.war.WarState;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * INF1: the infirmary. A resident who would die in their own town while it is being attacked (an Ashborn or rift raid,
 * a player's assault) is carried to a free cot - a bed inside a built "infirmary" / "infirmary_2" - instead: armour and
 * weapons drop where they fell, level and skills stay, and after {@link ServerConfig#infirmaryDays} days
 * ({@link ServerConfig#infirmaryHealerDays} with a healer and a herbalist table in an infirmary) they get up healthy.
 * Attackers on a campaign, fighters at the Great Rift core and anyone without a free cot die as before.
 * Stored server-wide by settler UUID: town, cot, the day of recovery.
 */
public final class Infirmary extends SavedData {
    public static final Codec<Infirmary> CODEC = CompoundTag.CODEC.xmap(Infirmary::new, i -> i.data.copy());
    private static final SavedDataType<Infirmary> TYPE = new SavedDataType<>(Hearthholm.id("infirmary"),
            () -> new Infirmary(new CompoundTag()), CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    /** Infirmary blueprints and their cots (documentation: the cots are the beds actually standing inside). */
    public static final Map<String, Integer> PLACES = Map.of("infirmary", 4, "infirmary_2", 8);
    /** Fast flag on the entity (persistent data), mirrors the saved record. */
    public static final String FLAG = "hh_wounded";

    private final CompoundTag data;

    private Infirmary(CompoundTag data) { this.data = data; }

    public static Infirmary get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    private CompoundTag rows() { return data.getCompoundOrEmpty("w"); }

    public record Patient(UUID settler, UUID town, BlockPos cot, long until, String name) {}

    public List<Patient> patients(@Nullable UUID town) {
        List<Patient> out = new ArrayList<>();
        CompoundTag w = rows();
        for (String k : w.keySet()) {
            CompoundTag r = w.getCompoundOrEmpty(k);
            UUID t = UUID.fromString(r.getStringOr("town", k));
            if (town != null && !town.equals(t)) continue;
            out.add(new Patient(UUID.fromString(k), t, BlockPos.of(r.getLongOr("cot", 0)), r.getLongOr("until", 0), r.getStringOr("name", "?")));
        }
        out.sort(Comparator.comparingLong(Patient::until));
        return out;
    }

    public @Nullable Patient patient(UUID settler) {
        CompoundTag r = rows().getCompoundOrEmpty(settler.toString());
        if (r.isEmpty()) return null;
        return new Patient(settler, UUID.fromString(r.getStringOr("town", settler.toString())), BlockPos.of(r.getLongOr("cot", 0)),
                r.getLongOr("until", 0), r.getStringOr("name", "?"));
    }

    /** Whether this settler lies wounded (cheap: the entity flag). */
    public static boolean wounded(SettlerEntity e) {
        return e.getPersistentData().getLongOr(FLAG, 0) > 0;
    }

    // ---- places ---------------------------------------------------------------------------------------------------

    /** The boxes of the town's built infirmaries. */
    public static List<AABB> boxes(Settlement s) {
        List<AABB> out = new ArrayList<>();
        for (BuiltStructure b : s.builtStructures) {
            if (!PLACES.containsKey(b.blueprintId.getPath())) continue;
            AABB box = b.worldBox();
            if (box != null) out.add(box);
        }
        return out;
    }

    public static boolean inInfirmary(Settlement s, BlockPos p) {
        for (AABB box : boxes(s)) if (box.contains(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5)) return true;
        return false;
    }

    /** Every cot (bed head) standing inside the town's infirmaries. */
    public static List<BlockPos> cots(ServerLevel level, Settlement s) {
        List<BlockPos> out = new ArrayList<>();
        for (AABB box : boxes(s)) {
            for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                    BlockPos.containing(box.maxX - 1e-3, box.maxY - 1e-3, box.maxZ - 1e-3))) {
                if (!level.isLoaded(p)) continue;
                BlockState st = level.getBlockState(p);
                if (st.getBlock() instanceof BedBlock && st.getValue(BedBlock.PART) == BedPart.HEAD) out.add(p.immutable());
            }
        }
        return out;
    }

    public @Nullable BlockPos freeCot(ServerLevel level, Settlement s) {
        Set<BlockPos> taken = new HashSet<>();
        for (Patient p : patients(s.id)) taken.add(p.cot());
        for (BlockPos c : cots(level, s)) if (!taken.contains(c)) return c;
        return null;
    }

    /** A healer of the town and a herbalist table inside one of its infirmaries: shorter recovery. */
    public static boolean healerOn(ServerLevel level, Settlement s) {
        boolean table = false;
        for (AABB box : boxes(s)) {
            for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                    BlockPos.containing(box.maxX - 1e-3, box.maxY - 1e-3, box.maxZ - 1e-3))) {
                if (level.isLoaded(p) && level.getBlockState(p).is(ModBlocks.HERBALIST_TABLE)) { table = true; break; }
            }
            if (table) break;
        }
        if (!table) return false;
        Infirmary inf = get(level.getServer());
        for (ResidentRecord r : s.residents) {
            if (inf.patient(r.uuid) != null) continue;
            if (level.getEntity(r.uuid) instanceof SettlerEntity e && e.isAlive() && e.professionId().equals(Professions.HEALER.id())) return true;
        }
        return false;
    }

    /** The town is being attacked: an Ashborn / rift raid or a player's army at its gates. */
    public static boolean underAttack(MinecraftServer server, Settlement s) {
        if (s.raid.phase != RaidState.NONE) return true;
        WarState.Campaign c = Assault.against(server, s.id);
        return c != null && c.state == WarState.Campaign.ASSAULT;
    }

    // ---- hooks ----------------------------------------------------------------------------------------------------

    public static void init() {
        HhEvents.ALLOW_DAMAGE.register((victim, src, amount) -> !(victim instanceof SettlerEntity e && wounded(e)));
        HhEvents.SERVER_TICK_END.register(s -> { if (s.getTickCount() % 40 == 0) get(s).tick(s); });
        HhEvents.COMMANDS.register((d, ctx, env) -> d.register(Commands.literal("hearthholm").then(Commands.literal("infirmary")
                .executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    Settlement s = SettlementManager.get(c.getSource().getServer()).all().stream()
                            .filter(t -> SettlementService.isOwnerOrCoOwner(t, p.getUUID())).findFirst().orElse(null);
                    if (s == null) { c.getSource().sendFailure(Component.translatable("message.hearthholm.infirmary_no_town")); return 0; }
                    report(p, s);
                    return 1;
                }))));
    }

    public static void report(ServerPlayer p, Settlement s) {
        ServerLevel level = p.level();
        Infirmary inf = get(level.getServer());
        List<Patient> list = inf.patients(s.id);
        long day = SettlementService.day(level);
        p.sendSystemMessage(Component.translatable("message.hearthholm.infirmary_head", list.size(), cots(level, s).size(),
                Component.translatable(healerOn(level, s) ? "message.hearthholm.infirmary_healer" : "message.hearthholm.infirmary_no_healer"))
                .withStyle(ChatFormatting.GOLD));
        for (Patient pt : list)
            p.sendSystemMessage(Component.translatable("message.hearthholm.infirmary_row", pt.name(), Math.max(0, pt.until() - day)));
    }

    /** From {@code HhEvents.ALLOW_DEATH} (after the perks): carry a fallen defender to a cot instead of dying. */
    public static boolean allowDeath(LivingEntity victim, DamageSource src, float amount) {
        if (!(victim instanceof SettlerEntity e) || !(e.level() instanceof ServerLevel level) || ServerConfig.infirmaryDays <= 0) return true;
        if (wounded(e)) { e.setHealth(1f); return false; }   // already down: never dies in the cot
        if (io.github.operagtx.hearthholm.town.tournament.Tournament.fighter(e)) return true;   // TRN1: the tournament knocks out instead
        Settlement s = e.settlement();
        if (s == null || e.isLeaving() || e.onCampaign() || !level.dimension().equals(s.dimension)) return true;
        long r = s.radius() + 32L;
        if (e.blockPosition().distSqr(s.center) > r * r) return true;   // far from home (e.g. the rift core): no infirmary
        if (!underAttack(level.getServer(), s)) return true;
        Infirmary inf = get(level.getServer());
        BlockPos cot = inf.freeCot(level, s);
        if (cot == null) {
            if (s.stats.getOrDefault("inf_warned", -1) != (int) SettlementService.day(level)) {   // once a day
                s.stats.put("inf_warned", (int) SettlementService.day(level));
                SettlementService.notifyOwner(e, Component.translatable(boxes(s).isEmpty()
                        ? "message.hearthholm.infirmary_none" : "message.hearthholm.infirmary_full", e.getName()).withStyle(ChatFormatting.RED));
            }
            return true;
        }
        inf.wound(level, s, e, cot);
        return false;
    }

    private void wound(ServerLevel level, Settlement s, SettlerEntity e, BlockPos cot) {
        UUID war = WarRules.warOf(level, e);   // a defender's fall counts for the assault (and its drops for the field)
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot.getType() != EquipmentSlot.Type.HUMANOID_ARMOR && slot.getType() != EquipmentSlot.Type.HAND) continue;
            ItemStack eq = e.getItemBySlot(slot);
            if (eq.isEmpty()) continue;
            var it = e.spawnAtLocation(level, eq.copy());
            if (war != null) WarRules.markDrop(it, war);
            e.setItemSlot(slot, ItemStack.EMPTY);
        }
        long day = SettlementService.day(level);
        int days = healerOn(level, s) ? Math.min(ServerConfig.infirmaryHealerDays, ServerConfig.infirmaryDays) : ServerConfig.infirmaryDays;
        CompoundTag row = new CompoundTag();
        row.putString("town", s.id.toString());
        row.putLong("cot", cot.asLong());
        row.putLong("until", day + days);
        row.putString("name", e.getName().getString());
        CompoundTag w = rows();
        w.put(e.getUUID().toString(), row);
        data.put("w", w);
        setDirty();
        e.getPersistentData().putLong(FLAG, day + days);
        e.stopRiding();
        e.setTarget(null);
        e.clearFire();
        e.removeAllEffects();
        e.setHealth(1f);
        e.setPermanentlyInvulnerable(true);   // no longer seen as an enemy
        e.brain().pause();
        lie(e, cot);
        SettlementService.notifyOwner(e, Component.translatable("message.hearthholm.infirmary_wounded", e.getName(), days).withStyle(ChatFormatting.YELLOW));
    }

    private static void lie(SettlerEntity e, BlockPos cot) {
        if (e.isSleeping() && cot.equals(e.getSleepingPos().orElse(null))) return;
        if (e.isSleeping()) e.stopSleeping();
        e.teleportTo(cot.getX() + 0.5, cot.getY() + 0.6, cot.getZ() + 0.5);
        if (e.level().getBlockState(cot).getBlock() instanceof BedBlock) e.startSleeping(cot);
    }

    private void tick(MinecraftServer server) {
        CompoundTag w = rows();
        if (w.isEmpty()) return;
        boolean changed = false;
        for (String k : List.copyOf(w.keySet())) {
            CompoundTag r = w.getCompoundOrEmpty(k);
            Settlement s = SettlementManager.get(server).byId(UUID.fromString(r.getStringOr("town", k)));
            ServerLevel level = s == null ? null : server.getLevel(s.dimension);
            UUID id = UUID.fromString(k);
            if (s == null || level == null || s.resident(id) == null) { w.remove(k); changed = true; continue; }   // town or resident gone
            if (!(level.getEntity(id) instanceof SettlerEntity e)) continue;   // not loaded: keeps waiting
            if (SettlementService.day(level) >= r.getLongOr("until", 0)) {
                recover(e);
                w.remove(k);
                changed = true;
                continue;
            }
            if (!wounded(e)) e.getPersistentData().putLong(FLAG, r.getLongOr("until", 1));
            lie(e, BlockPos.of(r.getLongOr("cot", 0)));
            e.setStatus(Component.translatable("status.hearthholm.wounded", Math.max(1, r.getLongOr("until", 0) - SettlementService.day(level))));
        }
        if (changed) { data.put("w", w); setDirty(); }
    }

    private static void recover(SettlerEntity e) {
        e.getPersistentData().remove(FLAG);
        e.setPermanentlyInvulnerable(false);
        if (e.isSleeping()) e.stopSleeping();
        e.setHealth(e.getMaxHealth());
        e.brain().pause();
        SettlementService.notifyOwner(e, Component.translatable("message.hearthholm.infirmary_recovered", e.getName()).withStyle(ChatFormatting.GREEN));
    }

    /** Test / operator hook: recover everyone of a town now. */
    public void recoverAll(MinecraftServer server, UUID town) {
        CompoundTag w = rows();
        for (Patient p : patients(town)) {
            Settlement s = SettlementManager.get(server).byId(town);
            ServerLevel level = s == null ? null : server.getLevel(s.dimension);
            if (level != null && level.getEntity(p.settler()) instanceof SettlerEntity e) recover(e);
            w.remove(p.settler().toString());
        }
        data.put("w", w);
        setDirty();
    }
}
