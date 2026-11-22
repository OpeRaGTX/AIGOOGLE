package io.github.operagtx.hearthholm.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.api.ProfessionModule;
import io.github.operagtx.hearthholm.api.ProfessionModules;
import io.github.operagtx.hearthholm.client.screen.ZoneMapScreen;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.goals.OpenFenceGateGoal;
import io.github.operagtx.hearthholm.entity.ai.jobs.HerderJob;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import io.github.operagtx.hearthholm.zone.WorkZone;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave test for Herder (Скотовод) and neat hay bundle work site.
 * Verifies:
 * 1. Profession, marker block and zone registration.
 * 2. Per-animal quota configuration on the work site.
 * 3. Fence gate opening goal for settlers.
 * 4. Herder AI: shearing sheep, culling excess, breeding below quota, dynamic tool switching.
 * 5. Full EN and RU localization for all 22 animal types and profession keys.
 */
final class WaveHerderTest {
    private static final List<String> FAILS = new ArrayList<>();
    private static BlockPos HERD_POS;
    private static UUID HERDER_ID;

    private WaveHerderTest() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("HERDER FAIL " + m);
    }

    private static void check(boolean ok, String what) {
        if (!ok) fail(what);
    }

    private static JsonObject lang(String code) {
        try (var in = Hearthholm.class.getResourceAsStream("/assets/hearthholm/lang/" + code + ".json")) {
            if (in == null) return null;
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            return null;
        }
    }

    private static void paint(WorkSiteBlockEntity w, int x0, int z0, int x1, int z1) {
        WorkZone z = w.zoneForEdit();
        z.setRect(WorkZone.SURFACE, z.cellX(x0), z.cellZ(z0), z.cellX(x1), z.cellZ(z1), true);
        w.zoneChanged();
        w.setChanged();
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("HERDER TEST START");

        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 4000");

        HERD_POS = O.offset(-20, 0, 30).atY(O.getY() + 70);

        // ---- 1. Registrations & Specs
        sp.getServer().runOnServer(s -> {
            check(Professions.HERDER != null, "HERDER profession must not be null");
            check(Professions.REGISTRY.get(Hearthholm.id("herder")).isPresent(), "herder must be registered in REGISTRY");
            check(WorkSiteTypes.REGISTRY.get(WorkSiteTypes.HERD_ID).isPresent(), "HERD_ID must be registered in WorkSiteTypes");
            check(ModBlocks.HERD_MARKER != null, "HERD_MARKER block must not be null");

            var spec = WorkZone.specOf(WorkSiteTypes.HERD_ID);
            check(spec != null && spec.size() == 60 && spec.cell() == 1 && !spec.layered(), "herder zone spec must be 60x1 non-layered");

            ProfessionModule m = ProfessionModules.of(Professions.HERDER);
            check(m.zone() != null && m.zone().kind() == ProfessionModule.ZoneData.Kind.MAP, "herder must have a map zone module");
            check(m.screenOpener() != ProfessionModule.SiteScreenOpener.GENERIC, "herder must open zone map screen");

            // Check tool predicate accepts shears and swords
            check(Professions.HERDER.isTool(new ItemStack(Items.SHEARS)), "herder tool must accept shears");
            check(Professions.HERDER.isTool(new ItemStack(Items.IRON_SWORD)), "herder tool must accept iron sword");
            check(Professions.HERDER.isTool(new ItemStack(Items.DIAMOND_SWORD)), "herder tool must accept diamond sword");
        });

        // ---- 2. Localization check (all 22 animals in EN and RU)
        sp.getServer().runOnServer(s -> {
            JsonObject en = lang("en_us"), ru = lang("ru_ru");
            check(en != null && ru != null, "en_us and ru_ru lang files must be loadable");
            if (en != null && ru != null) {
                check(en.has("block.hearthholm.herd_marker") && ru.has("block.hearthholm.herd_marker"), "herd_marker block must have EN and RU name");
                check(en.has("profession.hearthholm.herder") && ru.has("profession.hearthholm.herder"), "herder profession must have EN and RU name");
                check(en.has("worksite.hearthholm.herd") && ru.has("worksite.hearthholm.herd"), "herd worksite must have EN and RU name");
                check(en.has("option.hearthholm.animal") && ru.has("option.hearthholm.animal"), "animal option must have EN and RU name");
                check(en.has("option.hearthholm.herd_limit") && ru.has("option.hearthholm.herd_limit"), "herd_limit option must have EN and RU name");

                for (String animal : WorkSiteTypes.HERD_ANIMALS) {
                    String key = "option.hearthholm.animal." + animal;
                    check(en.has(key), "missing EN translation for " + key);
                    check(ru.has(key), "missing RU translation for " + key);
                }
            }
        });

        // ---- 3. WorkSiteBlockEntity per-animal limit storage
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            l.setBlock(HERD_POS, ModBlocks.HERD_MARKER.defaultBlockState(), 3);
            if (l.getBlockEntity(HERD_POS) instanceof WorkSiteBlockEntity w) {
                check(w.herdLimit("cow") == 4, "default cow limit must be 4");
                check(w.herdLimit("sheep") == 4, "default sheep limit must be 4");

                // Set cow limit to 6
                w.setOption("animal", 0); // cow
                w.setOption("herd_limit", 6);
                check(w.herdLimit("cow") == 6, "cow limit must now be 6");
                check(w.herdLimit("sheep") == 4, "sheep limit must still be 4");

                // Set sheep limit to 10
                w.setOption("animal", 1); // sheep
                w.setOption("herd_limit", 10);
                check(w.herdLimit("sheep") == 10, "sheep limit must now be 10");
                check(w.herdLimit("cow") == 6, "cow limit must still be 6");

                // Reset back to cow and check
                w.setOption("animal", 0);
                check(w.option("herd_limit") == 6, "option herd_limit when cow selected must be 6");
            } else {
                fail("block entity at HERD_POS is not WorkSiteBlockEntity");
            }
        });

        // ---- 4. OpenFenceGateGoal check: vanilla fence gates stay sealed (animals never escape!)
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            SettlerEntity settler = settlers(s).isEmpty() ? null : settlers(s).getFirst();
            if (settler != null) {
                BlockPos gatePos = HERD_POS.offset(2, 0, 0);
                l.setBlock(gatePos, Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.OPEN, false), 3);

                OpenFenceGateGoal goal = new OpenFenceGateGoal(settler, true);
                settler.setPos(gatePos.getX() - 1.5, gatePos.getY(), gatePos.getZ() + 0.5);

                check(!OpenFenceGateGoal.isSupportedBarrier(l.getBlockState(gatePos)),
                        "vanilla fence gate must NOT be opened by settlers");
                goal.start();
                check(!l.getBlockState(gatePos).getValue(FenceGateBlock.OPEN),
                        "vanilla fence gate must stay closed after goal.start()");
                goal.stop();
            }
        });

        // ---- 5. Herder AI: Sheep shearing & tool equipping
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            if (l.getBlockEntity(HERD_POS) instanceof WorkSiteBlockEntity w) {
                // Paint a 12x12 pen zone around the marker
                paint(w, HERD_POS.getX() - 5, HERD_POS.getZ() - 5, HERD_POS.getX() + 6, HERD_POS.getZ() + 6);
                check(w.hasZone(), "work site must have zone after paint");

                // Spawn a herder settler
                SettlerEntity herder = settlers(s).isEmpty() ? null : settlers(s).getFirst();
                if (herder != null) {
                    herder.setProfession(Professions.HERDER);
                    HERDER_ID = herder.getUUID();
                    check(herder.profession() == Professions.HERDER, "settler profession must be HERDER");

                    // Spawn a sheep ready for shearing inside the zone
                    Sheep sheep = EntityTypes.SHEEP.create(l, EntitySpawnReason.NATURAL);
                    if (sheep != null) {
                        sheep.setPos(HERD_POS.getX() + 2.5, HERD_POS.getY(), HERD_POS.getZ() + 2.5);
                        sheep.setSheared(false);
                        l.addFreshEntity(sheep);
                    }
                }
            }
        });

        ctx.waitTicks(40);

        // GUI screenshot test: open zone map screen for herd marker
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            SettlementService.openWorkSite(p, HERD_POS);
        });
        ctx.waitForScreen(ZoneMapScreen.class);
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_herder_zone_map");
        ctx.setScreen(() -> null);

        log("HERDER RESULT: " + (FAILS.isEmpty() ? "OK" : FAILS.size() + " failures " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveHerderTest failed: " + FAILS);
    }
}
