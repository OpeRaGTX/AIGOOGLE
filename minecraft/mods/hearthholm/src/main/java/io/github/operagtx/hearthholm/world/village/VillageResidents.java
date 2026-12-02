package io.github.operagtx.hearthholm.world.village;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.Memorials;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Wave G3: manages foreign village NPCs (elder + residents), messengers, and allied defenders on SettlerEntity. */
public final class VillageResidents {
    public static final String TAG_NPC_PREFIX = "hh_village_npc:";
    public static final String TAG_ELDER = "hh_village_elder";
    public static final String TAG_MESSENGER_PREFIX = "hh_village_messenger:";
    public static final String TAG_ALLY_PREFIX = "hh_village_ally:";
    public static final String TAG_GUEST_PREFIX = "hh_village_guest:";
    public static final String TAG_RAID_PREFIX = "hh_village_raid:";

    public static final Identifier ELDER_PROF = Hearthholm.id("village_elder");
    public static final Identifier MESSENGER_PROF = Hearthholm.id("village_messenger");

    private VillageResidents() {}

    public static boolean isVillageNpc(SettlerEntity e) {
        return tagValue(e, TAG_NPC_PREFIX) != null;
    }

    public static boolean isElder(SettlerEntity e) {
        return e.entityTags().contains(TAG_ELDER);
    }

    public static boolean isMessenger(SettlerEntity e) {
        return tagValue(e, TAG_MESSENGER_PREFIX) != null;
    }

    public static boolean isAlly(SettlerEntity e) {
        return tagValue(e, TAG_ALLY_PREFIX) != null;
    }

    public static boolean isGuest(SettlerEntity e) {
        return tagValue(e, TAG_GUEST_PREFIX) != null;
    }

    /**
     * G3 review: village residents and messengers are hurt only by players, the village's raiders and /kill-type damage.
     * Stray arrows, creepers, falls and drowning would otherwise thin out a village nobody watches until it turns to ruins.
     */
    public static boolean ignoresDamage(SettlerEntity e, net.minecraft.world.damagesource.DamageSource src) {
        if (!isVillageNpc(e) && !isMessenger(e) && !isGuest(e)) return false;
        if (src.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) return false;
        var attacker = src.getEntity();
        if (attacker instanceof net.minecraft.world.entity.player.Player) return false;
        return !(isVillageNpc(e) && attacker instanceof io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity);
    }

    public static boolean isForeign(SettlerEntity e) {
        return isVillageNpc(e) || isMessenger(e) || isAlly(e) || isGuest(e);
    }

    public static @Nullable UUID villageIdOf(SettlerEntity e) {
        String raw = tagValue(e, TAG_NPC_PREFIX);
        if (raw == null) raw = tagValue(e, TAG_MESSENGER_PREFIX);
        if (raw == null) raw = tagValue(e, TAG_ALLY_PREFIX);
        if (raw == null) raw = tagValue(e, TAG_GUEST_PREFIX);
        if (raw == null) return null;
        int colon = raw.indexOf(':');
        if (colon >= 0) raw = raw.substring(0, colon);
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public static @Nullable UUID targetSettlementOf(SettlerEntity e) {
        String raw = tagValue(e, TAG_MESSENGER_PREFIX);
        if (raw == null) raw = tagValue(e, TAG_ALLY_PREFIX);
        if (raw == null) raw = tagValue(e, TAG_GUEST_PREFIX);
        if (raw == null) return null;
        int colon = raw.indexOf(':');
        if (colon < 0 || colon + 1 >= raw.length()) return null;
        try {
            return UUID.fromString(raw.substring(colon + 1));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public static @Nullable Component customRoleLabel(Identifier profId) {
        if (ELDER_PROF.equals(profId)) {
            return Component.translatable("profession.hearthholm.village_elder").withStyle(ChatFormatting.GOLD);
        }
        if (MESSENGER_PROF.equals(profId)) {
            return Component.translatable("profession.hearthholm.village_messenger").withStyle(ChatFormatting.AQUA);
        }
        return null;
    }

    public static boolean chunksEntitiesLoaded(ServerLevel level, VillageData v) {
        AABB box = v.worldBox().inflate(24);
        int minCx = ((int) Math.floor(box.minX)) >> 4;
        int maxCx = ((int) Math.floor(box.maxX)) >> 4;
        int minCz = ((int) Math.floor(box.minZ)) >> 4;
        int maxCz = ((int) Math.floor(box.maxZ)) >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (!level.areEntitiesLoaded(ChunkPos.pack(cx, cz))) return false;
            }
        }
        return true;
    }

    /** Spawns 7-8 village residents (1 per bed, including the elder at {@code meta.elder}) on first player approach. */
    public static void spawnResidents(ServerLevel level, VillageData v, NeighbourState state) {
        if (v.isResidentsSpawned() || v.isRuins()) return;
        Blueprint bp = BlueprintLibrary.village(v.kind.id());
        JsonObject meta = BlueprintLibrary.villageMeta(v.kind.id());
        if (bp == null || meta == null) return;

        JsonArray elderArr = meta.getAsJsonArray("elder");
        JsonArray resArr = meta.getAsJsonArray("residents");
        JsonArray bedsArr = meta.getAsJsonArray("beds");
        if (elderArr == null || resArr == null || resArr.isEmpty()) return;

        RandomSource rnd = RandomSource.create(level.getSeed() ^ v.id.getLeastSignificantBits());
        int total = bedsArr != null && !bedsArr.isEmpty() ? bedsArr.size() : Math.min(8, Math.max(7, resArr.size()));
        total -= Math.max(0, v.raid.unspawnedLosses);
        if (total <= 0) {
            v.setResidentsSpawned(true);
            becomeRuins(level, v, state);
            return;
        }
        String npcTag = TAG_NPC_PREFIX + v.id;

        // Spawn Elder
        BlockPos elderPos = worldPos(bp, v, elderArr);
        SettlerEntity elder = ModEntities.SETTLER.create(level, EntitySpawnReason.EVENT);
        if (elder != null) {
            elder.setup(SettlerProfile.random(rnd, false), null);
            elder.applyElderAppearance();
            elder.setCosmeticProfession(ELDER_PROF);
            elder.markArrived();
            elder.setPersistenceRequired();
            elder.addTag(npcTag);
            elder.addTag(TAG_ELDER);
            elder.snapTo(elderPos.getX() + 0.5, elderPos.getY(), elderPos.getZ() + 0.5, v.facing.toYRot(), 0f);
            level.addFreshEntity(elder);
            v.elderId = elder.getUUID();
            v.residentIds.add(elder.getUUID());
        }

        // Spawn Villagers
        Identifier[] skins = themedOutfits(v.kind);
        int extraNeed = Math.max(0, total - 1);
        for (int i = 0; i < extraNeed; i++) {
            JsonArray p = resArr.get(i % resArr.size()).getAsJsonArray();
            BlockPos pos = worldPos(bp, v, p);
            SettlerEntity villager = ModEntities.SETTLER.create(level, EntitySpawnReason.EVENT);
            if (villager == null) continue;
            villager.setup(SettlerProfile.random(rnd, false), null);
            villager.setCosmeticProfession(skins[i % skins.length]);
            villager.markArrived();
            villager.setPersistenceRequired();
            villager.addTag(npcTag);
            villager.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, rnd.nextFloat() * 360f, 0f);
            level.addFreshEntity(villager);
            v.residentIds.add(villager.getUUID());
        }

        v.setResidentsSpawned(true);
        state.setDirty();
    }

    public static void onNpcDied(ServerLevel level, SettlerEntity e) {
        UUID vid = villageIdOf(e);
        if (vid == null) return;
        NeighbourState state = NeighbourState.get(level.getServer());
        VillageData v = state.byId(vid);
        if (v == null || v.isRuins()) return;
        v.residentIds.remove(e.getUUID());
        if (e.getUUID().equals(v.elderId)) {
            v.elderId = findReplacementElder(level, v);
        }
        if (v.residentIds.isEmpty()) {
            becomeRuins(level, v, state);
        } else {
            state.setDirty();
        }
    }

    /** Removes {@code count} residents when a raid goes unanswered (preferring non-elder villagers first). */
    public static void loseResidents(ServerLevel level, VillageData v, int count, NeighbourState state) {
        if (v.isRuins() || count <= 0) return;
        if (!v.isResidentsSpawned()) {
            // G3 review: nobody has visited yet, so there are no NPC entities: count the loss instead of turning an
            // unvisited village (empty resident list) straight into ruins
            v.raid.unspawnedLosses += count;
            JsonObject meta = BlueprintLibrary.villageMeta(v.kind.id());
            JsonArray beds = meta == null ? null : meta.getAsJsonArray("beds");
            int total = beds != null && !beds.isEmpty() ? beds.size() : 7;
            if (v.raid.unspawnedLosses >= total) becomeRuins(level, v, state);
            else state.setDirty();
            return;
        }
        int removed = 0;
        List<UUID> snapshot = new ArrayList<>(v.residentIds);
        for (int pass = 0; pass < 2 && removed < count; pass++) {
            for (UUID uid : snapshot) {
                if (removed >= count) break;
                if (pass == 0 && uid.equals(v.elderId)) continue;
                if (!v.residentIds.remove(uid)) continue;
                if (level.getEntity(uid) instanceof SettlerEntity se) {
                    se.discard();
                }
                if (uid.equals(v.elderId)) v.elderId = null;
                removed++;
            }
        }
        if (v.elderId == null && !v.residentIds.isEmpty()) {
            v.elderId = findReplacementElder(level, v);
        }
        if (v.residentIds.isEmpty()) {
            becomeRuins(level, v, state);
        } else {
            state.setDirty();
        }
    }

    public static void becomeRuins(ServerLevel level, VillageData v, NeighbourState state) {
        if (v.isRuins()) return;
        v.setRuins(true);
        v.setRaidActive(false);
        v.setRaidSpawned(false);
        v.setRaidAccepted(false);
        v.allies.clear();
        v.residentIds.clear();
        v.elderId = null;
        v.extra.reqItemId = "";
        v.extra.reqCount = 0;
        v.raid.raiderIds.clear();
        VillageAid.clearWaypoints(level, v);
        state.setDirty();

        Component msg = Component.translatable("message.hearthholm.village_ruined", v.displayName()).withStyle(ChatFormatting.DARK_RED);
        Component ch = Component.translatable("chronicle.hearthholm.village_ruined", v.displayName());
        String vKey = "village.hearthholm.name." + Math.floorMod(v.nameIndex, 48);
        for (Settlement s : SettlementManager.get(level.getServer()).all()) {
            if (!s.dimension.equals(level.dimension())) continue;
            if (NeighbourState.horizDist(s.center, v.center) <= Balance.VILLAGE_NEIGHBOUR_RADIUS) {
                SettlementService.notify(level, s, msg);
                Memorials.recordEvent(level, s, ChronicleEntry.KIND_VILLAGE, ch, null, s.ownerName, vKey);
            }
        }
    }

    public static @Nullable BlockPos markerPos(Blueprint bp, VillageData v, JsonObject meta, String arrayKey, int index) {
        JsonArray arr = meta.getAsJsonArray(arrayKey);
        if (arr == null || arr.isEmpty()) return null;
        JsonArray p = arr.get(Math.floorMod(index, arr.size())).getAsJsonArray();
        return worldPos(bp, v, p);
    }

    public static BlockPos worldPos(Blueprint bp, VillageData v, JsonArray p) {
        return bp.toWorld(v.stake, v.facing, p.get(0).getAsInt(), p.get(1).getAsInt(), p.get(2).getAsInt());
    }

    static @Nullable UUID findReplacementElder(ServerLevel level, VillageData v) {
        if (v.residentIds.isEmpty()) return null;
        UUID next = v.residentIds.get(0);
        if (level.getEntity(next) instanceof SettlerEntity se) {
            se.setCosmeticProfession(ELDER_PROF);
            se.addTag(TAG_ELDER);
        }
        return next;
    }

    public static Identifier[] themedOutfits(VillageKind kind) {
        return switch (kind) {
            case FOREST -> new Identifier[]{Professions.LUMBERJACK.id(), Professions.CARPENTER.id(), Professions.FARMER.id()};
            case FISHING -> new Identifier[]{Professions.FISHER.id(), Professions.COOK.id(), Professions.FARMER.id()};
            case MINING -> new Identifier[]{Professions.MINER.id(), Professions.SMITH.id(), Professions.MASON.id()};
        };
    }

    public static @Nullable String tagValue(SettlerEntity e, String prefix) {
        for (String t : e.entityTags()) {
            if (t.startsWith(prefix)) return t.substring(prefix.length());
        }
        return null;
    }
}
