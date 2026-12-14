package io.github.operagtx.hearthholm;

import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.core.Traits;
import io.github.operagtx.hearthholm.network.HhNetwork;
import io.github.operagtx.hearthholm.registry.*;
import io.github.operagtx.hearthholm.settlement.SettlementEvents;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hearthholm entry point. Order matters: content registries (traits, professions, work sites)
 * are filled before vanilla registries so blocks and entities can reference them.
 * <p>NeoForge unfreezes every vanilla registry while {@link RegisterEvent} runs, so the mod's {@code ModXxx.init()}
 * classes keep calling {@code Registry.register} directly (ids and order unchanged since the Fabric version);
 * they run once, on the block registry's event.
 */
@Mod(Hearthholm.MOD_ID)
public final class Hearthholm {
    public static final String MOD_ID = "hearthholm";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    /** Rift lanterns are points of interest so the spawn check can find them cheaply. */
    public static net.minecraft.world.entity.ai.village.poi.PoiType RIFT_LANTERN_POI;
    /** Wave W1: searchlights keep monsters from spawning around them (see MobSpawnMixin). */
    public static net.minecraft.world.entity.ai.village.poi.PoiType SEARCHLIGHT_POI;

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    public Hearthholm(IEventBus modBus, ModContainer container) {
        modBus.addListener(RegisterEvent.class, e -> { if (e.getRegistryKey().equals(Registries.BLOCK)) onInitialize(); });
        modBus.addListener(EntityAttributeCreationEvent.class,
                e -> ModEntities.ATTRIBUTES.forEach((type, builder) -> e.put(type, builder.build())));
        modBus.addListener(HhNetwork::onRegisterPayloads);
        io.github.operagtx.hearthholm.platform.HhEvents.init(NeoForge.EVENT_BUS);
        io.github.operagtx.hearthholm.platform.VanillaHooks.init(NeoForge.EVENT_BUS);
        HhNetwork.init();
    }

    private void onInitialize() {
        Traits.bootstrap();
        Professions.bootstrap();
        WorkSiteTypes.bootstrap();
        io.github.operagtx.hearthholm.zone.LumberjackModule.register();   // wave J2: map zone for the lumberjack
        io.github.operagtx.hearthholm.zone.MinerModule.register();        // wave J3: drawn 3D dig plan for the miner
        io.github.operagtx.hearthholm.zone.ZoneModules.register();        // wave L2: map zones for the farmer, the fisher and the warrior
        io.github.operagtx.hearthholm.api.ProfessionModules.bootstrap();   // wave J1: modules for the professions above
        ModSounds.init();
        io.github.operagtx.hearthholm.registry.ModEffects.init();   // R6: ensnared (iron traps)
        ModComponents.init();
        io.github.operagtx.hearthholm.registry.ModParticles.init();   // wave L3: the mod's own particle types
        ModBlocks.init();
        ModBlockEntities.init();
        ModMenus.init();
        ModEntities.init();
        ModItems.init();
        ModTab.init();
        BlueprintLibrary.bootstrap();
        io.github.operagtx.hearthholm.crafting.Mint.load();
        io.github.operagtx.hearthholm.core.Balance.load();
        io.github.operagtx.hearthholm.threat.ThreatConfig.load();
        io.github.operagtx.hearthholm.perf.ServerConfig.load();   // PERF1: limits and the path budget
        io.github.operagtx.hearthholm.perf.PerfCommands.init();
        io.github.operagtx.hearthholm.town.auction.Auction.init();
        io.github.operagtx.hearthholm.town.orders.KingdomOrders.init();   // ORD1
        io.github.operagtx.hearthholm.town.tournament.Tournament.init();   // TRN1/TRN2
        io.github.operagtx.hearthholm.town.path.FounderPath.init();   // NEW1
        io.github.operagtx.hearthholm.world.capital.Capital.init();   // SPN2: the royal capital
        io.github.operagtx.hearthholm.world.capital.CapitalGuard.init();   // SPN3: its protection and arena PvP
        io.github.operagtx.hearthholm.world.capital.CapitalGames.init();   // SPN4: hall of fame, archery, races, signposts
        io.github.operagtx.hearthholm.town.auction.TreasuryCommands.init();
        io.github.operagtx.hearthholm.town.kingdom.KingdomSeason.init();
        io.github.operagtx.hearthholm.town.kingdom.SeasonRewards.init();   // SEA1
        io.github.operagtx.hearthholm.town.kingdom.RoyalFair.init();   // EVT1
        io.github.operagtx.hearthholm.town.kingdom.GreatRift.init();   // EVT2
        RIFT_LANTERN_POI = poi("rift_lantern", ModBlocks.RIFT_LANTERN);
        SEARCHLIGHT_POI = poi("searchlight", ModBlocks.SEARCHLIGHT);
        SettlementEvents.init();
        io.github.operagtx.hearthholm.combat.NamedMobs.init();
        io.github.operagtx.hearthholm.entity.golem.Golems.init();   // Q1: golems, soft landing of hurled riders
        io.github.operagtx.hearthholm.item.shard.ShardToolAbilities.init();
        io.github.operagtx.hearthholm.item.shard.ShardArmorAbilities.init();
        io.github.operagtx.hearthholm.combat.DualWield.register();   // W2
        io.github.operagtx.hearthholm.combat.BladeArts.register();   // W3
        io.github.operagtx.hearthholm.combat.ShadowArts.register();   // W8
        io.github.operagtx.hearthholm.entity.vehicle.Bolts.register();
        io.github.operagtx.hearthholm.world.fort.FortManager.init();
        io.github.operagtx.hearthholm.world.village.VillageManager.init();
        io.github.operagtx.hearthholm.platform.HhEvents.COMMANDS.register((d, ra, env) -> io.github.operagtx.hearthholm.town.war.WarTable.registerCommands(d));   // WAR1
        io.github.operagtx.hearthholm.town.war.WarRules.register();   // WAR3: assault rules
        io.github.operagtx.hearthholm.town.protect.Protection.register();   // PROT1: land protection outside raids
        io.github.operagtx.hearthholm.platform.HhEvents.COMMANDS.register((d, ra, env) -> io.github.operagtx.hearthholm.town.protect.GuestCommands.register(d));
        io.github.operagtx.hearthholm.town.Quests.init();
        io.github.operagtx.hearthholm.town.Loot.init();
        LOG.info("Hearthholm ready: {} professions, {} work sites, {} blueprints",
                Professions.REGISTRY.size(), WorkSiteTypes.REGISTRY.size(), BlueprintLibrary.all().size());
    }

    /** A point of interest made of every state of one block (no tickets, search distance 1). */
    private static net.minecraft.world.entity.ai.village.poi.PoiType poi(String name, net.minecraft.world.level.block.Block block) {
        return Registry.register(BuiltInRegistries.POINT_OF_INTEREST_TYPE, id(name), new net.minecraft.world.entity.ai.village.poi.PoiType(
                java.util.Set.copyOf(block.getStateDefinition().getPossibleStates()), 0, 1));
    }
}
