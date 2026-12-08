package io.github.operagtx.hearthholm.world.fort;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.RiftCoreBlock;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.entity.ashborn.RiftWispEntity;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.threat.RiftState;
import io.github.operagtx.hearthholm.town.Memorials;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/** Wave G2: fort garrison spawning, tower archers, captain banner aura, regrowth, warcamp rift and clearing rewards. */
public final class FortGarrison {
    public static final String TAG_FORT = "hh_fort:";
    public static final String TAG_CAPTAIN = "hh_fort_captain:";
    public static final String TAG_RETAKE = "hh_fort_retake:";

    private FortGarrison() {}

    /** Initial garrison sizes by fort kind. */
    private static int targetArchers(FortKind kind, int available) {
        int want = switch (kind) {
            case CAMP -> 1;
            case FORT -> 4;
            case WARCAMP -> 6;
            case SAMURAI_DOJO -> 0;
        };
        return Math.min(available, want);
    }

    private static int targetMelee(FortKind kind, int available) {
        int want = switch (kind) {
            case CAMP -> 3;
            case FORT -> 5;
            case WARCAMP -> 8;
            case SAMURAI_DOJO -> Balance.DOJO_GARRISON;
        };
        return Math.min(available, want);
    }

    /** Spawns archers on towers, melee garrison, optional captain and cage prisoners when a player first approaches within 48 blocks. */
    public static void spawnGarrison(ServerLevel level, FortData fort, FortStorage storage) {
        Blueprint bp = BlueprintLibrary.fort(fort.kind.id());
        JsonObject meta = BlueprintLibrary.fortMeta(fort.kind.id());
        if (bp == null || meta == null) return;

        RandomSource rnd = level.getRandom();
        List<BlockPos> archerSpots = archerSpots(fort, bp, meta);
        int archCount = targetArchers(fort.kind, archerSpots.size());
        for (int i = 0; i < archCount; i++) {
            BlockPos p = archerSpots.get(i);
            AshbornEntity e = spawnMember(level, fort, ModEntities.ASH_ARCHER, p, 1);
            if (e != null) fort.garrisonIds.add(e.getUUID());
        }

        List<BlockPos> meleeSpots = readPosList(fort, bp, meta.getAsJsonArray("garrison"));
        int meleeCount = targetMelee(fort.kind, meleeSpots.size());
        for (int i = 0; i < meleeCount; i++) {
            BlockPos p = meleeSpots.get(i % meleeSpots.size());
            EntityType<? extends AshbornEntity> type = fort.kind.samurai() ? dojoMember(i) : switch (i % 5) {
                case 3 -> ModEntities.ASH_ARSONIST;
                case 4 -> fort.kind == FortKind.CAMP ? ModEntities.ASH_RAIDER : ModEntities.ASH_BRUTE;
                default -> ModEntities.ASH_RAIDER;
            };
            AshbornEntity e = spawnMember(level, fort, type, p, 16);
            if (e != null) fort.garrisonIds.add(e.getUUID());
        }

        JsonElement capEl = meta.get("captain");
        if (fort.kind.hasCaptain() && capEl != null && !capEl.isJsonNull() && !fort.isCaptainDead()) {
            JsonArray arr = capEl.getAsJsonArray();
            BlockPos cp = bp.toWorld(fort.stake, fort.facing, arr.get(0).getAsInt(), arr.get(1).getAsInt(), arr.get(2).getAsInt());
            AshbornEntity cap = spawnCaptain(level, fort, cp);
            if (cap != null) fort.garrisonIds.add(cap.getUUID());
        }

        if (fort.kind.hasPrisoners()) {
            FortPrisoners.spawnPrisoners(level, fort, bp, meta);
        }

        fort.setGarrisonSpawned(true);
        fort.lastRespawnDay = SettlementService.day(level);
        storage.setDirty();
    }

    /** Wave W9: the dojo keeps samurai, every third a ninja. */
    private static EntityType<? extends AshbornEntity> dojoMember(int i) {
        return i % 3 == 2 ? ModEntities.NINJA : ModEntities.SAMURAI;
    }

    private static List<BlockPos> archerSpots(FortData fort, Blueprint bp, JsonObject meta) {
        List<BlockPos> raw = readPosList(fort, bp, meta.getAsJsonArray("archers"));
        if (raw.size() <= 4 || fort.kind == FortKind.CAMP) return raw;
        // Meta lists 2 spots per tower (pairs); spread across all 4 towers first
        List<BlockPos> spread = new ArrayList<>(raw.size());
        for (int i = 0; i < raw.size(); i += 2) spread.add(raw.get(i));
        for (int i = 1; i < raw.size(); i += 2) spread.add(raw.get(i));
        return spread;
    }

    private static List<BlockPos> readPosList(FortData fort, Blueprint bp, @Nullable JsonArray arr) {
        List<BlockPos> out = new ArrayList<>();
        if (arr == null) return out;
        for (JsonElement el : arr) {
            JsonArray p = el.getAsJsonArray();
            out.add(bp.toWorld(fort.stake, fort.facing, p.get(0).getAsInt(), p.get(1).getAsInt(), p.get(2).getAsInt()));
        }
        return out;
    }

    private static @Nullable AshbornEntity spawnMember(ServerLevel level, FortData fort, EntityType<? extends AshbornEntity> type,
                                                       BlockPos pos, int homeRadius) {
        AshbornEntity e = type.spawn(level, pos, EntitySpawnReason.EVENT);
        if (e == null) return null;
        e.setPersistenceRequired();
        e.addTag(TAG_FORT + fort.id);
        e.setHomeTo(pos, homeRadius);
        return e;
    }

    private static @Nullable AshbornEntity spawnCaptain(ServerLevel level, FortData fort, BlockPos pos) {
        AshbornEntity cap = ModEntities.ASH_BRUTE.spawn(level, pos, EntitySpawnReason.EVENT);
        if (cap == null) return null;
        cap.setPersistenceRequired();
        cap.addTag(TAG_FORT + fort.id);
        cap.addTag(TAG_CAPTAIN + fort.id);
        var maxHp = cap.getAttribute(Attributes.MAX_HEALTH);
        if (maxHp != null) maxHp.setBaseValue(Balance.FORT_CAPTAIN_HP);
        var dmg = cap.getAttribute(Attributes.ATTACK_DAMAGE);
        if (dmg != null) dmg.setBaseValue(7.0);
        cap.setHealth(Balance.FORT_CAPTAIN_HP);
        cap.setCustomName(Component.translatable("entity.hearthholm.ash_captain").withStyle(ChatFormatting.RED));
        cap.setCustomNameVisible(true);
        cap.setItemSlot(EquipmentSlot.HEAD, new ItemStack(ModBlocks.ASH_WAR_BANNER.asItem()));
        cap.setDropChance(EquipmentSlot.HEAD, 0f);
        cap.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_AXE));
        cap.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        cap.setHomeTo(pos, 2);
        return cap;
    }

    /** Once-per-second update for built uncleared forts. */
    public static void tickFort(ServerLevel level, FortData fort, FortStorage storage) {
        if (!fort.isBuilt() || fort.isDropped() || fort.isCleared() || fort.isCaptured()) return;
        if (!level.isLoaded(fort.center)) return;

        boolean playerClose = hasPlayerWithin(level, fort.center, Balance.FORT_SPAWN_RANGE);
        if (!fort.isGarrisonSpawned()) {
            if (playerClose) spawnGarrison(level, fort, storage);
            return;
        }

        tickCaptainAndAlarm(level, fort);
        if (fort.kind.hasRift() && !fort.isRiftClosed()) {
            tickWarcampRift(level, fort);
        }

        long day = SettlementService.day(level);
        if (day >= fort.lastRespawnDay + Balance.FORT_RESPAWN_DAYS && hasPlayerWithin(level, fort.center, 64)) {
            regrowGarrison(level, fort, day, storage);
        }

        if (checkCleared(level, fort, null, storage)) return;
    }

    private static void tickCaptainAndAlarm(ServerLevel level, FortData fort) {
        AshbornEntity captain = findCaptain(level, fort);
        if (captain == null || !captain.isAlive()) {
            if (fort.kind.hasCaptain() && !fort.isCaptainDead() && level.isLoaded(fort.center)) {
                // Verify via loaded garrison whether captain UUID is still alive somewhere in range
                boolean anyTaggedCap = false;
                String capTag = TAG_CAPTAIN + fort.id;
                for (AshbornEntity a : level.getEntitiesOfClass(AshbornEntity.class, fort.worldBox().inflate(32),
                        x -> x.isAlive() && x.entityTags().contains(capTag))) {
                    anyTaggedCap = true;
                    break;
                }
                if (!anyTaggedCap) {
                    fort.setCaptainDead(true);
                    FortStorage.get(level.getServer()).setDirty();
                }
            }
            return;
        }

        if (!fort.alarmed) {
            if (hasPlayerWithin(level, captain.blockPosition(), 14)) {
                fort.alarmed = true;
            } else {
                for (UUID id : fort.garrisonIds) {
                    if (level.getEntity(id) instanceof AshbornEntity a && a.isAlive() && (a.getTarget() != null || a.hurtTime > 0)) {
                        fort.alarmed = true;
                        break;
                    }
                }
            }
            if (fort.alarmed) {
                captain.setHomeTo(fort.center, 18);
                level.playSound(null, captain.blockPosition(), ModSounds.RAID_HORN, SoundSource.HOSTILE, 2.0f, 1.15f);
            }
        }

        // Chieftain-style banner aura around the captain (weaker tier)
        if ((level.getGameTime() / 20) % 2 == 0) {
            level.sendParticles(ParticleTypes.FLAME, captain.getX(), captain.getY() + 2.2, captain.getZ(), 3, 0.25, 0.2, 0.25, 0.01);
            for (AshbornEntity ally : level.getEntitiesOfClass(AshbornEntity.class, captain.getBoundingBox().inflate(14),
                    x -> x.isAlive())) {
                ally.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 70, 0, false, true));
                ally.addEffect(new MobEffectInstance(MobEffects.SPEED, 70, 0, false, true));
            }
        }
    }

    private static @Nullable AshbornEntity findCaptain(ServerLevel level, FortData fort) {
        String capTag = TAG_CAPTAIN + fort.id;
        for (UUID id : fort.garrisonIds) {
            if (level.getEntity(id) instanceof AshbornEntity a && a.entityTags().contains(capTag)) return a;
        }
        return null;
    }

    private static void tickWarcampRift(ServerLevel level, FortData fort) {
        BlockPos riftPos = warcampRiftPos(fort);
        if (riftPos == null) return;
        if (!(level.getBlockState(riftPos).getBlock() instanceof RiftCoreBlock)) {
            fort.setRiftClosed(true);
            FortStorage.get(level.getServer()).setDirty();
            return;
        }
        if (!hasPlayerWithin(level, riftPos, 64)) return;
        long now = level.getGameTime();
        if (now < fort.nextWispTick) return;
        fort.nextWispTick = now + 400;
        List<RiftWispEntity> wisps = level.getEntitiesOfClass(RiftWispEntity.class, new AABB(riftPos).inflate(24), Entity::isAlive);
        if (wisps.size() >= 4) return;
        RiftWispEntity w = ModEntities.RIFT_WISP.spawn(level, riftPos.above(), EntitySpawnReason.EVENT);
        if (w != null) {
            w.setHome(riftPos);
            level.sendParticles(ParticleTypes.REVERSE_PORTAL, w.getX(), w.getY() + 0.5, w.getZ(), 16, 0.3, 0.4, 0.3, 0.08);
        }
    }

    public static @Nullable BlockPos warcampRiftPos(FortData fort) {
        if (!fort.kind.hasRift()) return null;
        Blueprint bp = BlueprintLibrary.fort(fort.kind.id());
        JsonObject meta = BlueprintLibrary.fortMeta(fort.kind.id());
        if (bp == null || meta == null) return null;
        JsonElement el = meta.get("rift");
        if (el == null || el.isJsonNull()) return null;
        JsonArray arr = el.getAsJsonArray();
        return bp.toWorld(fort.stake, fort.facing, arr.get(0).getAsInt(), arr.get(1).getAsInt(), arr.get(2).getAsInt());
    }

    /** Removes the warcamp's rift core block when the warcamp is cleared or captured. */
    public static void closeWarcampRift(ServerLevel level, FortData fort) {
        BlockPos riftPos = warcampRiftPos(fort);
        if (riftPos != null && level.isLoaded(riftPos) && level.getBlockState(riftPos).getBlock() instanceof RiftCoreBlock) {
            level.removeBlock(riftPos, false);
            level.sendParticles(ParticleTypes.REVERSE_PORTAL, riftPos.getX() + 0.5, riftPos.getY() + 0.5, riftPos.getZ() + 0.5,
                    40, 0.5, 0.5, 0.5, 0.2);
        }
        fort.setRiftClosed(true);
    }

    /** Handles melee hits on a warcamp's rift core so players can shatter it with a sword. */
    public static boolean hitFortRift(ServerLevel level, Player player, BlockPos pos) {
        FortStorage storage = FortStorage.get(level.getServer());
        FortData fort = storage.atRift(pos);
        if (fort == null) return false;
        BlockPos expected = warcampRiftPos(fort);
        if (expected == null || !expected.equals(pos)) return false;

        ItemStack weapon = player.getMainHandItem();
        float strength = player.getAttackStrengthScale(0.5f);
        float scale = 0.2f + strength * strength * 0.8f;
        double dmg;
        if (weapon.is(ItemTags.SWORDS)) dmg = Math.max(2.0, player.getAttributeValue(Attributes.ATTACK_DAMAGE)) * scale;
        else if (weapon.is(ItemTags.AXES)) dmg = Math.max(2.0, player.getAttributeValue(Attributes.ATTACK_DAMAGE)) * 0.5 * scale;
        else dmg = 1.0;

        fort.riftHp -= Math.max(1, (int) Math.round(dmg));
        player.resetAttackStrengthTicker();
        if (!weapon.isEmpty() && weapon.isDamageableItem()) weapon.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5, 14, 0.4, 0.4, 0.4, 0.2);
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_BREAK, SoundSource.BLOCKS, 1.0f, 0.8f);

        if (fort.riftHp <= 0) {
            closeWarcampRift(level, fort);
            int shards = 3 + level.getRandom().nextInt(3);
            level.addFreshEntity(new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5,
                    new ItemStack(ModItems.RIFT_SHARD, shards)));
        } else {
            player.sendOverlayMessage(Component.translatable("message.hearthholm.rift_hit", Math.max(0, fort.riftHp), RiftState.MAX_HP)
                    .withStyle(ChatFormatting.LIGHT_PURPLE));
        }
        storage.setDirty();
        return true;
    }

    private static void regrowGarrison(ServerLevel level, FortData fort, long day, FortStorage storage) {
        Blueprint bp = BlueprintLibrary.fort(fort.kind.id());
        JsonObject meta = BlueprintLibrary.fortMeta(fort.kind.id());
        if (bp == null || meta == null) return;
        if (!pruneDead(level, fort)) return;   // G2.3: never regrow while the garrison's chunks are still loading (no double garrisons)

        int aliveArchers = 0, aliveMelee = 0;
        String capTag = TAG_CAPTAIN + fort.id;
        for (UUID id : fort.garrisonIds) {
            if (!(level.getEntity(id) instanceof AshbornEntity a) || !a.isAlive() || a.entityTags().contains(capTag)) continue;
            if (a.getType() == ModEntities.ASH_ARCHER) aliveArchers++;
            else aliveMelee++;
        }

        List<BlockPos> archSpots = archerSpots(fort, bp, meta);
        int wantArchers = targetArchers(fort.kind, archSpots.size());
        for (int i = aliveArchers; i < wantArchers; i++) {
            AshbornEntity e = spawnMember(level, fort, ModEntities.ASH_ARCHER, archSpots.get(i % archSpots.size()), 1);
            if (e != null) fort.garrisonIds.add(e.getUUID());
        }

        List<BlockPos> meleeSpots = readPosList(fort, bp, meta.getAsJsonArray("garrison"));
        int wantMelee = targetMelee(fort.kind, meleeSpots.size());
        for (int i = aliveMelee; i < wantMelee; i++) {
            BlockPos p = meleeSpots.get(i % meleeSpots.size());
            AshbornEntity e = spawnMember(level, fort, fort.kind.samurai() ? dojoMember(i)
                    : i % 3 == 2 ? ModEntities.ASH_ARSONIST : ModEntities.ASH_RAIDER, p, 16);
            if (e != null) fort.garrisonIds.add(e.getUUID());
        }

        fort.lastRespawnDay = day;
        storage.setDirty();
    }

    /** Called from {@link AshbornEntity#die}: updates garrison / captain / retake bookkeeping. */
    public static void onAshbornDied(ServerLevel level, AshbornEntity entity, @Nullable Entity killer) {
        UUID fortId = null;
        boolean captain = false;
        boolean retake = false;
        for (String tag : entity.entityTags()) {
            if (tag.startsWith(TAG_CAPTAIN)) {
                captain = true;
            } else if (tag.startsWith(TAG_FORT)) {
                fortId = parseUuid(tag.substring(TAG_FORT.length()));
            } else if (tag.startsWith(TAG_RETAKE)) {
                fortId = parseUuid(tag.substring(TAG_RETAKE.length()));
                retake = true;
            }
        }
        if (fortId == null) return;
        FortStorage storage = FortStorage.get(level.getServer());
        FortData fort = storage.byId(fortId);
        if (fort == null) return;

        if (retake) {
            FortOutpost.onRetakeRaiderDied(level, fort, entity.getUUID(), storage);
            return;
        }

        if (captain) fort.setCaptainDead(true);
        fort.garrisonIds.remove(entity.getUUID());
        storage.setDirty();
        checkCleared(level, fort, killer, storage);
    }

    private static @Nullable UUID parseUuid(String s) {
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /**
     * G2.3 (review): drops garrison ids whose entity is gone, but only when the entities of every chunk around the fort are
     * loaded. Entities load after their chunk, so a missing entity right after a chunk load is not a dead one (that used
     * to clear camps on approach and to spawn a second garrison). Deaths are also removed in {@link #onAshbornDied}.
     * Returns false when it could not check.
     */
    private static boolean pruneDead(ServerLevel level, FortData fort) {
        if (!garrisonChunksLoaded(level, fort)) return false;
        Iterator<UUID> it = fort.garrisonIds.iterator();
        while (it.hasNext()) {
            UUID id = it.next();
            Entity e = level.getEntity(id);
            if (e == null || !e.isAlive()) {
                it.remove();
            }
        }
        return true;
    }

    static boolean garrisonChunksLoaded(ServerLevel level, FortData fort) {
        Blueprint bp = BlueprintLibrary.fort(fort.kind.id());
        if (bp == null) return false;
        net.minecraft.world.phys.AABB box = bp.worldBox(fort.stake, fort.facing).inflate(Balance.FORT_GARRISON_LEASH_MARGIN);
        for (int cx = ((int) Math.floor(box.minX)) >> 4; cx <= ((int) Math.floor(box.maxX)) >> 4; cx++)
            for (int cz = ((int) Math.floor(box.minZ)) >> 4; cz <= ((int) Math.floor(box.maxZ)) >> 4; cz++)
                if (!level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.pack(cx, cz))) return false;
        return true;
    }

    public static boolean checkCleared(ServerLevel level, FortData fort, @Nullable Entity killer, FortStorage storage) {
        if (fort.isCleared() || !fort.isGarrisonSpawned()) return false;
        pruneDead(level, fort);
        if (fort.kind.hasCaptain() && !fort.isCaptainDead()) return false;
        if (fort.garrisonIds.size() > Balance.FORT_CLEAR_MAX_LEFT) return false;

        fort.setCleared(true);
        if (fort.kind.hasRift() && !fort.isRiftClosed()) {
            closeWarcampRift(level, fort);
        }
        storage.setDirty();

        Component fortName = fort.kind.label();
        Component chat = Component.translatable("message.hearthholm.fort_cleared", fortName, Balance.FORT_CLEAR_RENOWN)
                .withStyle(ChatFormatting.GOLD);
        Component title = Component.translatable("title.hearthholm.fort_cleared").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
        Component sub = Component.translatable("subtitle.hearthholm.fort_cleared", fortName).withStyle(ChatFormatting.GRAY);

        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(fort.center.getX() + 0.5, fort.center.getY(), fort.center.getZ() + 0.5) <= 96.0 * 96.0) {
                p.sendSystemMessage(chat);
                p.connection.send(new ClientboundSetTitlesAnimationPacket(10, 60, 20));
                p.connection.send(new ClientboundSetTitleTextPacket(title));
                p.connection.send(new ClientboundSetSubtitleTextPacket(sub));
                io.github.operagtx.hearthholm.world.Seasons.playTo(p, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.1f);
            }
        }

        Settlement s = resolveRewardSettlement(level, fort, killer);
        if (s != null) {
            s.addRenown(Balance.FORT_CLEAR_RENOWN);
            Memorials.recordEvent(level, s, ChronicleEntry.KIND_FORT,
                    Component.translatable("chronicle.hearthholm.fort_cleared", fortName), null,
                    s.ownerName, fortName.getString());
            SettlementService.manager(level).setDirty();
        }
        Hearthholm.LOG.info("Ash fort {} ({}) cleared at {}", fort.id, fort.kind.id(), fort.center);
        return true;
    }

    private static @Nullable Settlement resolveRewardSettlement(ServerLevel level, FortData fort, @Nullable Entity killer) {
        SettlementManager mgr = SettlementService.manager(level);
        if (killer instanceof ServerPlayer sp) {
            Settlement best = null;
            double bestDist = Double.MAX_VALUE;
            for (Settlement s : mgr.all()) {
                if (!s.dimension.equals(level.dimension()) || !SettlementService.canManage(sp, s)) continue;
                double d = s.center.distSqr(fort.center);
                if (d < bestDist) {
                    bestDist = d;
                    best = s;
                }
            }
            if (best != null) return best;
        }
        Settlement closest = null;
        double closestSq = 800.0 * 800.0;
        for (Settlement s : mgr.all()) {
            if (!s.dimension.equals(level.dimension())) continue;
            double d = s.center.distSqr(fort.center);
            if (d <= closestSq) {
                closestSq = d;
                closest = s;
            }
        }
        return closest;
    }

    public static boolean hasPlayerWithin(ServerLevel level, BlockPos center, double radius) {
        double r2 = radius * radius;
        for (ServerPlayer p : level.players()) {
            if (!p.isSpectator() && p.isAlive()
                    && p.distanceToSqr(center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5) <= r2) {
                return true;
            }
        }
        return false;
    }
}
