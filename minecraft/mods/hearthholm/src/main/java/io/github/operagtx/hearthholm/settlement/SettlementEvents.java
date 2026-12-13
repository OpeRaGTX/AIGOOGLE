package io.github.operagtx.hearthholm.settlement;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.mixin.MobAccessor;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.social.Social;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.entity.monster.illager.AbstractIllager;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.zombie.Zombie;

/** Periodic settlement upkeep and making hostile mobs see settlers as prey. */
public final class SettlementEvents {
    private SettlementEvents() {}

    public static void init() {
        io.github.operagtx.hearthholm.platform.HhEvents.SERVER_TICK_END.register(SettlementEvents::tick);
        io.github.operagtx.hearthholm.platform.HhEvents.SERVER_STOPPED.register(server -> {
            io.github.operagtx.hearthholm.entity.ai.jobs.MinerTickets.clear();   // wave N3
            io.github.operagtx.hearthholm.town.BuildingBonuses.clear();   // wave N5
            io.github.operagtx.hearthholm.world.Seasons.reset();
            Dormancy.reset();
            io.github.operagtx.hearthholm.social.Families.reset();
            io.github.operagtx.hearthholm.quest.StoryChain.reset();   // wave N6
            io.github.operagtx.hearthholm.item.shard.ShardToolAbilities.reset();
            io.github.operagtx.hearthholm.item.shard.ShardArmorAbilities.reset();
            io.github.operagtx.hearthholm.item.shard.ShardSettlerAbilities.reset();
            io.github.operagtx.hearthholm.item.samurai.SamuraiBlade.reset();
            io.github.operagtx.hearthholm.combat.DualWield.reset();   // W2
            io.github.operagtx.hearthholm.combat.BladeArts.reset();   // W3
            io.github.operagtx.hearthholm.combat.ShadowArts.reset();   // W8
            io.github.operagtx.hearthholm.entity.vehicle.Bolts.reset();
            Quarters.reset();   // W4
            io.github.operagtx.hearthholm.world.fort.FortManager.reset();
            io.github.operagtx.hearthholm.world.village.VillageManager.reset();
            io.github.operagtx.hearthholm.entity.ai.spare.SpareTime.reset();
            io.github.operagtx.hearthholm.combat.Traps.reset();   // R6
            io.github.operagtx.hearthholm.town.bard.BardPerformance.reset();
            io.github.operagtx.hearthholm.town.theatre.TheatreShow.reset();   // wave B2
            io.github.operagtx.hearthholm.town.council.Council.reset();   // wave S1
            io.github.operagtx.hearthholm.town.bard.Songbook.reset();
            io.github.operagtx.hearthholm.entity.ai.activity.GazetteReadActivity.reset();
            io.github.operagtx.hearthholm.town.cosy.Cosy.reset();   // wave U1
            TerritoryMask.reset();
            io.github.operagtx.hearthholm.town.Treasury.reset();
            io.github.operagtx.hearthholm.town.road.Roads.reset();
            io.github.operagtx.hearthholm.world.village.VillageFeasts.reset();
            io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.reset();
            io.github.operagtx.hearthholm.entity.ai.navigation.RouteCache.reset();   // wave NAV1
        });
        // wave K1: every mod recipe is in the recipe book from the first login
        io.github.operagtx.hearthholm.platform.HhEvents.PLAYER_JOIN.register(sp -> {
            unlockRecipes(sp);
            TownMusic.forget(sp.getUUID());   // VIS5: resend the music mood after a rejoin
            ServerLevel sl = (ServerLevel) sp.level();
            Settlement s = SettlementService.manager(sl).at(sl.dimension(), sp.blockPosition());
            if (s != null) {
                SettlementService.syncChestRoles(sl, s);
                SettlementService.syncBuildQueue(sl, s);
            }
            io.github.operagtx.hearthholm.town.Memorials.syncPlayer(sp);
            io.github.operagtx.hearthholm.world.Seasons.syncPlayer(sp);
            io.github.operagtx.hearthholm.world.Seasons.announceJoin(sp);   // wave N7.5: action bar "Season: Winter, day 3 of 7"

            // Sync or clear active quest waypoints
            boolean wolfAmbush = false;
            for (Settlement set : SettlementService.manager(sl).all()) {
                if (set.isQuestActive(io.github.operagtx.hearthholm.quest.StoryQuests.WOLF_MADNESS_ID)
                        && "ambush".equals(set.quests.get("wolf_madness:phase"))) {
                    BlockPos p = io.github.operagtx.hearthholm.quest.WolfMadnessQuest.getAmbushPos(set);
                    if (p != null) {
                        io.github.operagtx.hearthholm.network.Net.send(sp, new Payloads.QuestWaypointSync(
                                io.github.operagtx.hearthholm.quest.StoryQuests.WOLF_MADNESS_ID, p.above(5),
                                net.minecraft.network.chat.Component.translatableWithFallback("quest.hearthholm.wolf_madness.title", "Волчье безумие")
                        ));
                        wolfAmbush = true;
                        break;
                    }
                }
            }
            if (!wolfAmbush) {
                io.github.operagtx.hearthholm.network.Net.send(sp, new Payloads.QuestWaypointSync(
                        io.github.operagtx.hearthholm.quest.StoryQuests.WOLF_MADNESS_ID, null, net.minecraft.network.chat.Component.empty()
                ));
            }
            io.github.operagtx.hearthholm.world.village.VillageManager.syncJoinWaypoint(sp);
            io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.onPlayerJoin(sp);
            io.github.operagtx.hearthholm.town.war.War.onPlayerJoin(sp);   // WAR1: armies on the way to your town
        });
        // Wave V1: per-settlement guest permissions (checked before interaction / breaking)
        io.github.operagtx.hearthholm.platform.HhEvents.USE_BLOCK.register(
                io.github.operagtx.hearthholm.town.diplomacy.GuestRights::onUseBlock);
        io.github.operagtx.hearthholm.platform.HhEvents.ATTACK_ENTITY.register(
                io.github.operagtx.hearthholm.town.diplomacy.GuestRights::onAttackEntity);
        io.github.operagtx.hearthholm.platform.HhEvents.USE_ENTITY.register(
                io.github.operagtx.hearthholm.town.diplomacy.GuestRights::onUseEntity);
        // Wave U1: family pets - info on right-click, residents never hurt them, the family grieves a lost pet
        io.github.operagtx.hearthholm.platform.HhEvents.USE_ENTITY.register(io.github.operagtx.hearthholm.town.cosy.Pets::onUseEntity);
        io.github.operagtx.hearthholm.platform.HhEvents.ALLOW_DEATH.register(io.github.operagtx.hearthholm.skills.PerkHooks::allowDeath);
        io.github.operagtx.hearthholm.platform.HhEvents.ALLOW_DEATH.register(io.github.operagtx.hearthholm.town.infirmary.Infirmary::allowDeath);   // INF1: after the perks
        io.github.operagtx.hearthholm.town.infirmary.Infirmary.init();
        io.github.operagtx.hearthholm.platform.HhEvents.ALLOW_DAMAGE.register(Dormancy::allowDamage);   // a sleeping town takes no damage
        io.github.operagtx.hearthholm.platform.HhEvents.ALLOW_DAMAGE.register(io.github.operagtx.hearthholm.town.cosy.Pets::allowDamage);
        io.github.operagtx.hearthholm.platform.HhEvents.AFTER_DEATH.register(io.github.operagtx.hearthholm.town.cosy.Pets::onDeath);
        // Shift+Right-click with empty hand on container to configure chest role
        io.github.operagtx.hearthholm.platform.HhEvents.USE_BLOCK.register((player, level, hand, hitResult) -> {
            if (hand != net.minecraft.world.InteractionHand.MAIN_HAND || level.isClientSide()) return net.minecraft.world.InteractionResult.PASS;
            if (player.isCrouching() && player.getItemInHand(hand).isEmpty()) {
                BlockPos pos = hitResult.getBlockPos();
                if (level.getBlockEntity(pos) instanceof net.minecraft.world.Container && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                    Settlement s = SettlementService.manager((ServerLevel) level).at(level.dimension(), pos);
                    if (s != null) {
                        String role = s.chestRole(pos);
                        io.github.operagtx.hearthholm.network.Net.send(sp, new io.github.operagtx.hearthholm.network.Payloads.OpenChestRole(pos, role));
                        return net.minecraft.world.InteractionResult.SUCCESS;
                    }
                }
            }
            return net.minecraft.world.InteractionResult.PASS;
        });
        // wave F1: touching the festival bell of the Midsummer race (the vanilla bell still rings)
        io.github.operagtx.hearthholm.platform.HhEvents.USE_BLOCK.register((player, level, hand, hitResult) -> {
            if (hand == net.minecraft.world.InteractionHand.MAIN_HAND && !level.isClientSide() && level instanceof ServerLevel sl
                    && player instanceof net.minecraft.server.level.ServerPlayer sp && sl.getBlockState(hitResult.getBlockPos()).is(net.minecraft.world.level.block.Blocks.BELL)) {
                io.github.operagtx.hearthholm.town.Festivals.onBellTouched(sl, sp, hitResult.getBlockPos());
            }
            return net.minecraft.world.InteractionResult.PASS;
        });
        // wave N2: the rift core is closed by sword hits (a pickaxe only scratches it, mining it is impossible in survival)
        io.github.operagtx.hearthholm.platform.HhEvents.ATTACK_BLOCK.register((player, level, hand, pos, direction) -> {
            if (level.isClientSide() || hand != net.minecraft.world.InteractionHand.MAIN_HAND || player.isSpectator() || !(level instanceof ServerLevel sl)
                    || !(sl.getBlockState(pos).getBlock() instanceof io.github.operagtx.hearthholm.block.RiftCoreBlock)) return net.minecraft.world.InteractionResult.PASS;
            if (player.isCreative() && !player.getMainHandItem().is(net.minecraft.tags.ItemTags.SWORDS)) return net.minecraft.world.InteractionResult.PASS;   // creative insta-break keeps closing it through playerWillDestroy
            if (io.github.operagtx.hearthholm.threat.Threats.hitRiftCore(sl, player, pos)
                    || io.github.operagtx.hearthholm.world.fort.FortGarrison.hitFortRift(sl, player, pos)) {
                return net.minecraft.world.InteractionResult.SUCCESS;
            }
            return net.minecraft.world.InteractionResult.PASS;
        });
        // Clear chest role when chest block is broken; track player-broken blocks inside finished blueprints (P1)
        io.github.operagtx.hearthholm.platform.HhEvents.BREAK_AFTER.register((level, player, pos, state, be) -> {
            if (!(level instanceof ServerLevel sl)) return;
            if (player != null) io.github.operagtx.hearthholm.entity.ai.spare.RepairBuildings.onPlayerBreak(sl, pos);
            if (be instanceof net.minecraft.world.Container) {
                Settlement s = SettlementService.manager(sl).at(sl.dimension(), pos);
                if (s != null && s.chestRoles.containsKey(pos)) {
                    s.chestRoles.remove(pos);
                    SettlementService.manager(sl).setDirty();
                    SettlementService.syncChestRoles(sl, s);
                }
            }
        });
        // wave K1: only the founder breaks the town hall; wave V1: guest build right check inside settlements
        io.github.operagtx.hearthholm.platform.HhEvents.BREAK_BEFORE.register((level, player, pos, state, be) -> {
            if (!io.github.operagtx.hearthholm.town.diplomacy.GuestRights.onBreakBlock(level, player, pos)) return false;
            if (!(state.getBlock() instanceof io.github.operagtx.hearthholm.block.TownHallDeskBlock) || !(level instanceof ServerLevel sl)
                    || !(player instanceof net.minecraft.server.level.ServerPlayer sp)) return true;
            Settlement st = SettlementService.deskSettlement(sl, pos);
            if (st == null || SettlementService.isFounder(sp, st) || sp.isCreative()) return true;
            SettlementService.say(sp, "hall_founder_only", st.ownerName);
            return false;
        });
        io.github.operagtx.hearthholm.platform.HhEvents.ENTITY_UNLOAD.register((entity, level) -> {
            // wave G: a party member whose chunk unloads leaves its last position on the roster
            if (entity instanceof SettlerEntity se && se.partyOwner() != null && se.getRemovalReason() != null && se.getRemovalReason().shouldSave())
                io.github.operagtx.hearthholm.party.Party.remember(se);
        });
        io.github.operagtx.hearthholm.platform.HhEvents.ENTITY_LOAD.register((entity, level) -> {
            io.github.operagtx.hearthholm.quest.StoryChain.onEntityLoad(entity);   // wave N6: lair leftovers vanish
            io.github.operagtx.hearthholm.world.village.VillageAid.onEntityLoad(entity, level);   // wave G3: stale village raiders vanish
            io.github.operagtx.hearthholm.town.diplomacy.Aid.onEntityLoad(entity, level);
            io.github.operagtx.hearthholm.town.diplomacy.NeighbourFeasts.onEntityLoad(entity, level);
            io.github.operagtx.hearthholm.town.cosy.Pets.onEntityLoad(entity, level);   // wave U1
            if (entity instanceof Zombie || entity instanceof AbstractSkeleton || entity instanceof Spider || entity instanceof AbstractIllager) {
                Mob mob = (Mob) entity;
                ((MobAccessor) mob).hearthholm$targetSelector().addGoal(3, new NearestAttackableTargetGoal<>(
                        mob, SettlerEntity.class, 10, true, false,
                        (e, lvl) -> io.github.operagtx.hearthholm.combat.CombatTargeting.canTargetSettler(mob, e)));
            }
        });
    }

    /** Wave K1: awards all recipes of this mod (not only the ones found through advancements). */
    public static int unlockRecipes(net.minecraft.server.level.ServerPlayer player) {
        java.util.List<net.minecraft.world.item.crafting.RecipeHolder<?>> mine = new java.util.ArrayList<>();
        for (net.minecraft.world.item.crafting.RecipeHolder<?> h : player.level().getServer().getRecipeManager().getRecipes())
            if (h.id().identifier().getNamespace().equals(io.github.operagtx.hearthholm.Hearthholm.MOD_ID)) mine.add(h);
        return player.awardRecipes(mine);
    }

    private static void tick(MinecraftServer server) {
        io.github.operagtx.hearthholm.party.Party.tick(server);
        io.github.operagtx.hearthholm.quest.WolfMadnessQuest.tick(server);
        Quarters.tick(server);   // wave W4: glowing quarter borders while a stake is in hand
        io.github.operagtx.hearthholm.town.war.War.tick(server);   // WAR1
        if (server.getTickCount() % 20 != 0) return;
        Land.refresh(SettlementManager.get(server));   // wave W4: automatic lands (first tick, tier growth, new neighbours)
        Dormancy.tick(server);   // towns whose managers are all offline sleep (before any other town system)
        io.github.operagtx.hearthholm.quest.StoryChain.tick(server);   // wave N6
        io.github.operagtx.hearthholm.entity.ai.jobs.MinerTickets.sweep(server);   // wave N3
        io.github.operagtx.hearthholm.world.Seasons.tickServer(server);   // wave N7
        TownMusic.tick(server);   // wave VIS5
        io.github.operagtx.hearthholm.threat.Threats.serverTick(server);
        io.github.operagtx.hearthholm.world.fort.FortManager.tick(server);
        io.github.operagtx.hearthholm.world.village.VillageManager.tick(server);
        io.github.operagtx.hearthholm.town.road.Roads.tickServer(server);
        io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.tickServer(server);
        SettlementManager m = SettlementManager.get(server);
        for (Settlement s : m.all()) {
            ServerLevel level = server.getLevel(s.dimension);
            if (level == null || !level.isLoaded(s.center) || Dormancy.asleep(s)) continue;
            io.github.operagtx.hearthholm.town.GreatWorks.tick(level, s);   // wave G4
            io.github.operagtx.hearthholm.town.Provisions.tick(level, s);   // wave W5: the double shift ends on an empty warehouse
            io.github.operagtx.hearthholm.town.Feasts.tickFamine(level, s);   // wave W6: a starving town is news for its neighbours
            io.github.operagtx.hearthholm.town.port.Harbor.tick(level, s);   // wave T4
            if (level.getGameTime() - s.lastScan >= 600) {
                for (Component c : s.rescan(level)) SettlementService.notify(level, s, c);
                m.setDirty();
            }
            int tierNow = s.tier().index() + 1, tierSeen = s.stats.getOrDefault("tier_seen", 0);
            if (tierSeen != tierNow) {
                s.stats.put("tier_seen", tierNow);
                m.setDirty();
                if (tierSeen > 0 && tierNow > tierSeen) {
                    io.github.operagtx.hearthholm.town.Fx.levelUp(level, s.center, true);
                    io.github.operagtx.hearthholm.town.Memorials.recordEvent(level, s, ChronicleEntry.KIND_TIER,
                            Component.translatable("chronicle.hearthholm.tier_up", s.tier().label()), null,
                            s.ownerName, "tier.hearthholm." + s.tier().key());
                    SettlementService.notify(level, s, net.minecraft.network.chat.Component.translatable("message.hearthholm.tier_up", s.tier().label()).withStyle(net.minecraft.ChatFormatting.GOLD));
                    SettlementService.notify(level, s, TierGoals.nextGoalLine(s).copy().withStyle(net.minecraft.ChatFormatting.YELLOW));   // wave N1: what to aim for next
                    io.github.operagtx.hearthholm.quest.StoryChain.onTierChanged(level, s, tierNow - 1);   // wave N6
                }
            }
            SettlementService.tickDeskGrace(level, s);
            io.github.operagtx.hearthholm.world.Seasons.tickSettlement(level, s);   // wave N7
            io.github.operagtx.hearthholm.town.Festivals.tick(level, s);   // wave F1: seasonal festival day
            Festival.tick(level, s);
            io.github.operagtx.hearthholm.town.Caravan.tick(level, s);
            io.github.operagtx.hearthholm.town.TavernMasters.tick(level, s);
            io.github.operagtx.hearthholm.town.gazette.GazetteService.tick(level, s);
            io.github.operagtx.hearthholm.town.theatre.TheatreShow.tick(level, s);   // wave B2: the evening play
            io.github.operagtx.hearthholm.town.council.Council.tick(level, s);       // wave S1: the town council
            io.github.operagtx.hearthholm.threat.Threats.tick(level, s);
            Social.tickSettlement(level, s);
            io.github.operagtx.hearthholm.social.Families.tickSettlement(level, s);
            io.github.operagtx.hearthholm.social.PersonalRequests.tickSettlement(level, s);
            io.github.operagtx.hearthholm.town.Memorials.tickSettlement(level, s);
            io.github.operagtx.hearthholm.town.BuildingBonuses.tickSettlement(level, s);   // wave N5
            io.github.operagtx.hearthholm.expedition.Expeditions.tickSettlement(level, s);
            if (server.getTickCount() % Math.max(100, io.github.operagtx.hearthholm.core.Balance.APIARY_POLLINATION_INTERVAL_TICKS) == 0) {   // wave S1: 600 ticks
                ApiaryEcology.tick(level, s);
            }
            io.github.operagtx.hearthholm.town.cosy.Cosy.tick(level, s);   // wave U1: housewarming, evening lights, pets
            if (server.getTickCount() % 40 == 0) {
                io.github.operagtx.hearthholm.entity.ai.spare.TrailTracker.tick(level, s);   // wave P1: trodden trail heat map
            }
            int day = (int) SettlementService.day(level);
            if (s.stats.getOrDefault("last_day", -1) != day) {
                s.stats.put("last_day", day);
                io.github.operagtx.hearthholm.entity.ai.spare.RepairBuildings.flushDailyChronicle(level, s);
                io.github.operagtx.hearthholm.town.Treasury.onNewDay(level, s);
                int happy = 0;
                for (ResidentRecord r : s.residents) if (r.mood >= 20) happy++;
                if (happy > 0) s.addRenown(happy * 2);
                m.setDirty();
            }
        }
    }
}
