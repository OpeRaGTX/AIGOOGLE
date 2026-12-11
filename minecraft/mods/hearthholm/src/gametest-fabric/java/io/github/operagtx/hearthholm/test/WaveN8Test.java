package io.github.operagtx.hearthholm.test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.client.screen.SettlerScreen;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.core.Stat;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.BubbleLines;
import io.github.operagtx.hearthholm.social.Families;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.social.Mentorship;
import io.github.operagtx.hearthholm.threat.Defense;
import io.github.operagtx.hearthholm.world.Seasons;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.pathfinder.PathComputationType;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end client GameTest for Wave N8 — Families, Children, Cradle, Elders, and Stories:
 * (a) Courtship & wedding at affinity >= 70 + shared couple house;
 * (b) Cradle block + birth with full conditions, child SCALE 0.55 & Stage 0;
 * (c) Individual birth blockers (popCap, no_bed, low_food, low_mood, max_children, cold_winter);
 * (d) Child safety during alarm, food floor >= 4, and fighter non-aggression;
 * (e) Childhood growth after FAMILY_CHILD_DAYS -> SCALE 1.0, unemployed, stats within mean +/- 2, Family UI & badges;
 * (f) Elder promotion + retire, Elder work pace 0.8x, Mentorship Lv4 & 1.5x radius, evening stories +3 mood;
 * (g) Backward compatibility decoding legacy ResidentRecord / empty FamilyData.
 */
final class WaveN8Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveN8Test() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("N8 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static Settlement town(MinecraftServer s) {
        return SettlementManager.get(s).all().iterator().next();
    }

    private static void placeBed(ServerLevel l, BlockPos foot) {
        BlockState b = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
        l.setBlock(foot.south(), b.setValue(BedBlock.PART, BedPart.HEAD), 2);
        l.setBlock(foot, b.setValue(BedBlock.PART, BedPart.FOOT), 3);
    }

    private static SettlerEntity spawnAdult(ServerLevel sl, Settlement st, int nameIdx, boolean female, int presetIdx,
                                            BlockPos pos, long day) {
        SettlerProfile profile = new SettlerProfile(
                nameIdx, female, Appearance.PRESETS.get(presetIdx).pack(),
                List.of(6, 5, 6, 5, 7), List.of(Hearthholm.id("hardworking")), false, -1
        );
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setFamily(FamilyData.adult(day));
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.family = e.family();
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    private static void buildCottage(ServerLevel l, int x0, int z0, int x1, int z1) {
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        BlockState roof = Blocks.SPRUCE_PLANKS.defaultBlockState();
        box(l, x0, 0, z0, x1, 3, z1, planks, roof);
        // Front wall glass window so screenshots can see cradle / interior nicely too
        int midX = (x0 + x1) / 2;
        door(l, O.offset(midX, 0, z0));
        l.setBlock(O.offset(x0 + 1, 1, z0), Blocks.GLASS_PANE.defaultBlockState(), 3);
        l.setBlock(O.offset(x1 - 1, 1, z0), Blocks.GLASS_PANE.defaultBlockState(), 3);
        l.setBlock(O.offset(midX, 2, z1 - 1), Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false), 3);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("N8 VERIFY TEST START");

        int savedBirthChance = Balance.FAMILY_BIRTH_CHANCE_PERCENT;
        int savedFoodPerRes = Balance.FAMILY_BIRTH_FOOD_PER_RESIDENT_DAY;

        try {
            TestKit.setWindow(ctx, 854, 480);
            TestKit.setLang(ctx, "ru_ru");
            sp.getServer().runCommand("gamemode creative @a");
            sp.getServer().runCommand("weather clear");
            sp.getServer().runCommand("time set 3000");

            // Wait briefly for initial lang sync before UI checks
            ctx.waitTicks(20);

            // Check bubble pools & cradle recipe/recipe_book presence
            sp.getServer().runOnServer(server -> {
                for (String sit : List.of("romance", "child_play", "elder_story")) {
                    check(BubbleLines.count(sit) >= 5, "Missing/small bubble pool: " + sit);
                }
                var holder = server.getRecipeManager().byKey(
                        net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE, Hearthholm.id("cradle")));
                check(holder.isPresent(), "Missing cradle recipe on server");
            });
            ctx.runOnClient(mc -> {
                try (var stream = mc.getResourceManager().open(Hearthholm.id("recipe_book.json"))) {
                    JsonArray arr = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonArray();
                    boolean found = false;
                    for (JsonElement el : arr) {
                        if ("cradle".equals(el.getAsJsonObject().get("id").getAsString())) {
                            found = true;
                            break;
                        }
                    }
                    check(found, "cradle missing from recipe_book.json");
                } catch (Exception e) {
                    fail("Failed reading recipe_book.json: " + e);
                }
            });

            // Prepare settlement with 2 houses (Town Hall + open Family Cottage in [-11.. -5, -1..6]) and 2 adults
            final BlockPos cottageCradle = O.offset(-9, 0, 4);
            final BlockPos house2Bed1 = O.offset(-10, 0, 4);
            final BlockPos house2Bed2 = O.offset(-6, 0, 4);
            final UUID[] parentIds = new UUID[2];

            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                st.addRenown(150); // Village tier (cap >= 10) for family growth tests
                st.stats.put("tier_seen", st.tier().index() + 1);
                st.raid.nextDay = 999999L; // keep peaceful villagers from mid-test raid interruptions
                // Clear Kitchen & Carpentry beds so only Town Hall + Family Cottage exist as housing
                sl.setBlock(O.offset(3, 0, -10), Blocks.AIR.defaultBlockState(), 3);
                sl.setBlock(O.offset(3, 0, -9), Blocks.AIR.defaultBlockState(), 3);
                sl.setBlock(O.offset(13, 0, -10), Blocks.AIR.defaultBlockState(), 3);
                sl.setBlock(O.offset(13, 0, -9), Blocks.AIR.defaultBlockState(), 3);

                // Build Family Cottage at [-11..-5, 0..6] with 2 beds (head at z=5, foot at z=4) and clear doorway
                buildCottage(sl, -11, 0, -5, 6);
                placeBed(sl, house2Bed1);
                placeBed(sl, house2Bed2);
                st.rescan(sl);

                long day = SettlementService.day(sl);
                SettlerEntity a = spawnAdult(sl, st, 0, true, 1, O.offset(-8, 0, -2), day);
                SettlerEntity b = spawnAdult(sl, st, 2, false, 10, O.offset(-6, 0, -2), day);
                parentIds[0] = a.getUUID();
                parentIds[1] = b.getUUID();

                // Assign A & B to different houses initially to prove assignBeds() unites them after wedding!
                ResidentRecord ra = st.resident(a.getUUID());
                ResidentRecord rb = st.resident(b.getUUID());
                BuildingRecord hall = st.buildings.stream().filter(br -> br.is(BuildingRecord.HALL) && br.valid()).findFirst().orElseThrow();
                BuildingRecord cottage = st.buildingWithBed(house2Bed1.south());
                check(cottage != null, "Family cottage must scan as HOUSING");
                if (ra != null && rb != null && cottage != null) {
                    ra.bed = hall.beds().getFirst();
                    rb.bed = cottage.beds().getFirst();
                }

                // ---- (a) Romance & Wedding ----
                a.addAffinity(b.getUUID(), 75);
                b.addAffinity(a.getUUID(), 75);
                Families.tickRomanceAndWeddings(sl, st);
                check(b.getUUID().equals(a.family().courting()) && a.getUUID().equals(b.family().courting()),
                        "Mutual affinity >= 70 must start courting");
            });

            // Advance world time by FAMILY_ENGAGE_DAYS days to trigger wedding
            sp.getServer().runCommand("time add " + (Balance.FAMILY_ENGAGE_DAYS * 24000L));
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                SettlerEntity a = (SettlerEntity) sl.getEntity(parentIds[0]);
                SettlerEntity b = (SettlerEntity) sl.getEntity(parentIds[1]);
                Families.tickRomanceAndWeddings(sl, st);

                check(a != null && b != null && b.getUUID().equals(a.family().partner()) && a.getUUID().equals(b.family().partner()),
                        "After engage days, partners must marry mutually");
                check(a != null && a.hasThought("married") && b != null && b.hasThought("married"),
                        "Married couple must receive 'married' thought");
                check(st.chronicle.stream().anyMatch(c -> ChronicleEntry.KIND_WEDDING.equals(c.kind())),
                        "Chronicle must log KIND_WEDDING");
                BuildingRecord homeA = a != null && a.bed() != null ? st.buildingWithBed(a.bed()) : null;
                BuildingRecord homeB = b != null && b.bed() != null ? st.buildingWithBed(b.bed()) : null;
                check(homeA != null && homeA == homeB, "assignBeds() must place newlyweds in same BuildingRecord");

                // Pose newlyweds outside the cottage with love hearts for wedding screenshot
                if (a != null && b != null) {
                    BlockPos spot = O.offset(-8, 0, -2);
                    a.getNavigation().stop();
                    b.getNavigation().stop();
                    a.teleportTo(spot.getX() - 0.5, spot.getY(), spot.getZ() + 0.5);
                    b.teleportTo(spot.getX() + 0.8, spot.getY(), spot.getZ() + 0.5);
                    a.setYRot(-90f); a.setYHeadRot(-90f); a.setYBodyRot(-90f);
                    b.setYRot(90f); b.setYHeadRot(90f); b.setYBodyRot(90f);
                    a.showBubble(net.minecraft.network.chat.Component.literal("С тобой так хорошо!"), 80);
                    sl.sendParticles(net.minecraft.core.particles.ParticleTypes.HEART,
                            spot.getX() + 0.15, spot.getY() + 2.0, spot.getZ() + 0.5, 10, 0.4, 0.25, 0.4, 0.02);
                }
                player(server).teleportTo(sl, O.getX() - 8.0, O.getY() + 2.2, O.getZ() - 7.0,
                        Set.of(), 0f, 12f, false);
            });
            sp.getConnection().waitForChunksRender();
            ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
            ctx.waitTicks(8);
            ctx.takeScreenshot("hh_n8_01_wedding");

            // ---- (b) Cradle & Birth ----
            final UUID[] childIdRef = new UUID[1];
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                SettlerEntity a = (SettlerEntity) sl.getEntity(parentIds[0]);
                SettlerEntity b = (SettlerEntity) sl.getEntity(parentIds[1]);

                // Place cradle inside parents' cottage (at -9, 0, 4? note beds occupy (-10,4..5) and (-6,4..5), so put cradle at (-8, 0, 4))
                BlockPos crPos = O.offset(-8, 0, 4);
                BlockState crState = ModBlocks.CRADLE.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH);
                sl.setBlock(crPos, crState, 3);
                check(!crState.isPathfindable(PathComputationType.LAND), "CradleBlock must not be pathfindable");
                st.rescan(sl);

                BuildingRecord cottage = st.buildingWithBed(house2Bed1.south());
                check(cottage != null && cottage.cradles().contains(crPos), "RoomScanner must detect cradle inside cottage");
                BlockPos sleepSpot = Families.findChildSleepSpot(st, a, b);
                check(crPos.equals(sleepSpot), "findChildSleepSpot must prefer cradle in parent's house, got " + sleepSpot);

                // Boost mood & food and trigger 100% birth
                List<Container> wh = Storage.resolve(sl, st.storagePositions());
                Storage.insert(wh, new ItemStack(Items.BREAD, 64));
                a.addThought("festival", 50, 24000);
                b.addThought("festival", 50, 24000);
                a.updateMood(false);
                b.updateMood(false);
                // Force mood convergence >= 60 via real updateMood ticks
                for (int k = 0; k < 12; k++) { a.updateMood(true); b.updateMood(true); }

                Balance.FAMILY_BIRTH_CHANCE_PERCENT = 100;
                Families.tickDailyBirths(sl, st, SettlementService.day(sl));
                Balance.FAMILY_BIRTH_CHANCE_PERCENT = savedBirthChance;

                check(a.family().children().size() == 1 && b.family().children().size() == 1,
                        "Parents must each hold 1 child UUID after birth");
                UUID cid = a.family().children().getFirst();
                childIdRef[0] = cid;
                SettlerEntity child = (SettlerEntity) sl.getEntity(cid);
                check(child != null && child.isChild() && child.stage() == FamilyData.STAGE_CHILD, "Spawned child must be stage 0");
                check(child != null && child.family().parents().contains(a.getUUID()) && child.family().parents().contains(b.getUUID()),
                        "Child parents list must contain both parents");
                double scale = child == null ? 0 : child.getAttributeValue(Attributes.SCALE);
                check(Math.abs(scale - 0.55) < 0.02, "Child SCALE must be 0.55, got " + scale);
                check(st.chronicle.stream().anyMatch(c -> ChronicleEntry.KIND_BIRTH.equals(c.kind())),
                        "Chronicle must log KIND_BIRTH");

                // Place child & parent next to the cradle with clear scale contrast for hh_n8_02_child_cradle
                if (child != null) {
                    child.getNavigation().stop();
                    child.teleportTo(crPos.getX() + 0.5, crPos.getY() + 0.1, crPos.getZ() - 0.9);
                    child.setYRot(-165f); child.setYHeadRot(-165f); child.setYBodyRot(-165f);
                    child.showBubble(net.minecraft.network.chat.Component.literal("Смотри, какой я маленький!"), 80);
                }
                if (a != null) {
                    a.getNavigation().stop();
                    a.teleportTo(crPos.getX() - 1.0, crPos.getY(), crPos.getZ() - 0.5);
                    a.setYRot(-65f); a.setYHeadRot(-65f); a.setYBodyRot(-65f);
                }
                player(server).teleportTo(sl, crPos.getX() - 0.1, crPos.getY() + 1.5, crPos.getZ() - 2.5,
                        Set.of(), -8f, 16f, false);
            });
            sp.getConnection().waitForChunksRender();
            ctx.waitTicks(6);
            ctx.runOnClient(mc -> {
                mc.gui.hud.clearTitles();
                mc.gui.hud.getChat().clearMessages(true);
            });
            ctx.waitTicks(4);
            ctx.takeScreenshot("hh_n8_02_child_cradle");

            // ---- (c) Individual birth blockers ----
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                SettlerEntity a = (SettlerEntity) sl.getEntity(parentIds[0]);
                SettlerEntity b = (SettlerEntity) sl.getEntity(parentIds[1]);

                // Add a 2nd spare cradle so baseline canHaveChild == "" (passes)
                BlockPos cr2 = O.offset(-8, 0, 5);
                sl.setBlock(cr2, ModBlocks.CRADLE.defaultBlockState(), 3);
                st.rescan(sl);
                check("".equals(Families.canHaveChild(sl, st, a, b)),
                        "Baseline canHaveChild should pass, got: " + Families.canHaveChild(sl, st, a, b));

                // 1) popCap blocker: drop renown to 0 temporarily (Camp tier cap=2, residents=3)
                int savedRenown = st.renown;
                st.renown = 0;
                check("pop_cap".equals(Families.canHaveChild(sl, st, a, b)),
                        "Expected pop_cap blocker, got: " + Families.canHaveChild(sl, st, a, b));
                st.renown = savedRenown;

                // 2) no_bed blocker: remove spare cradle
                sl.setBlock(cr2, Blocks.AIR.defaultBlockState(), 3);
                st.rescan(sl);
                check("no_bed".equals(Families.canHaveChild(sl, st, a, b)),
                        "Expected no_bed blocker, got: " + Families.canHaveChild(sl, st, a, b));
                sl.setBlock(cr2, ModBlocks.CRADLE.defaultBlockState(), 3);
                st.rescan(sl);

                // 3) low_food blocker: require impossible food temporarily via Balance
                Balance.FAMILY_BIRTH_FOOD_PER_RESIDENT_DAY = 99999;
                check("low_food".equals(Families.canHaveChild(sl, st, a, b)),
                        "Expected low_food blocker, got: " + Families.canHaveChild(sl, st, a, b));
                Balance.FAMILY_BIRTH_FOOD_PER_RESIDENT_DAY = savedFoodPerRes;

                // 4) low_mood blocker
                a.removeThought("festival");
                b.removeThought("festival");
                a.addThought("quarrel", -90, 2400);
                b.addThought("quarrel", -90, 2400);
                for (int k = 0; k < 16; k++) { a.updateMood(true); b.updateMood(true); }
                check("low_mood".equals(Families.canHaveChild(sl, st, a, b)),
                        "Expected low_mood blocker, got: " + Families.canHaveChild(sl, st, a, b));
                a.removeThought("quarrel");
                b.removeThought("quarrel");
                a.addThought("festival", 50, 24000);
                b.addThought("festival", 50, 24000);
                for (int k = 0; k < 16; k++) { a.updateMood(true); b.updateMood(true); }

                // 5) max_children blocker
                FamilyData savedFa = a.family();
                a.setFamily(savedFa.withChild(UUID.randomUUID()).withChild(UUID.randomUUID())); // 1 + 2 = 3
                check("max_children".equals(Families.canHaveChild(sl, st, a, b)),
                        "Expected max_children blocker, got: " + Families.canHaveChild(sl, st, a, b));
                a.setFamily(savedFa);
            });

            // 6) cold_winter blocker
            final long[] savedWinterClock = new long[1];
            sp.getServer().runOnServer(server -> savedWinterClock[0] = server.overworld().getOverworldClockTime());
            sp.getServer().runCommand("time set " + (22 * 24000L + 3000L)); // Winter day 2
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                SettlerEntity a = (SettlerEntity) sl.getEntity(parentIds[0]);
                SettlerEntity b = (SettlerEntity) sl.getEntity(parentIds[1]);
                a.addThought("cold", -6, 600);
                check("cold_winter".equals(Families.canHaveChild(sl, st, a, b)),
                        "Expected cold_winter blocker, got: " + Families.canHaveChild(sl, st, a, b));
                a.removeThought("cold");
                sl.setBlock(O.offset(-8, 0, 5), Blocks.AIR.defaultBlockState(), 3);
                st.rescan(sl);
            });
            sp.getServer().runCommand("time set " + savedWinterClock[0]);

            // ---- (d) Child safety: alarm shelter, food floor >= 4, guard never attacks child ----
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                SettlerEntity child = (SettlerEntity) sl.getEntity(childIdRef[0]);
                check(child != null, "Child missing before safety check");
                if (child != null) {
                    // Food floor >= 4 check
                    child.setFood(4.02f);
                    for (int k = 0; k < 40; k++) {
                        // tick hunger directly via hungerPerTick simulation inside SettlerEntity
                        child.tick();
                    }
                    check(child.food() >= 4.0f, "Child food must never drop below 4, got " + child.food());

                    // Fighter non-aggression
                    SettlerEntity guard = spawnAdult(sl, st, 5, false, 12, O.offset(-4, 0, -2), SettlementService.day(sl));
                    guard.setProfession(Professions.GUARD);
                    check(!guard.canAttack(child), "Guard must never be able to attack child");
                    guard.setTarget(child);
                    check(guard.getTarget() == null, "Guard setTarget(child) must leave target null");
                    st.removeResident(guard.getUUID());
                    guard.discard();

                    // Alarm behavior
                    Defense.setAlarm(sl, st, true, player(server));
                    for (int k = 0; k < 25; k++) child.tick();
                    check("AlarmActivity".equals(child.brain().currentActivity()),
                            "Child must run AlarmActivity during alarm, got: " + child.brain().currentActivity());
                    Defense.setAlarm(sl, st, false, player(server));
                }
            });

            // ---- (e) Childhood Growth & Family UI screenshot hh_n8_03_family_panel ----
            sp.getServer().runCommand("time add " + (Balance.FAMILY_CHILD_DAYS * 24000L));
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                SettlerEntity a = (SettlerEntity) sl.getEntity(parentIds[0]);
                SettlerEntity b = (SettlerEntity) sl.getEntity(parentIds[1]);
                SettlerEntity child = (SettlerEntity) sl.getEntity(childIdRef[0]);

                Families.tickDailyGrowth(sl, st, SettlementService.day(sl));
                check(child != null && !child.isChild() && child.stage() == FamilyData.STAGE_ADULT,
                        "Grown child must reach STAGE_ADULT");
                double scaleAfter = child == null ? 0 : child.getAttributeValue(Attributes.SCALE);
                check(Math.abs(scaleAfter - 1.0) < 0.02, "Grown child SCALE must return to 1.0, got " + scaleAfter);
                check(child != null && child.profession() == Professions.UNEMPLOYED, "Grown child must start UNEMPLOYED");
                check(st.chronicle.stream().anyMatch(c -> ChronicleEntry.KIND_GROWN.equals(c.kind())),
                        "Chronicle must log KIND_GROWN");
                if (child != null && a != null && b != null) {
                    for (Stat stat : Stat.values()) {
                        double mean = (a.profile().stat(stat) + b.profile().stat(stat)) * 0.5;
                        int v = child.profile().stat(stat);
                        check(v >= 1 && v <= 10 && v >= Math.ceil(mean - 2.0) && v <= Math.floor(mean + 2.0),
                                "Inherited stat " + stat + "=" + v + " outside parent mean " + mean + " +/- 2");
                    }
                    // Teleport player close to Parent A and open Parent A's SettlerScreen (shows Spouse + Grown Child + Retire)
                    player(server).teleportTo(sl, a.getX(), a.getY(), a.getZ() + 2.5, Set.of(), 180f, 10f, false);
                    SettlementService.openSettler(player(server), a);
                }
            });
            ctx.waitForScreen(SettlerScreen.class);
            ctx.waitTicks(8);
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof SettlerScreen sc) {
                    check(sc.truncatedLabels().isEmpty(), "SettlerScreen has truncated labels: " + sc.truncatedLabels());
                }
            });
            ctx.takeScreenshot("hh_n8_03_family_panel");
            ctx.setScreen(() -> null);

            // Check TownHallScreen Overview ("Семей: ...") & People badges have no truncated labels
            sp.getServer().runOnServer(server -> {
                player(server).teleportTo(server.overworld(), DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.5, Set.of(), 180f, 10f, false);
                SettlementService.openTownHall(player(server), DESK);
            });
            ctx.waitForScreen(TownHallScreen.class);
            ctx.clickScreenButton("gui.hearthholm.tab.overview");
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof TownHallScreen th) {
                    check(th.truncatedLabels().isEmpty(), "TownHallScreen Overview truncated: " + th.truncatedLabels());
                }
            });
            ctx.clickScreenButton("gui.hearthholm.tab.people");
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof TownHallScreen th) {
                    check(th.truncatedLabels().isEmpty(), "TownHallScreen People truncated: " + th.truncatedLabels());
                }
            });
            ctx.setScreen(() -> null);

            // ---- (f) Elders, WorkSpeed 0.8x, Mentorship Lv4 & 1.5x radius, Evening Stories -> hh_n8_04_elder_stories ----
            final long[] elderDayRef = new long[1];
            sp.getServer().runOnServer(server -> elderDayRef[0] = SettlementService.day(server.overworld()));
            sp.getServer().runCommand("time set " + (elderDayRef[0] * 24000L + 2000L)); // daytime shift
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                SettlerEntity a = (SettlerEntity) sl.getEntity(parentIds[0]);
                SettlerEntity b = (SettlerEntity) sl.getEntity(parentIds[1]);
                SettlerEntity child = (SettlerEntity) sl.getEntity(childIdRef[0]);

                a.setProfession(Professions.MINER);
                a.setXp(Professions.MINER.id(), Balance.LEVEL_XP[3]); // Lv4
                float wsAdult = a.workSpeed();
                Families.becomeElder(sl, st, a, SettlementService.day(sl), false);
                check(a.isElder(), "Parent A must become elder");
                check(Appearance.unpack(a.lookBits()).elder(), "Elder appearance bit 31 must be set");
                float wsElder = a.workSpeed();
                check(Math.abs(wsElder - wsAdult * (Balance.FAMILY_ELDER_WORK_PERCENT / 100f)) < 0.05f,
                        "Elder workSpeed mismatch: adult=" + wsAdult + " elder=" + wsElder);

                // Mentorship at distance 1.25 * MENTOR_RADIUS (10 blocks)
                BlockPos elderSpot = O.offset(-8, 0, -2);
                double farDist = Balance.MENTOR_RADIUS * 1.25;
                a.getNavigation().stop();
                a.snapTo(elderSpot.getX() + 0.5, elderSpot.getY(), elderSpot.getZ() + 0.5, 0f, 0f);
                SettlerEntity novice = spawnAdult(sl, st, 7, false, 11, elderSpot, SettlementService.day(sl));
                novice.setProfession(Professions.MINER);
                novice.getNavigation().stop();
                novice.snapTo(elderSpot.getX() + 0.5 + farDist, elderSpot.getY(), elderSpot.getZ() + 0.5, 90f, 0f);

                Mentorship.tick(sl, novice);
                check(novice.isBeingMentored(), "Lv4 Elder must mentor Lv1 novice at 1.25x radius");
                st.removeResident(novice.getUUID());
                novice.discard();

                // Test manual Retire action
                SettlementService.handleSettler(player(server), new Payloads.SettlerAction(b.getId(), Payloads.SettlerAction.RETIRE, ""));
                check(b.isRetired() && b.isElder() && b.profession() == Professions.UNEMPLOYED && !b.isWorkTime(),
                        "Manual RETIRE action must retire resident cleanly");
            });
            // handleSettler opens SettlerScreen on client — verify no truncated labels, then close before taking world screenshot
            ctx.waitForScreen(SettlerScreen.class);
            ctx.waitTicks(4);
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof SettlerScreen sc) {
                    check(sc.truncatedLabels().isEmpty(), "Retired SettlerScreen truncated: " + sc.truncatedLabels());
                }
            });
            ctx.setScreen(() -> null);

            sp.getServer().runCommand("time set " + (elderDayRef[0] * 24000L + 12000L)); // evening glow
            ctx.waitTicks(4); // flush any season title packet first
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                Defense.setAlarm(sl, st, false, player(server));
                SettlerEntity a = (SettlerEntity) sl.getEntity(parentIds[0]);
                SettlerEntity b = (SettlerEntity) sl.getEntity(parentIds[1]);
                SettlerEntity child = (SettlerEntity) sl.getEntity(childIdRef[0]);

                BlockPos firePos = O.offset(-8, 0, -4);
                sl.setBlock(firePos, Blocks.CAMPFIRE.defaultBlockState(), 3);
                // Seat listeners comfortably around the campfire (1.8+ blocks away from flame block!)
                a.snapTo(firePos.getX() - 1.6, firePos.getY(), firePos.getZ() + 0.5, -135f, 0f);
                b.snapTo(firePos.getX() + 2.6, firePos.getY(), firePos.getZ() + 0.6, 135f, 0f);
                if (child != null) child.snapTo(firePos.getX() + 0.5, firePos.getY(), firePos.getZ() + 2.4, 180f, 0f);
                a.yBodyRot = -135f; a.yHeadRot = -135f;
                b.yBodyRot = 135f; b.yHeadRot = 135f;
                a.clearFire(); b.clearFire(); if (child != null) child.clearFire();

                int heard = Families.tellStory(sl, st, a);
                check(heard >= 2, "Elder story must reach >= 2 listeners within 6 blocks, got " + heard);
                check(b.hasThought("stories"), "Listener spouse must gain 'stories' mood thought");
                check(child == null || child.hasThought("stories"), "Listener grown child must gain 'stories' mood thought");
                a.showBubble(net.minecraft.network.chat.Component.literal("Послушайте-ка байку о былых днях..."), 80);

                player(server).teleportTo(sl, firePos.getX() + 0.5, firePos.getY() + 2.0, firePos.getZ() - 4.3,
                        Set.of(), 0f, 14f, false);
            });
            sp.getConnection().waitForChunksRender();
            ctx.waitTicks(6);
            ctx.runOnClient(mc -> {
                mc.gui.hud.clearTitles();
                mc.gui.hud.getChat().clearMessages(true);
            });
            ctx.waitTicks(4);
            ctx.takeScreenshot("hh_n8_04_elder_stories");

            // ---- (g) Legacy save backwards compatibility ----
            sp.getServer().runOnServer(server -> {
                JsonObject emptyFam = new JsonObject();
                var famDec = FamilyData.CODEC.parse(JsonOps.INSTANCE, emptyFam);
                check(famDec.result().isPresent(), "Empty FamilyData JSON must decode cleanly");
                famDec.result().ifPresent(fd -> check(fd.stage() == FamilyData.STAGE_ADULT && fd.bornDay() == -1L,
                        "Legacy FamilyData must default to STAGE_ADULT and bornDay -1"));

                JsonObject legacyRec = new JsonObject();
                legacyRec.add("uuid", net.minecraft.core.UUIDUtil.CODEC.encodeStart(JsonOps.INSTANCE, UUID.randomUUID()).getOrThrow());
                JsonObject profJson = new JsonObject();
                profJson.addProperty("name", 1);
                profJson.addProperty("female", false);
                profJson.addProperty("look", 0);
                JsonArray statsArr = new JsonArray();
                for (int k = 0; k < 5; k++) statsArr.add(5);
                profJson.add("stats", statsArr);
                legacyRec.add("profile", profJson);

                var recDec = ResidentRecord.CODEC.parse(JsonOps.INSTANCE, legacyRec);
                check(recDec.result().isPresent(), "Legacy ResidentRecord without family must decode: " + recDec.error());
                recDec.result().ifPresent(rr -> check(rr.family.stage() == FamilyData.STAGE_ADULT,
                        "Decoded legacy ResidentRecord must have STAGE_ADULT"));
            });
        } finally {
            Balance.FAMILY_BIRTH_CHANCE_PERCENT = savedBirthChance;
            Balance.FAMILY_BIRTH_FOOD_PER_RESIDENT_DAY = savedFoodPerRes;
        }

        TestKit.setLang(ctx, "en_us");
        log("N8 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) {
            throw new AssertionError("WaveN8Test failed: " + FAILS);
        }
    }
}
