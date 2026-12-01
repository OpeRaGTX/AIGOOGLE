package io.github.operagtx.hearthholm.town;

import io.github.operagtx.hearthholm.block.MemorialStoneBlock;
import io.github.operagtx.hearthholm.block.MemorialStoneBlockEntity;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.Social;
import io.github.operagtx.hearthholm.threat.RaidState;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Town Hall Chronicle & Heroes' Cemetery service:
 * records historical village events and fallen residents, handles Memorial Stone placement and
 * dedication (3 most recent fallen), and grants/refreshes "For Fallen Comrades" morale for defenders.
 */
public final class Memorials {
    private Memorials() {}

    public static Component classifyCause(SettlerEntity victim, DamageSource source, @Nullable Settlement s) {
        boolean nearHome = s != null && victim.level().dimension().equals(s.dimension)
                && victim.blockPosition().distSqr(s.center) <= (long) (s.radius() + 32) * (s.radius() + 32);
        if (source.getEntity() instanceof LivingEntity attacker) {
            if (nearHome && s.raid.phase == RaidState.ACTIVE) {
                return Component.translatable("chronicle.hearthholm.cause.raid_mob", attacker.getType().getDescription());
            }
            return Component.translatable("chronicle.hearthholm.cause.mob", attacker.getType().getDescription());
        }
        if (source.is(DamageTypeTags.IS_FALL)) return Component.translatable("chronicle.hearthholm.cause.fall");
        if (source.is(DamageTypeTags.IS_FIRE)) return Component.translatable("chronicle.hearthholm.cause.fire");
        if (source.is(DamageTypeTags.IS_DROWNING)) return Component.translatable("chronicle.hearthholm.cause.drown");
        if (source.is(DamageTypeTags.IS_EXPLOSION)) return Component.translatable("chronicle.hearthholm.cause.explosion");
        if (source.is(DamageTypeTags.IS_PROJECTILE)) return Component.translatable("chronicle.hearthholm.cause.projectile");
        if (victim.inParty() || (s != null && !s.contains(victim.level().dimension(), victim.blockPosition()))) {
            return Component.translatable("chronicle.hearthholm.cause.expedition");
        }
        return Component.translatable("chronicle.hearthholm.cause.generic");
    }

    /** Records a deceased resident (at home, far outside borders, or in another dimension) in {@code s.fallen} and Chronicle. */
    public static void recordDeath(ServerLevel level, Settlement s, SettlerEntity victim, DamageSource source) {
        boolean defender = victim.isCombatant();
        long day = SettlementService.day(level.getServer().overworld()) + 1;
        int lvl = victim.level(victim.professionId());
        Component cause = classifyCause(victim, source, s);
        FallenHero hero = new FallenHero(victim.getUUID(), victim.profile(), victim.professionId(),
                lvl, defender, day, cause, null, false);
        s.fallen.removeIf(h -> h.id().equals(hero.id()));
        s.fallen.add(0, hero);

        Component text = Component.translatable(
                defender ? "chronicle.hearthholm.fallen_hero" : "chronicle.hearthholm.fallen_civilian",
                victim.profile().listName(), victim.profession().label(), lvl, cause);
        s.addChronicle(new ChronicleEntry(day, defender ? ChronicleEntry.KIND_FALLEN_HERO : ChronicleEntry.KIND_FALLEN,
                text, victim.getUUID(), victim.profile().listName().getString(), ""));
        SettlementService.notify(level, s, Component.translatable(
                defender ? "message.hearthholm.chronicle_fallen_hero" : "message.hearthholm.chronicle_fallen",
                victim.profile().listName()).withStyle(defender ? ChatFormatting.GOLD : ChatFormatting.GRAY));
        SettlementService.manager(level).setDirty();
        ServerLevel home = level.getServer().getLevel(s.dimension);
        if (home != null) syncAll(home);
    }

    public static void recordEvent(ServerLevel level, Settlement s, String kind, Component text, @Nullable UUID heroId) {
        recordEvent(level, s, kind, text, heroId, "", "");
    }

    public static void recordEvent(ServerLevel level, Settlement s, String kind, Component text, @Nullable UUID heroId,
                                   String subject, String detail) {
        s.addChronicle(new ChronicleEntry(SettlementService.day(level.getServer().overworld()) + 1, kind, text, heroId,
                subject == null ? "" : subject, detail == null ? "" : detail));
        SettlementService.manager(level).setDirty();
    }

    /** Wave N9: records a resident lost during an off-world expedition (no living entity present). */
    public static void recordExpeditionDeath(ServerLevel level, Settlement s, UUID id, SettlerProfile profile,
                                            Identifier profession, int levelVal, Component destTitle) {
        boolean defender = Professions.get(profession).isCombat();
        long day = SettlementService.day(level.getServer().overworld()) + 1;
        Component cause = Component.translatable("chronicle.hearthholm.cause.expedition_at", destTitle);
        FallenHero hero = new FallenHero(id, profile, profession, levelVal, defender, day, cause, null, false);
        s.fallen.removeIf(h -> h.id().equals(hero.id()));
        s.fallen.add(0, hero);

        Component text = Component.translatable(
                defender ? "chronicle.hearthholm.fallen_hero" : "chronicle.hearthholm.fallen_civilian",
                profile.listName(), Professions.get(profession).label(), levelVal, cause);
        s.addChronicle(new ChronicleEntry(day, defender ? ChronicleEntry.KIND_FALLEN_HERO : ChronicleEntry.KIND_FALLEN,
                text, id, profile.listName().getString(), destTitle.getString()));
        SettlementService.notify(level, s, Component.translatable(
                defender ? "message.hearthholm.chronicle_fallen_hero" : "message.hearthholm.chronicle_fallen",
                profile.listName()).withStyle(defender ? ChatFormatting.GOLD : ChatFormatting.GRAY));
        SettlementService.manager(level).setDirty();
        ServerLevel home = level.getServer().getLevel(s.dimension);
        if (home != null) syncAll(home);
    }

    public static List<FallenHero> recentFallen(Settlement s, int limit) {
        int n = Math.min(limit, s.fallen.size());
        return n <= 0 ? List.of() : List.copyOf(s.fallen.subList(0, n));
    }

    private static @Nullable Settlement resolveSettlementForStone(ServerLevel level, BlockPos pos,
                                                                  @Nullable ServerPlayer player,
                                                                  @Nullable MemorialStoneBlockEntity be) {
        if (be != null && be.settlementId() != null) {
            Settlement byId = SettlementService.manager(level).byId(be.settlementId());
            if (byId != null) return byId;
        }
        Settlement at = SettlementService.manager(level).at(level.dimension(), pos);
        if (at != null) return at;
        Settlement near = SettlementService.manager(level).near(level.dimension(), pos, 24);
        if (near != null && (player == null || SettlementService.canManage(player, near))) return near;
        return null;
    }

    public static void onStonePlaced(ServerLevel level, BlockPos pos, ServerPlayer player) {
        if (!(level.getBlockEntity(pos) instanceof MemorialStoneBlockEntity be)) return;
        Settlement s = resolveSettlementForStone(level, pos, player, null);
        if (s == null) {
            SettlementService.say(player, "memorial_outside");
            return;
        }
        BlockPos imm = pos.immutable();
        if (!s.memorials.contains(imm)) s.memorials.add(imm);
        be.setSettlementId(s.id);
        SettlementService.manager(level).setDirty();
        syncAll(level);
        openScreen(player, s, imm, be);
    }

    public static void onStoneInteract(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        if (!(level.getBlockEntity(pos) instanceof MemorialStoneBlockEntity be)) return;
        Settlement s = resolveSettlementForStone(level, pos, player, be);
        if (s == null) {
            SettlementService.say(player, "memorial_outside");
            return;
        }
        if (!SettlementService.canManage(player, s)) {
            SettlementService.say(player, "not_owner", s.ownerName);
            return;
        }
        BlockPos imm = pos.immutable();
        if (!s.memorials.contains(imm)) s.memorials.add(imm);
        if (!s.id.equals(be.settlementId())) be.setSettlementId(s.id);
        SettlementService.manager(level).setDirty();
        openScreen(player, s, imm, be);
    }

    private static void openScreen(ServerPlayer player, Settlement s, BlockPos pos, MemorialStoneBlockEntity be) {
        FallenHero current = be.heroId() != null ? s.fallenById(be.heroId()) : null;
        Views.Memorial view = new Views.Memorial(pos, current != null, current, recentFallen(s, 3), s.hasHeroMemorial());
        ServerPlayNetworking.send(player, new Payloads.OpenMemorial(view));
    }

    public static void dedicate(ServerPlayer player, BlockPos pos, UUID heroId) {
        ServerLevel level = player.level();
        if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 12 * 12) return;
        if (!(level.getBlockEntity(pos) instanceof MemorialStoneBlockEntity be)) return;
        Settlement s = resolveSettlementForStone(level, pos, player, be);
        if (s == null || !SettlementService.canManage(player, s)) return;

        FallenHero hero = s.fallenById(heroId);
        if (hero == null) return;
        if (pos.equals(hero.memorialPos()) && heroId.equals(be.heroId())) {
            openScreen(player, s, pos.immutable(), be);
            return;
        }

        // Clear any previous hero bound to THIS stone
        UUID prevHere = be.heroId();
        if (prevHere != null && !prevHere.equals(heroId)) {
            FallenHero oldHero = s.fallenById(prevHere);
            if (oldHero != null && pos.equals(oldHero.memorialPos())) {
                s.replaceFallen(oldHero.withMemorial(null, false));
            }
        }

        // If this hero already had another stone elsewhere, reset that previous stone cleanly
        BlockPos oldStonePos = hero.memorialPos();
        if (oldStonePos != null && !oldStonePos.equals(pos)) {
            if (level.isLoaded(oldStonePos)) {
                BlockState oldSt = level.getBlockState(oldStonePos);
                if (oldSt.getBlock() instanceof MemorialStoneBlock) {
                    level.setBlock(oldStonePos, oldSt.setValue(MemorialStoneBlock.DEDICATED, false).setValue(MemorialStoneBlock.HERO_KIND, 0), 3);
                }
                if (level.getBlockEntity(oldStonePos) instanceof MemorialStoneBlockEntity oldBe) {
                    oldBe.clearHero();
                }
            }
        }

        boolean awardRenown = !hero.renownAwarded();
        FallenHero updated = hero.withMemorial(pos.immutable(), true);
        s.replaceFallen(updated);
        if (awardRenown) s.addRenown(Balance.MEMORIAL_RENOWN);
        if (!s.memorials.contains(pos.immutable())) s.memorials.add(pos.immutable());

        be.setSettlementId(s.id);
        be.setHero(updated);

        BlockState cur = level.getBlockState(pos);
        if (cur.getBlock() instanceof MemorialStoneBlock) {
            level.setBlock(pos, cur.setValue(MemorialStoneBlock.DEDICATED, true)
                    .setValue(MemorialStoneBlock.HERO_KIND, updated.stoneKind()), 3);
        }

        recordEvent(level, s, ChronicleEntry.KIND_MEMORIAL,
                Component.translatable(updated.defender() ? "chronicle.hearthholm.memorial_dedicated_hero" : "chronicle.hearthholm.memorial_dedicated",
                        updated.profile().listName(), Professions.get(updated.profession()).label()),
                updated.id());

        level.playSound(null, pos, ModSounds.BELL, SoundSource.BLOCKS, 0.9f, 0.85f);
        Fx.sparks(level, pos.getX() + 0.5, pos.getY() + 1.25, pos.getZ() + 0.5, 18, 0.45);
        level.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5, pos.getY() + 1.18, pos.getZ() + 0.5, 6, 0.08, 0.06, 0.08, 0.01);

        refreshMorale(level, s);
        SettlementService.notify(level, s, Component.translatable(
                        updated.defender() ? "message.hearthholm.memorial_dedicated_hero" : "message.hearthholm.memorial_dedicated",
                        updated.profile().listName())
                .withStyle(updated.defender() ? ChatFormatting.GOLD : ChatFormatting.GREEN));
        SettlementService.manager(level).setDirty();
        syncAll(level);
        openScreen(player, s, pos.immutable(), be);
    }

    public static void onStoneRemoved(ServerLevel level, BlockPos pos, UUID settlementId) {
        Settlement s = SettlementService.manager(level).byId(settlementId);
        if (s == null) return;
        boolean changed = s.memorials.remove(pos);
        for (int i = 0; i < s.fallen.size(); i++) {
            FallenHero h = s.fallen.get(i);
            if (pos.equals(h.memorialPos())) {
                s.fallen.set(i, h.withMemorial(null, false));
                changed = true;
            }
        }
        if (changed) {
            refreshMorale(level, s);
            SettlementService.manager(level).setDirty();
            syncAll(level);
        }
    }

    /** Recomputes morale thoughts and combat stats for all loaded settlers of {@code s}. */
    public static void refreshMorale(ServerLevel level, Settlement s) {
        s.memorials.removeIf(p -> level.isLoaded(p) && !(level.getBlockState(p).getBlock() instanceof MemorialStoneBlock));
        for (int i = 0; i < s.fallen.size(); i++) {
            FallenHero h = s.fallen.get(i);
            BlockPos mp = h.memorialPos();
            if (mp != null && level.isLoaded(mp)
                    && (!(level.getBlockState(mp).getBlock() instanceof MemorialStoneBlock)
                    || !level.getBlockState(mp).getValue(MemorialStoneBlock.DEDICATED))) {
                s.fallen.set(i, h.withMemorial(null, false));
            }
        }
        boolean active = s.hasHeroMemorial();
        for (ResidentRecord r : s.residents) {
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e) || !e.isAlive()) continue;
            if (e.isCombatant()) {
                if (active) e.addThought("for_the_fallen", Balance.MOOD_FOR_THE_FALLEN, 2400);
                else e.removeThought("for_the_fallen");
            } else {
                e.removeThought("for_the_fallen");
            }
            e.refreshCombatStats();
            e.updateMood(true);
            e.syncRecord();
        }
    }

    /** Once-per-second upkeep called from {@link SettlementEvents}. */
    public static void tickSettlement(ServerLevel level, Settlement s) {
        long now = level.getGameTime();
        boolean active = s.hasHeroMemorial();
        if (active) {
            for (ResidentRecord r : s.residents) {
                if (level.getEntity(r.uuid) instanceof SettlerEntity e && e.isAlive() && e.isCombatant()) {
                    e.addThought("for_the_fallen", Balance.MOOD_FOR_THE_FALLEN, 2400);
                    if (e.isOnDuty() && !e.isSleeping() && !e.hasBubble() && e.getRandom().nextInt(90) == 0) {
                        Social.say(e, "for_the_fallen", 3);
                    }
                }
            }
        }
        boolean respectTick = (now / 20) % 5 == 0;
        for (BlockPos p : s.memorials) {
            if (!level.isLoaded(p)) continue;
            BlockState st = level.getBlockState(p);
            if (!(st.getBlock() instanceof MemorialStoneBlock) || !st.getValue(MemorialStoneBlock.DEDICATED)) continue;
            level.sendParticles(ParticleTypes.FLAME, p.getX() + 0.5, p.getY() + 1.19, p.getZ() + 0.5, 1, 0.02, 0.02, 0.02, 0.002);
            if (st.getValue(MemorialStoneBlock.HERO_KIND) == 1 && level.getRandom().nextInt(3) == 0) {
                Fx.sparks(level, p.getX() + 0.5, p.getY() + 1.22, p.getZ() + 0.5, 1, 0.16);
            }
            if (respectTick) {
                for (ResidentRecord r : s.residents) {
                    if (level.getEntity(r.uuid) instanceof SettlerEntity e && e.isAlive() && !e.isSleeping()
                            && e.blockPosition().distSqr(p) <= 64) {
                        e.addThought("memorial_respect", Balance.MOOD_MEMORIAL_RESPECT, 6000);
                    }
                }
            }
        }

        // Occasional irregular memorial visits (roughly every 1..4 days at random moments)
        if (s.dedicatedMemorialCount() > 0) {
            if (s.nextMemorialVisitTick <= 0L) {
                s.nextMemorialVisitTick = now + 6000L + level.getRandom().nextInt(30000);
                SettlementService.manager(level).setDirty();
            } else if (now >= s.nextMemorialVisitTick) {
                if (s.alarm || s.raid.phase == RaidState.ACTIVE || s.rift.open() || Festival.active(level, s)) {
                    s.nextMemorialVisitTick = now + 600L + level.getRandom().nextInt(1200);
                } else if (!triggerRandomVisit(level, s)) {
                    s.nextMemorialVisitTick = now + 600L + level.getRandom().nextInt(1200);
                }
            }
        }
    }

    /** Irregular delay (~0.83 to 4.0 Minecraft days) so memorial visits feel natural and unscheduled. */
    public static long nextVisitDelay(RandomSource rand) {
        long min = Math.max(12000L, Balance.MEMORIAL_VISIT_MIN_DAYS * 24000L - 4000L);
        long max = Math.max(min + 12000L, Balance.MEMORIAL_VISIT_MAX_DAYS * 24000L);
        return min + rand.nextInt((int) (max - min + 1));
    }

    /** Finds a walkable standing spot within 1.4..3.0 blocks of {@code stonePos}, preferring the front side. */
    public static @Nullable BlockPos pickVisitSpot(ServerLevel level, BlockPos stonePos) {
        BlockState stoneState = level.getBlockState(stonePos);
        Direction front = stoneState.hasProperty(MemorialStoneBlock.FACING)
                ? stoneState.getValue(MemorialStoneBlock.FACING)
                : Direction.SOUTH;
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (int dy = -1; dy <= 1; dy++) {
            int y = stonePos.getY() + dy;
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    int horiz = dx * dx + dz * dz;
                    if (horiz < 2 || horiz > 8) continue;
                    BlockPos p = new BlockPos(stonePos.getX() + dx, y, stonePos.getZ() + dz);
                    if (!level.isLoaded(p)) continue;
                    if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty()) continue;
                    if (!level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) continue;
                    if (!level.getFluidState(p).isEmpty() || !level.getFluidState(p.above()).isEmpty()) continue;
                    BlockPos below = p.below();
                    if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) continue;

                    double dist = Math.sqrt(horiz);
                    int dot = dx * front.getStepX() + dz * front.getStepZ();
                    double frontPenalty = dot > 0 ? 0.0 : (dot == 0 ? 1.5 : 3.2);
                    double outerPenalty = horiz > 5 ? 4.0 : 0.0;
                    double score = Math.abs(dist - 2.0) + Math.abs(dy) * 3.0 + frontPenalty + outerPenalty + level.getRandom().nextDouble() * 0.4;
                    if (score < bestScore) {
                        bestScore = score;
                        best = p.immutable();
                    }
                }
            }
        }
        return best;
    }

    public static boolean canVisitMemorial(SettlerEntity e, BlockPos stonePos) {
        if (!e.isAlive() || !e.hasArrived() || e.isLeaving() || e.isSleeping() || e.inParty()
                || e.getTarget() != null || e.isRetreating() || e.hasMemorialVisit()
                || e.chatPartnerId() != null || e.questPlayerTarget() != null || e.isCavalryMounted()) {
            return false;
        }
        String act = e.brain().currentActivity();
        if (!act.equals("WorkActivity") && !act.equals("IdleActivity") && !act.equals("none")) return false;
        long dx = e.blockPosition().getX() - stonePos.getX();
        long dz = e.blockPosition().getZ() - stonePos.getZ();
        return dx * dx + dz * dz <= 80L * 80L && Math.abs(e.blockPosition().getY() - stonePos.getY()) <= 14;
    }

    /** Sends {@code visitor} to walk over and honor the dedicated Memorial Stone at {@code stonePos}. */
    public static boolean startVisit(ServerLevel level, Settlement s, SettlerEntity visitor, BlockPos stonePos) {
        if (!level.isLoaded(stonePos)) return false;
        BlockState bs = level.getBlockState(stonePos);
        if (!(bs.getBlock() instanceof MemorialStoneBlock) || !bs.getValue(MemorialStoneBlock.DEDICATED)) return false;
        FallenHero matched = null;
        for (FallenHero h : s.fallen) {
            if (stonePos.equals(h.memorialPos())) { matched = h; break; }
        }
        Component heroName;
        boolean defender;
        if (matched != null) {
            heroName = matched.profile().name();
            defender = matched.defender();
        } else if (level.getBlockEntity(stonePos) instanceof MemorialStoneBlockEntity be && be.heroId() != null) {
            heroName = be.heroName();
            defender = be.defender();
        } else {
            return false;
        }
        visitor.beginMemorialVisit(stonePos.immutable(), heroName, defender, level.getGameTime() + 1200L);
        s.lastMemorialVisitor = visitor.getUUID();
        return true;
    }

    /** Picks a random dedicated monument and an available living resident to pay respects. */
    public static boolean triggerRandomVisit(ServerLevel level, Settlement s) {
        List<FallenHero> stones = new ArrayList<>();
        for (FallenHero h : s.fallen) {
            BlockPos mp = h.memorialPos();
            if (mp == null || !level.isLoaded(mp)) continue;
            BlockState bs = level.getBlockState(mp);
            if (bs.getBlock() instanceof MemorialStoneBlock && bs.getValue(MemorialStoneBlock.DEDICATED)) {
                stones.add(h);
            }
        }
        if (stones.isEmpty()) return false;
        Collections.shuffle(stones, new java.util.Random(level.getRandom().nextLong()));

        for (FallenHero chosen : stones) {
            BlockPos stonePos = chosen.memorialPos();
            List<SettlerEntity> pool = new ArrayList<>();
            for (ResidentRecord r : s.residents) {
                if (level.getEntity(r.uuid) instanceof SettlerEntity e && canVisitMemorial(e, stonePos)) {
                    pool.add(e);
                }
            }
            if (pool.isEmpty()) continue;

            List<SettlerEntity> candidates = new ArrayList<>(pool.size());
            for (SettlerEntity e : pool) {
                if (pool.size() > 1 && e.getUUID().equals(s.lastMemorialVisitor)) continue;
                candidates.add(e);
            }
            if (candidates.isEmpty()) candidates.addAll(pool);

            int totalWeight = 0;
            int[] weights = new int[candidates.size()];
            for (int i = 0; i < candidates.size(); i++) {
                SettlerEntity e = candidates.get(i);
                int w = (e.affinity(chosen.id()) > 0 || (chosen.defender() && e.isCombatant())) ? 2 : 1;
                weights[i] = w;
                totalWeight += w;
            }
            int pick = level.getRandom().nextInt(totalWeight);
            SettlerEntity chosenVisitor = candidates.getFirst();
            for (int i = 0; i < candidates.size(); i++) {
                pick -= weights[i];
                if (pick < 0) { chosenVisitor = candidates.get(i); break; }
            }
            if (startVisit(level, s, chosenVisitor, stonePos)) {
                s.nextMemorialVisitTick = level.getGameTime() + nextVisitDelay(level.getRandom());
                SettlementService.manager(level).setDirty();
                return true;
            }
        }
        return false;
    }

    private static Payloads.MemorialsSync buildSyncPacket(ServerLevel level) {
        List<Payloads.MemorialMarker> markers = new ArrayList<>();
        for (Settlement s : SettlementService.manager(level).all()) {
            if (!s.dimension.equals(level.dimension())) continue;
            for (BlockPos p : s.memorials) {
                FallenHero matched = null;
                for (FallenHero h : s.fallen) {
                    if (p.equals(h.memorialPos())) { matched = h; break; }
                }
                if (matched != null) {
                    markers.add(new Payloads.MemorialMarker(p, true, matched.defender(), matched.stoneKind(),
                            matched.profile().listName(), matched.profession(), matched.level(), matched.day()));
                } else {
                    markers.add(new Payloads.MemorialMarker(p, false, false, 0,
                            Component.empty(), Professions.UNEMPLOYED_ID, 1, 1L));
                }
            }
        }
        return new Payloads.MemorialsSync(markers);
    }

    public static void syncAll(ServerLevel level) {
        Payloads.MemorialsSync pkt = buildSyncPacket(level);
        for (ServerPlayer sp : level.players()) {
            ServerPlayNetworking.send(sp, pkt);
        }
    }

    public static void syncPlayer(ServerPlayer player) {
        ServerPlayNetworking.send(player, buildSyncPacket(player.level()));
    }
}
