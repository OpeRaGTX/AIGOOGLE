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
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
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
        if (source.getEntity() instanceof LivingEntity attacker) {
            if (s != null && s.raid.phase == RaidState.ACTIVE) {
                return Component.translatable("chronicle.hearthholm.cause.raid_mob", attacker.getType().getDescription());
            }
            return Component.translatable("chronicle.hearthholm.cause.mob", attacker.getType().getDescription());
        }
        if (source.is(DamageTypeTags.IS_FALL)) return Component.translatable("chronicle.hearthholm.cause.fall");
        if (source.is(DamageTypeTags.IS_FIRE)) return Component.translatable("chronicle.hearthholm.cause.fire");
        if (source.is(DamageTypeTags.IS_DROWNING)) return Component.translatable("chronicle.hearthholm.cause.drown");
        if (source.is(DamageTypeTags.IS_EXPLOSION)) return Component.translatable("chronicle.hearthholm.cause.explosion");
        if (source.is(DamageTypeTags.IS_PROJECTILE)) return Component.translatable("chronicle.hearthholm.cause.projectile");
        return Component.translatable("chronicle.hearthholm.cause.generic");
    }

    /** Records a deceased resident in both {@code s.fallen} and the Town Hall Chronicle. */
    public static void recordDeath(ServerLevel level, Settlement s, SettlerEntity victim, DamageSource source) {
        boolean defender = victim.isCombatant();
        long day = SettlementService.day(level) + 1;
        int lvl = victim.level(victim.professionId());
        Component cause = classifyCause(victim, source, s);
        FallenHero hero = new FallenHero(victim.getUUID(), victim.profile(), victim.professionId(),
                lvl, defender, day, cause, null, false);
        s.fallen.removeIf(h -> h.id().equals(hero.id()));
        s.fallen.add(0, hero);

        Component text = Component.translatable(
                defender ? "chronicle.hearthholm.fallen_hero" : "chronicle.hearthholm.fallen_civilian",
                victim.profile().listName(), victim.profession().label(), lvl, cause);
        s.addChronicle(new ChronicleEntry(day, defender ? ChronicleEntry.KIND_FALLEN_HERO : ChronicleEntry.KIND_FALLEN, text, victim.getUUID()));
        SettlementService.notify(level, s, Component.translatable(
                defender ? "message.hearthholm.chronicle_fallen_hero" : "message.hearthholm.chronicle_fallen",
                victim.profile().listName()).withStyle(defender ? ChatFormatting.GOLD : ChatFormatting.GRAY));
        SettlementService.manager(level).setDirty();
    }

    public static void recordEvent(ServerLevel level, Settlement s, String kind, Component text, @Nullable UUID heroId) {
        s.addChronicle(new ChronicleEntry(SettlementService.day(level) + 1, kind, text, heroId));
        SettlementService.manager(level).setDirty();
    }

    public static List<FallenHero> recentFallen(Settlement s, int limit) {
        int n = Math.min(limit, s.fallen.size());
        return n <= 0 ? List.of() : List.copyOf(s.fallen.subList(0, n));
    }

    public static void onStonePlaced(ServerLevel level, BlockPos pos, ServerPlayer player) {
        Settlement s = SettlementService.manager(level).at(level.dimension(), pos);
        if (s == null) {
            SettlementService.say(player, "memorial_outside");
            return;
        }
        if (!(level.getBlockEntity(pos) instanceof MemorialStoneBlockEntity be)) return;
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
        Settlement s = be.settlementId() != null ? SettlementService.manager(level).byId(be.settlementId()) : null;
        if (s == null) s = SettlementService.manager(level).at(level.dimension(), pos);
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
        Settlement s = be.settlementId() != null ? SettlementService.manager(level).byId(be.settlementId()) : null;
        if (s == null) s = SettlementService.manager(level).at(level.dimension(), pos);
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
