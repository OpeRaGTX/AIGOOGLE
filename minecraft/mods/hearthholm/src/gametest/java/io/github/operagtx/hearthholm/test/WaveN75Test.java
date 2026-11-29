package io.github.operagtx.hearthholm.test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.crafting.Fuel;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.Heating;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.social.Families;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.world.SeasonHooks;
import io.github.operagtx.hearthholm.world.Seasons;
import io.github.operagtx.hearthholm.world.WinterWeather;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Client GameTest for wave N7.5 (vanilla winter + review fixes):
 * (a) no season HUD element / no season Balance HUD constants; (b) in winter the plains report SNOW on the server and on the
 * client, vanilla RAIN on other threads, water does not freeze; (c) snowfall start (never thunder, respects advance_weather),
 * the settlement boost places snow layers only on open ground; (d) spring melts them again; (e) season notifications (chat tips,
 * warning one day before winter, join action bar); (f) heating takes no partial fuel; (g) leave() clears the partner and the
 * children lists; a widowed away partner gets the fix-up on restore; ResidentRecord codec keeps the old JSON keys.
 */
final class WaveN75Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveN75Test() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("N75 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static String chatText(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                var chat = mc.gui.hud.getChat();
                var f = chat.getClass().getDeclaredField("allMessages");
                f.setAccessible(true);
                StringBuilder sb = new StringBuilder();
                for (Object m : (List<?>) f.get(chat)) sb.append(((net.minecraft.client.multiplayer.chat.GuiMessage) m).content().getString()).append('\n');
                return sb.toString();
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("chat not readable: " + e);
            }
        });
    }

    private static String overlayText(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                var f = mc.gui.hud.getClass().getDeclaredField("overlayMessageString");
                f.setAccessible(true);
                Object c = f.get(mc.gui.hud);
                return c == null ? "" : ((Component) c).getString();
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("overlay not readable: " + e);
            }
        });
    }

    /** Snow around the test settlement: {columns with snow, total layers}. */
    private static int[] countSnow(ServerLevel sl) {
        int cols = 0, layers = 0;
        for (int dx = -14; dx <= 22; dx++) {
            for (int dz = -10; dz <= 22; dz++) {
                int x = O.getX() + dx, z = O.getZ() + dz;
                int y = sl.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                BlockState st = sl.getBlockState(new BlockPos(x, y, z));
                if (!st.is(Blocks.SNOW)) st = sl.getBlockState(new BlockPos(x, y - 1, z));
                if (st.is(Blocks.SNOW)) {
                    cols++;
                    layers += st.getValue(SnowLayerBlock.LAYERS);
                }
            }
        }
        return new int[]{cols, layers};
    }

    private static SettlerEntity spawnAdult(ServerLevel sl, Settlement st, int nameIdx, boolean female, BlockPos pos, long day) {
        SettlerProfile profile = new SettlerProfile(
                nameIdx, female, Appearance.PRESETS.get(nameIdx % Appearance.PRESETS.size()).pack(),
                List.of(6, 5, 6, 5, 7), List.of(Hearthholm.id("hardworking")), false, -1);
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

    private static void moveToView(ServerPlayer p, ServerLevel sl) {
        p.getAbilities().mayfly = true;
        p.getAbilities().flying = true;
        p.onUpdateAbilities();
        p.teleportTo(sl, O.getX() + 12.0, O.getY() + 5.0, O.getZ() + 16.0, Set.of(), 145f, 16f, false);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("N75 VERIFY TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");

        final int savedBoost = Balance.WINTER_SNOW_COLUMNS_PER_SECOND;
        final int savedMelt = Balance.SPRING_MELT_COLUMNS_PER_SECOND;
        try {
            // ---- (a) the season HUD is gone ----
            boolean hudStillThere = false;
            try {
                ctx.runOnClient(mc -> net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
                        .addLast(Hearthholm.id("season_hud"), (g, d) -> {}));
            } catch (RuntimeException e) {
                hudStillThere = true;   // the registry refuses a duplicate id
            }
            check(!hudStillThere, "hearthholm:season_hud must not be registered any more");
            for (String f : new String[]{"SEASON_HUD_ENABLED", "SEASON_SNOW_PARTICLES"}) {
                boolean has = true;
                try {
                    Balance.class.getField(f);
                } catch (NoSuchFieldException e) {
                    has = false;
                }
                check(!has, "Balance." + f + " must be removed");
            }
            for (String m : new String[]{"renderHud", "tickClient"}) {
                boolean has = false;
                for (var mm : io.github.operagtx.hearthholm.client.ClientSeason.class.getDeclaredMethods()) if (mm.getName().equals(m)) has = true;
                check(!has, "ClientSeason." + m + " must be removed");
            }
            log("N75 (a) HUD and particle code removed");

            // ---- (g1) pure logic checks in summer: heating fuel, leave(), widowed fix-up, record codec ----
            sp.getServer().runCommand("time set 196000");   // day 8 = summer
            ctx.waitTicks(30);
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                topUp(server, 2);
                List<Container> wh = Storage.resolve(sl, st.storagePositions());
                while (!Storage.take(wh, stack -> Fuel.burn(stack) > 0, 99999).isEmpty()) {}
                st.stats.put(Heating.BUFFER, 0);
                check(Fuel.burn(new ItemStack(Items.OAK_LOG)) == 300, "a log must burn 300 units");
                Storage.insert(wh, new ItemStack(Items.OAK_LOG, 2));                 // 600 < cost 1200
                boolean ok = Heating.consumeHeatFuel(wh, st, 1200);
                check(!ok, "2 logs cannot pay 1200 units");
                check(Storage.count(wh, stack -> stack.is(Items.OAK_LOG)) == 2, "2 logs must stay in the warehouse, left=" + Storage.count(wh, stack -> stack.is(Items.OAK_LOG)));
                check(st.stats.getOrDefault(Heating.BUFFER, 0) == 0, "buffer must stay 0, is " + st.stats.get(Heating.BUFFER));
                st.stats.put(Heating.BUFFER, 500);                                    // 500 + 600 = 1100 < 1200
                ok = Heating.consumeHeatFuel(wh, st, 1200);
                check(!ok && Storage.count(wh, stack -> stack.is(Items.OAK_LOG)) == 2 && st.stats.get(Heating.BUFFER) == 500,
                        "partial fuel must not be consumed (ok=" + ok + ", logs=" + Storage.count(wh, stack -> stack.is(Items.OAK_LOG)) + ", buffer=" + st.stats.get(Heating.BUFFER) + ")");
                Storage.insert(wh, new ItemStack(Items.OAK_LOG, 1));                  // 500 + 900 = 1400 >= 1200
                ok = Heating.consumeHeatFuel(wh, st, 1200);
                check(ok && Storage.count(wh, stack -> stack.is(Items.OAK_LOG)) == 0 && st.stats.get(Heating.BUFFER) == 200,
                        "enough fuel must be consumed fully (ok=" + ok + ", logs=" + Storage.count(wh, stack -> stack.is(Items.OAK_LOG)) + ", buffer=" + st.stats.get(Heating.BUFFER) + ")");
                st.stats.put(Heating.BUFFER, 0);
                log("N75 (f) heating fuel is all-or-nothing OK");

                // leave(): partner and children lists
                long day = io.github.operagtx.hearthholm.settlement.SettlementService.day(sl);
                SettlerEntity a = spawnAdult(sl, st, 3, false, O.offset(18, 0, 14), day);
                SettlerEntity b = spawnAdult(sl, st, 5, true, O.offset(19, 0, 14), day);
                SettlerEntity kid = spawnAdult(sl, st, 7, false, O.offset(20, 0, 14), day);
                a.setFamily(a.family().withPartner(b.getUUID()).withChild(kid.getUUID()));
                b.setFamily(b.family().withPartner(a.getUUID()).withChild(kid.getUUID()));
                kid.leave(Component.literal("kid leaves"));
                check(a.family().children().isEmpty() && b.family().children().isEmpty(), "children lists must lose the child who left");
                a.leave(Component.literal("a leaves"));
                check(b.family().partner() == null, "partner must be cleared when the spouse leaves, is " + b.family().partner());
                check(st.resident(a.getUUID()) == null && st.resident(kid.getUUID()) == null, "leavers must be removed from the settlement");
                a.discard();
                kid.discard();
                b.discard();
                st.removeResident(b.getUUID());

                // dangling ids are swept daily
                SettlerEntity c = spawnAdult(sl, st, 9, false, O.offset(18, 0, 16), day);
                UUID ghost = UUID.randomUUID();
                c.setFamily(c.family().withPartner(ghost).withChild(UUID.randomUUID()));
                Families.runDaily(sl, st, day + 1);
                check(c.family().partner() == null && c.family().children().isEmpty(), "daily sweep must drop ids of non-residents: " + c.family());
                c.discard();
                st.removeResident(c.getUUID());
                log("N75 (g) leave() and the daily sweep OK");

                // ResidentRecord keeps the old JSON keys
                ResidentRecord r = new ResidentRecord(UUID.randomUUID(), SettlerProfile.random(net.minecraft.util.RandomSource.create(5), true));
                r.awayUntil = 12345L;
                r.expeditionId = UUID.randomUUID();
                JsonElement j = ResidentRecord.CODEC.encodeStart(JsonOps.INSTANCE, r).getOrThrow();
                JsonObject o = j.getAsJsonObject();
                check(o.has("away_until") && o.has("expedition_id"), "record JSON must keep away_until / expedition_id keys: " + o.keySet());
                ResidentRecord back = ResidentRecord.CODEC.parse(JsonOps.INSTANCE, j).getOrThrow();
                check(back.awayUntil == 12345L && r.expeditionId.equals(back.expeditionId), "record must round-trip the away fields");
                o.remove("away_until");
                o.remove("expedition_id");
                ResidentRecord old = ResidentRecord.CODEC.parse(JsonOps.INSTANCE, o).getOrThrow();
                check(old.awayUntil == 0L && old.expeditionId == null && !old.isAway(), "old record without away keys must decode as present");
                log("N75 (g) ResidentRecord codec compatible");
            });

            // ---- (g2) a widowed partner that is away gets the fix-up when it comes back ----
            final UUID[] widowId = new UUID[1];
            final CompoundTag[] widowNbt = new CompoundTag[1];
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                long day = io.github.operagtx.hearthholm.settlement.SettlementService.day(sl);
                SettlerEntity a = spawnAdult(sl, st, 11, false, O.offset(18, 0, 18), day);
                SettlerEntity b = spawnAdult(sl, st, 13, true, O.offset(19, 0, 18), day);
                a.setFamily(a.family().withPartner(b.getUUID()));
                b.setFamily(b.family().withPartner(a.getUUID()));
                TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, sl.registryAccess());
                b.saveWithoutId(out);
                widowNbt[0] = out.buildResult();
                widowId[0] = b.getUUID();
                b.discard();                                       // "away": no entity, only the record
                FamilyData aFam = a.family();
                st.removeResident(a.getUUID());
                a.discard();
                Families.onResidentDied(sl, st, a.getUUID(), aFam);
                check(st.pendingWidowed.contains(widowId[0]), "an away partner must be queued as widowed");
                check(st.resident(widowId[0]).family.partner() == null, "the record of the partner must be cleared");
                SettlerEntity b2 = ModEntities.SETTLER.create(sl, EntitySpawnReason.LOAD);
                b2.load(TagValueInput.create(ProblemReporter.DISCARDING, sl.registryAccess(), widowNbt[0]));
                check(b2.family().partner() != null, "the stale NBT still names the dead spouse (precondition)");
                sl.addFreshEntity(b2);
            });
            ctx.waitTicks(6);
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                SettlerEntity b2 = sl.getEntity(widowId[0]) instanceof SettlerEntity e ? e : null;
                check(b2 != null, "the restored partner must be in the world");
                if (b2 != null) {
                    check(b2.family().partner() == null, "restored widow must have no partner, has " + b2.family().partner());
                    check(b2.hasThought("widowed"), "restored widow must get the widowed thought");
                    check(st.resident(widowId[0]).family.partner() == null, "record must stay cleared after the restore sync");
                    b2.discard();
                }
                check(!st.pendingWidowed.contains(widowId[0]), "pending widowed entry must be consumed");
                st.removeResident(widowId[0]);
                log("N75 (g) widowed away partner fix-up OK");
            });

            // ---- (e) season notifications: autumn tip, warning one day before winter, winter tip, join action bar ----
            ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
            ctx.setScreen(() -> null);                      // the hiring in (g1) left the Town Hall screen open
            sp.getServer().runCommand("time set 463000");   // day 19 = autumn day 6
            ctx.waitTicks(30);
            sp.getServer().runCommand("time set 487000");   // day 20 = autumn day 7 -> one day before winter
            ctx.waitTicks(30);
            sp.getServer().runCommand("time set 505000");   // day 21 = winter day 1
            ctx.waitTicks(30);
            String chat = chatText(ctx);
            check(chat.contains("Зима близко"), "chat must contain the warning one day before winter: " + chat.replace('\n', '|'));
            check(chat.contains("до зимы 1 день"), "warning must say 1 day is left");
            check(chat.contains("посевы под открытым небом не растут"), "chat must contain the winter tip: " + chat.replace('\n', '|'));
            sp.getServer().runOnServer(server -> Seasons.announceJoin(player(server)));
            ctx.waitTicks(5);
            String bar = overlayText(ctx);
            check(bar.contains("Сезон: Зима, день 1 из 7"), "join action bar must name the season and day, got '" + bar + "'");
            log("N75 (e) notifications OK, action bar='" + bar + "'");

            // ---- (b) winter: SNOW on both sides, vanilla elsewhere, water does not freeze ----
            sp.getServer().runCommand("time set 532000");   // winter day 2
            sp.getServer().runCommand("weather clear");
            ctx.waitTicks(40);
            final BlockPos pond = O.offset(-12, -1, 14);
            final boolean[] biomeOk = {false};
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Biome biome = sl.getBiome(O).value();
                log("N75 biome at origin = " + sl.getBiome(O).unwrapKey().map(k -> k.identifier().toString()).orElse("?")
                        + " base temp " + biome.getBaseTemperature() + " precipitation=" + biome.hasPrecipitation());
                check(SeasonHooks.serverWinter() && Seasons.season(sl) == Seasons.Season.WINTER, "server must be in winter");
                check(biome.hasPrecipitation(), "the test biome must have precipitation");
                biomeOk[0] = biome.hasPrecipitation();
                Biome.Precipitation winterP = biome.getPrecipitationAt(O, sl.getSeaLevel());
                check(winterP == Biome.Precipitation.SNOW, "winter precipitation on the server thread must be SNOW, is " + winterP);
                if (biome.getBaseTemperature() >= 0.3f && biome.getBaseTemperature() <= 0.9f) {
                    Biome.Precipitation[] other = new Biome.Precipitation[1];
                    Thread t = new Thread(() -> other[0] = biome.getPrecipitationAt(O, sl.getSeaLevel()), "worldgen-sim");
                    t.start();
                    try {
                        t.join();
                    } catch (InterruptedException ignored) {
                    }
                    check(other[0] == Biome.Precipitation.RAIN, "a worker (worldgen) thread must see vanilla RAIN, saw " + other[0]);
                }
                sl.setBlock(pond, Blocks.WATER.defaultBlockState(), 3);
                check(!biome.shouldFreeze(sl, pond), "winter must not freeze plain water (vanilla temperature)");
            });
            if (biomeOk[0]) {
                Biome.Precipitation clientP = ctx.computeOnClient(mc -> mc.level.getBiome(O).value().getPrecipitationAt(O, mc.level.getSeaLevel()));
                check(clientP == Biome.Precipitation.SNOW, "winter precipitation on the client thread must be SNOW, is " + clientP);
            }
            log("N75 (b) winter precipitation OK");

            // ---- (c) snowfall start + settlement boost ----
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                sl.getGameRules().set(GameRules.ADVANCE_WEATHER, false, server);
                check(!WinterWeather.startSnow(sl), "no snowfall may be started while advance_weather is false");
                sl.getGameRules().set(GameRules.ADVANCE_WEATHER, true, server);
            });
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                check(WinterWeather.startSnow(sl), "snowfall must start in clear winter weather");
                var wd = sl.getWeatherData();
                check(wd.isRaining() && !wd.isThundering(), "snowfall must be rain without thunder");
                check(wd.getRainTime() >= Balance.WINTER_SNOW_MIN_TICKS && wd.getRainTime() <= Balance.WINTER_SNOW_MAX_TICKS,
                        "snowfall duration out of range: " + wd.getRainTime());
                check(!WinterWeather.startSnow(sl), "a second snowfall must not be started while it already rains");
            });
            ctx.waitTicks(60);
            final int[] before = new int[2];
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                check(sl.isRaining(), "it must be raining/snowing now");
                int[] c0 = countSnow(sl);
                before[0] = c0[0];
                // the real per-second boost, repeated like 8 seconds of play with the default rate
                int placed = 0;
                for (int i = 0; i < 40; i++) placed += WinterWeather.boostSettlement(sl, st);
                int[] c1 = countSnow(sl);
                check(placed > 0, "the boost must place snow layers (placed=" + placed + ")");
                check(c1[0] > c0[0] || c1[1] > c0[1], "snow layers must appear around the settlement: " + c0[0] + " -> " + c1[0]);
                log("N75 (c) boost placed=" + placed + " snowy columns " + c0[0] + " -> " + c1[0] + " layers " + c0[1] + " -> " + c1[1]);
            });
            // the same code at the visual rate, then the screenshot of the snowing village
            Balance.WINTER_SNOW_COLUMNS_PER_SECOND = 700;
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                for (int i = 0; i < 12; i++) WinterWeather.boostSettlement(sl, st);
                moveToView(player(server), sl);
            });
            Balance.WINTER_SNOW_COLUMNS_PER_SECOND = savedBoost;
            sp.getConnection().waitForChunksRender();
            ctx.waitTicks(60);
            ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
            ctx.takeScreenshot("hh_n75_01_winter_snow");
            final int[] peak = new int[2];
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                Settlement st = town(server);
                int[] c = countSnow(sl);
                peak[0] = c[0];
                peak[1] = c[1];
                check(c[0] >= 100, "the snowy village must have at least 100 snowy columns, has " + c[0]);
                // never on top of settlement blocks, never under a roof
                for (int dx = -14; dx <= 22; dx++) {
                    for (int dz = -10; dz <= 22; dz++) {
                        BlockPos g = O.offset(dx, -1, dz);
                        BlockState gs = sl.getBlockState(g);
                        BlockState above = sl.getBlockState(g.above());
                        if (above.is(Blocks.SNOW) && !sl.canSeeSky(g.above())) fail("snow under a roof at " + g.above());
                        if (above.is(Blocks.SNOW) && (gs.hasBlockEntity() || gs.getBlock().getClass().getName().startsWith("io.github.operagtx"))) {
                            fail("snow on a settlement block " + gs.getBlock() + " at " + g);
                        }
                    }
                }
                log("N75 (c) snow village: " + c[0] + " columns, " + c[1] + " layers; max layers per column <= 2 expected");
            });

            // ---- (d) spring melts the snow again ----
            sp.getServer().runCommand("weather clear");
            sp.getServer().runCommand("time set 697000");   // day 29 = spring day 2
            Balance.SPRING_MELT_COLUMNS_PER_SECOND = 2000;  // test acceleration: the default 24/s needs a game day
            ctx.waitTicks(420);
            Balance.SPRING_MELT_COLUMNS_PER_SECOND = savedMelt;
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                check(Seasons.season(sl) == Seasons.Season.SPRING, "must be spring now");
                check(!SeasonHooks.serverWinter(), "the winter flag must be off in spring");
                Biome biome = sl.getBiome(O).value();
                check(biome.getPrecipitationAt(O, sl.getSeaLevel()) == Biome.Precipitation.RAIN, "spring precipitation must be vanilla RAIN");
                int[] c = countSnow(sl);
                log("N75 (d) snowy columns " + peak[0] + " -> " + c[0] + " (layers " + peak[1] + " -> " + c[1] + ")");
                check(c[0] <= Math.max(3, peak[0] / 20), "spring melt must remove the snow, " + c[0] + " of " + peak[0] + " columns are left");
            });
            sp.getConnection().waitForChunksRender();
            ctx.waitTicks(20);
            ctx.takeScreenshot("hh_n75_02_spring_melt");
        } finally {
            Balance.WINTER_SNOW_COLUMNS_PER_SECOND = savedBoost;
            Balance.SPRING_MELT_COLUMNS_PER_SECOND = savedMelt;
            sp.getServer().runOnServer(server -> server.overworld().getGameRules().set(GameRules.ADVANCE_WEATHER, true, server));
            TestKit.setLang(ctx, "en_us");
        }

        log("N75 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) {
            throw new AssertionError("WaveN75Test failed: " + FAILS);
        }
    }
}
