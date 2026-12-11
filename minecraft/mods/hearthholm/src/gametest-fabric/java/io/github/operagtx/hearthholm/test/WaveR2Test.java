package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.jobs.GuardJob;
import io.github.operagtx.hearthholm.entity.ai.jobs.HerderJob;
import io.github.operagtx.hearthholm.party.Party;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.zone.WorkZone;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave R2 «Outings»: the "With me!" button (a miner who lights, carries and digs; fighters join the party), the herder hunting
 * wild game in the second half of the shift (never pen animals, babies, named ones, never the last two of a herd), the guard
 * lighting dark spots of the town.
 */
final class WaveR2Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveR2Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("R2 FAIL: " + m);
        }
    }

    private static SettlerEntity adult(ServerLevel sl, Settlement st, int nameIdx, BlockPos pos, io.github.operagtx.hearthholm.core.Profession prof) {
        SettlerProfile profile = new SettlerProfile(nameIdx, nameIdx % 2 == 0, Appearance.PRESETS.get(nameIdx % Appearance.PRESETS.size()).pack(),
                List.of(6, 5, 6, 5, 7), List.of(Hearthholm.id("hardworking")), false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setFamily(FamilyData.adult(SettlementService.day(sl)));
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.family = e.family();
        st.residents.add(rec);
        e.syncRecord();
        e.setProfession(prof);
        return e;
    }

    /** Flat open ground: dirt at y-1, air above, relative to O. */
    private static void pad(ServerLevel l, int x0, int z0, int x1, int z1) {
        for (int x = x0; x <= x1; x++)
            for (int z = z0; z <= z1; z++) {
                l.setBlock(O.offset(x, -2, z), Blocks.DIRT.defaultBlockState(), 3);
                l.setBlock(O.offset(x, -1, z), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                for (int y = 0; y <= 5; y++) l.setBlock(O.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
            }
    }

    /** A sealed dark stone room (a pretend mine gallery), interior x0+1..x1-1, y 0..3. */
    private static void cave(ServerLevel l, int x0, int z0, int x1, int z1) {
        BlockState stone = Blocks.STONE.defaultBlockState();
        for (int x = x0; x <= x1; x++)
            for (int z = z0; z <= z1; z++)
                for (int y = -1; y <= 4; y++) {
                    boolean shell = y == -1 || y == 4 || x == x0 || x == x1 || z == z0 || z == z1;
                    l.setBlock(O.offset(x, y, z), shell ? stone : Blocks.AIR.defaultBlockState(), 3);
                }
    }

    private static <T extends Animal> T animal(ServerLevel l, net.minecraft.world.entity.EntityType<T> type, BlockPos at) {
        T a = type.create(l, EntitySpawnReason.NATURAL);
        a.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        a.setPersistenceRequired();
        l.addFreshEntity(a);
        return a;
    }

    private static void look(ServerPlayer p, double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x, dy = ty - y, dz = tz - z;
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        p.teleportTo(p.level(), x, y, z, Set.of(), yaw, pitch, false);
    }

    private static boolean alive(ServerLevel l, UUID id) {
        return l.getEntity(id) instanceof Animal a && a.isAlive();
    }

    private static int loot(net.minecraft.server.MinecraftServer s, @org.jetbrains.annotations.Nullable SettlerEntity h) {
        java.util.function.Predicate<ItemStack> p = x -> x.is(Items.BEEF) || x.is(Items.PORKCHOP) || x.is(Items.LEATHER);
        int n = io.github.operagtx.hearthholm.settlement.Storage.count(io.github.operagtx.hearthholm.settlement.Storage.resolve(s.overworld(), town(s).storagePositions()), p);
        return n + (h == null ? 0 : h.count(p));
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("R2 TEST START");
        TestKit.setWindow(ctx, 854, 480);
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 6000");   // second half of the workday: hunting time
        int cd0 = Balance.HUNT_COOLDOWN_TICKS, tcd0 = Balance.GUARD_TORCH_COOLDOWN_TICKS;
        Balance.HUNT_COOLDOWN_TICKS = 100;   // test pace: a second (forbidden) hunt would show up quickly
        Balance.GUARD_TORCH_COOLDOWN_TICKS = 60;
        final UUID[] ids = new UUID[8];      // miner, herder, guard, carpenter
        final UUID[] game = new UUID[8];     // pen cow, wild cows x3, baby cow, named cow, lone pig
        final BlockPos[] at = new BlockPos[4];   // ore, loot spot, pen marker

        // ---- 0. the "With me!" button: who may come along ---------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            ServerPlayer p = player(s);
            log("R2 town radius=" + st.radius() + " center=" + st.center + " O=" + O);
            cave(l, 20, -28, 28, -20);
            at[0] = O.offset(20, 1, -24);
            l.setBlock(at[0], Blocks.IRON_ORE.defaultBlockState(), 3);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(l, O.getX() + 24.5, O.getY(), O.getZ() - 23.5, Set.of(), 90f, 0f, false);

            SettlerEntity miner = adult(l, st, 41, O.offset(25, 0, -22), Professions.MINER);
            miner.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.STONE_PICKAXE));
            miner.store(new ItemStack(Items.TORCH, 4));
            ids[0] = miner.getUUID();
            SettlerEntity carpenter = adult(l, st, 42, BENCH.south(2), Professions.CARPENTER);
            ids[3] = carpenter.getUUID();
            check(Party.canCompanion(miner) && !Party.canCompanion(carpenter), "miners and fighters may come along, a carpenter may not");
            check("companion_cannot".equals(Party.companion(p, carpenter)), "the carpenter stays home");
            String r = Party.companion(p, miner);
            check("companion_miner".equals(r) && p.getUUID().equals(miner.partyOwner()), "the miner joins: " + r);
            check(Component.translatable("gui.hearthholm.companion").getString().length() > 0, "button label");
        });

        // ---- 1. the miner in a dark gallery: torch, loot, ore -------------------------------------------------------------
        ctx.waitTicks(40);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            at[1] = O.offset(22, 0, -26);
            ItemEntity loot = new ItemEntity(l, at[1].getX() + 0.5, at[1].getY() + 0.2, at[1].getZ() + 0.5, new ItemStack(Items.RAW_COPPER, 3));
            loot.setNoPickUpDelay();
            loot.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);   // no random toss towards the player
            l.addFreshEntity(loot);
        });
        boolean torch = false, carried = false, dug = false;
        final int[] snap = new int[8];
        for (int i = 0; i < 60 && !(torch && carried && dug); i++) {   // up to 1200 ticks
            ctx.waitTicks(20);
            final int tick = i;
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Settlement st = town(s);
                SettlerEntity m = l.getEntity(ids[0]) instanceof SettlerEntity e ? e : null;
                snap[0] = st.stats.getOrDefault("companion_torch", 0);
                snap[1] = m == null ? 0 : m.count(x -> x.is(Items.RAW_COPPER));
                snap[2] = st.stats.getOrDefault("companion_ore", 0);
                snap[3] = l.getBlockState(at[0]).is(Blocks.IRON_ORE) ? 1 : 0;
                snap[4] = m != null && m.inParty() ? 1 : 0;
                if (tick % 3 == 0 && m != null) log("R2 miner t=" + tick + " torches=" + snap[0] + " copper=" + snap[1] + " ore=" + snap[2]
                        + " oreBlock=" + snap[3] + " party=" + snap[4] + " status=" + m.status().getString() + " at=" + m.blockPosition()
                        + " loot=" + l.getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(at[1]).inflate(12), x -> true).stream()
                                .map(x -> x.getItem() + "@" + x.blockPosition() + (x.hasPickUpDelay() ? " delay" : "")).toList()
                        + " player=" + player(s).blockPosition() + " target=" + m.getTarget() + " free=" + m.freeSlots());
            });
            torch = snap[0] > 0;
            carried = snap[1] >= 3;
            dug = snap[2] > 0 && snap[3] == 0;
        }
        log("R2 miner results: torch=" + torch + " carried=" + carried + " dug=" + dug);
        sp.getServer().runOnServer(s -> log("R2 player copper=" + player(s).getInventory().countItem(Items.RAW_COPPER)));
        check(torch, "the miner lights the dark gallery with a torch");
        check(carried, "the miner picks up loot into the backpack");
        check(dug, "the miner digs the ore it sees");
        check(snap[4] == 1, "the miner is still with the player");
        sp.getServer().runOnServer(s -> {
            SettlerEntity m = s.overworld().getEntity(ids[0]) instanceof SettlerEntity e ? e : null;
            double tx = m != null ? m.getX() : O.getX() + 24.5, tz = m != null ? m.getZ() : O.getZ() - 24.5;
            look(player(s), O.getX() + 27.3, O.getY(), O.getZ() - 21.3, tx, O.getY() + 1.0, tz);
        });
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> {
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
        });
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_r2_miner");

        // ---- 2. hurt miner walks home on its own; release by the button ------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            if (s.overworld().getEntity(ids[0]) instanceof SettlerEntity m) m.setHealth(m.getMaxHealth() * 0.2f);
        });
        ctx.waitTicks(40);
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            SettlerEntity m = s.overworld().getEntity(ids[0]) instanceof SettlerEntity e ? e : null;
            check(m != null && !m.inParty(), "a badly hurt miner leaves the party and walks home");
            if (m != null) {
                m.setHealth(m.getMaxHealth());
                check("companion_miner".equals(Party.companion(p, m)), "the miner can be taken again");
                check("companion_released".equals(Party.companion(p, m)) && !m.inParty(), "the button releases the miner");
            }
        });

        // ---- 3. the herder's hunt -----------------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            ServerPlayer p = player(s);
            p.teleportTo(l, O.getX() + 0.5, O.getY() + 1, O.getZ() + 0.5, Set.of(), 0f, 0f, false);
            pad(l, 20, 8, 40, 30);
            for (int x = 21; x <= 27; x++)
                for (int z = 9; z <= 15; z++)
                    if (x == 21 || x == 27 || z == 9 || z == 15) l.setBlock(O.offset(x, 0, z), Blocks.OAK_FENCE.defaultBlockState(), 3);
            at[2] = O.offset(23, 0, 11);
            l.setBlock(at[2], ModBlocks.HERD_MARKER.defaultBlockState(), 3);
            SettlementService.onWorkSitePlaced(l, at[2], p);
            if (l.getBlockEntity(at[2]) instanceof WorkSiteBlockEntity w) {
                WorkZone z = w.zoneForEdit();
                z.setRect(WorkZone.SURFACE, z.cellX(O.getX() + 21), z.cellZ(O.getZ() + 9), z.cellX(O.getX() + 27), z.cellZ(O.getZ() + 15), true);
                w.zoneChanged();
                w.setChanged();
            }
            check(st.sitesOf(io.github.operagtx.hearthholm.worksite.WorkSiteTypes.HERD_ID).stream().anyMatch(r -> r.pos().equals(at[2])), "the pen is a town site");
            game[0] = animal(l, EntityTypes.COW, O.offset(25, 0, 13)).getUUID();
            for (int i = 0; i < 3; i++) game[1 + i] = animal(l, EntityTypes.COW, O.offset(34 + i, 0, 24)).getUUID();
            var baby = animal(l, EntityTypes.COW, O.offset(35, 0, 26));
            baby.setAge(-24000);
            game[4] = baby.getUUID();
            var named = animal(l, EntityTypes.COW, O.offset(33, 0, 26));
            named.setCustomName(Component.literal("Daisy"));
            game[5] = named.getUUID();
            game[6] = animal(l, EntityTypes.PIG, O.offset(38, 0, 18)).getUUID();

            SettlerEntity herder = adult(l, st, 43, O.offset(24, 0, 17), Professions.HERDER);
            herder.store(new ItemStack(Items.IRON_SWORD));
            ids[1] = herder.getUUID();
            Animal prey = HerderJob.prey(l, herder, st);
            check(prey != null && !prey.getUUID().equals(game[0]) && !prey.getUUID().equals(game[4]) && !prey.getUUID().equals(game[5])
                    , "the herder picks a wild adult animal as prey: " + (prey == null ? "none" : prey.getUUID()));
        });
        final int[] loot0 = new int[1];
        sp.getServer().runOnServer(s -> loot0[0] = loot(s, null));
        boolean hunted = false;
        for (int i = 0; i < 150 && !hunted; i++) {   // up to 3000 ticks
            ctx.waitTicks(20);
            final int tick = i;
            sp.getServer().runOnServer(s -> {
                snap[5] = town(s).stats.getOrDefault("hunted", 0);
                if (tick % 5 == 0 && s.overworld().getEntity(ids[1]) instanceof SettlerEntity h)
                    log("R2 herder t=" + tick + " hunted=" + snap[5] + " status=" + h.status().getString() + " at=" + h.blockPosition());
            });
            hunted = snap[5] >= 4;   // all the wild game: three cows and the pig
        }
        ctx.waitTicks(300);   // time for a forbidden hunt on the protected ones
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            int wild = 0;
            for (int i = 1; i <= 3; i++) if (alive(l, game[i])) wild++;
            snap[5] = town(s).stats.getOrDefault("hunted", 0);
            snap[6] = wild;
            SettlerEntity h = l.getEntity(ids[1]) instanceof SettlerEntity e ? e : null;
            int got = loot(s, h) - loot0[0], stored = loot(s, null) - loot0[0];
            List<String> ground = l.getEntitiesOfClass(ItemEntity.class, net.minecraft.world.phys.AABB.encapsulatingFullBlocks(O.offset(20, -2, 8), O.offset(48, 4, 40)),
                    x -> x.getItem().is(Items.BEEF) || x.getItem().is(Items.PORKCHOP) || x.getItem().is(Items.LEATHER)).stream().map(x -> x.getItem().toString()).toList();
            log("R2 hunt loot: warehouse +" + stored + ", warehouse+pockets +" + got + " (beef/pork/leather), herder pockets=" + (h == null ? "-" : h.inventory().getItems().stream().filter(x -> !x.isEmpty()).map(ItemStack::toString).toList())
                    + " left on the ground=" + ground);
            // the catch rides in the pockets until they fill up or the shift ends; then the meat is handed in (not kept as wolf feed)
            check(got >= 4, "the hunt's meat and hides are picked up, warehouse+pockets " + got + ", on the ground " + ground);
            check(h != null && h.brain().job() != null && h.brain().job().shiftEndKeep(h, new ItemStack(Items.BEEF), 0) == 0,
                    "at shift end the meat goes to the warehouse (not kept as wolf feed)");
            log("R2 hunt: hunted=" + snap[5] + " wildLeft=" + wild + " pen=" + alive(l, game[0]) + " baby=" + alive(l, game[4])
                    + " named=" + alive(l, game[5]) + " pig=" + alive(l, game[6]));
            check(alive(l, game[0]), "the pen cow is never hunted");
            check(alive(l, game[4]) && alive(l, game[5]), "babies and named animals are never hunted");
            check(!alive(l, game[6]) && wild == 0, "the herder hunts all the wild game around (no 'last two' rule), cows left " + wild);
        });
        check(hunted && snap[5] == 4, "the herder hunts one animal after another, hunted=" + snap[5]);

        // ---- 3b. no herd stake: the herder hunts all day long, even in the morning -----------------------------------------
        sp.getServer().runCommand("time set 1000");   // first half of the workday
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            l.setBlock(at[2], Blocks.AIR.defaultBlockState(), 3);   // the pen stake is gone
            for (int i = 0; i < 2; i++) animal(l, EntityTypes.COW, O.offset(32 + 2 * i, 0, 22));
            animal(l, EntityTypes.CHICKEN, O.offset(36, 0, 20));
            snap[0] = town(s).stats.getOrDefault("hunted", 0);
        });
        boolean morning = false, roamed = false;
        for (int i = 0; i < 120 && !morning; i++) {   // up to 2400 ticks
            ctx.waitTicks(20);
            final int tick = i;
            final boolean[] seen = new boolean[1];
            sp.getServer().runOnServer(s -> {
                snap[1] = town(s).stats.getOrDefault("hunted", 0);
                if (s.overworld().getEntity(ids[1]) instanceof SettlerEntity h) {
                    String st = h.status().getString();
                    seen[0] = st.equals(Component.translatable("status.hearthholm.hunting_roam").getString()) || st.startsWith("Hunting");
                    if (tick % 5 == 0) log("R2 hunter t=" + tick + " hunted=" + snap[1] + " status=" + st + " at=" + h.blockPosition());
                }
            });
            if (seen[0]) roamed = true;
            morning = snap[1] >= snap[0] + 3;
        }
        log("R2 hunter: hunted " + snap[0] + " -> " + snap[1] + " roamedOrHunting=" + roamed);
        check(morning, "without a herd stake the herder hunts in the morning too, hunted " + snap[0] + " -> " + snap[1]);
        check(roamed, "the herder without a stake shows a hunting status");

        // ---- 4. the guard lights the town ---------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            SettlerEntity guard = adult(l, st, 44, O.offset(3, 0, 12), Professions.GUARD);
            guard.store(new ItemStack(Items.CHARCOAL, 2));
            guard.store(new ItemStack(Items.STICK, 2));
            guard.setShift(SettlerEntity.SHIFT_DAY);   // guards are a night profession; the test runs at noon
            ids[2] = guard.getUUID();
            List<BlockPos> dark = GuardJob.darkSpots(l, guard, st, 3);
            snap[7] = dark.size();
            log("R2 guard dark spots near " + guard.blockPosition() + ": " + dark);
        });
        check(snap[7] > 0, "the town has dark open-air spots near the guard");
        boolean lit = false;
        for (int i = 0; i < 60 && !lit; i++) {   // up to 1200 ticks
            ctx.waitTicks(20);
            final int tick = i;
            sp.getServer().runOnServer(s -> {
                snap[7] = town(s).stats.getOrDefault("guard_torch", 0);
                if (tick % 5 == 0 && s.overworld().getEntity(ids[2]) instanceof SettlerEntity g)
                    log("R2 guard t=" + tick + " torches=" + snap[7] + " status=" + g.status().getString() + " at=" + g.blockPosition());
            });
            lit = snap[7] > 0;
        }
        check(lit, "the guard puts a torch on a dark spot (made from charcoal and a stick)");

        // ---- 5. a fighter joins the party by the button -------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            if (s.overworld().getEntity(ids[2]) instanceof SettlerEntity g) {
                String r = Party.companion(p, g);
                check("companion_fighter".equals(r) && g.inParty(), "a guard joins the party: " + r);
                check("companion_released".equals(Party.companion(p, g)) && !g.inParty(), "and is released again");
            } else check(false, "guard alive");
        });

        Balance.HUNT_COOLDOWN_TICKS = cd0;
        Balance.GUARD_TORCH_COOLDOWN_TICKS = tcd0;
        log("R2 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }
}
