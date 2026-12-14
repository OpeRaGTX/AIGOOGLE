package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import io.github.operagtx.hearthholm.client.screen.TournamentScreen;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.perf.ServerConfig;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.auction.Auction;
import io.github.operagtx.hearthholm.town.auction.AuctionState;
import io.github.operagtx.hearthholm.town.kingdom.KingdomNews;
import io.github.operagtx.hearthholm.town.tournament.Tournament;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import java.util.*;
import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/** TRN1: the arena, sign up, countdown, teleport, knock-out at 1 HP, time limit, draw, stakes, home again, save. */
final class WaveTRN1Test {
    static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError("TRN1 FAIL " + msg);
        log("TRN1 ok " + msg);
    }

    static boolean news(MinecraftServer s, String key) {
        return KingdomNews.get(s).recent().stream().anyMatch(r -> r.text().getContents() instanceof TranslatableContents t
                && t.getKey().equals("kingdom.hearthholm." + key));
    }

    static UUID FOE = UUID.nameUUIDFromBytes("trn-foe".getBytes());
    static BlockPos RIVAL;

    static FakePlayer foe(ServerLevel l) { return new FakePlayer(l, new GameProfile(FOE, "Challenger")); }

    static SettlerEntity add(ServerLevel l, Settlement st, int idx, io.github.operagtx.hearthholm.core.Profession prof, BlockPos at) {
        WaveWAR1Test.resident(l, st, idx, prof, at);
        var e = (SettlerEntity) l.getEntity(st.residents.getLast().uuid);
        if (prof.isCombat()) e.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        return e;
    }

    /** The test town gets 3 warriors and a healer, a rival town 3 warriors; an arena 13 x 7 with a stone floor; the table. */
    static void setup(MinecraftServer s, List<UUID> ours, List<UUID> theirs) {
        ServerLevel l = s.overworld();
        var p = player(s);
        if (!s.getPlayerList().isOp(p.nameAndId())) s.getPlayerList().op(p.nameAndId());
        var st = town(s);
        BlockPos home = O.offset(6, 0, 6);
        for (int i = 0; i < 3; i++) ours.add(add(l, st, 40 + i, Professions.WARRIOR, home.offset(i, 0, 0)).getUUID());
        ours.add(add(l, st, 43, Professions.HEALER, home.offset(3, 0, 0)).getUUID());
        RIVAL = O.offset(140, 0, 0);
        RIVAL = new BlockPos(RIVAL.getX(), l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, RIVAL.getX(), RIVAL.getZ()), RIVAL.getZ());
        var rival = SettlementManager.get(s).create(FOE, "Challenger", l.dimension(), RIVAL);
        rival.name = "Ironvale";
        for (int i = 0; i < 3; i++) theirs.add(add(l, rival, 24 + i, Professions.WARRIOR, RIVAL.offset(i, 0, 2)).getUUID());

        BlockPos lo = O.offset(-34, 0, 24);
        int y = l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, lo.getX(), lo.getZ());
        lo = new BlockPos(lo.getX(), y, lo.getZ());
        for (int x = -1; x <= 13; x++) for (int z = -1; z <= 7; z++) {
            l.setBlock(lo.offset(x, -1, z), (x == -1 || x == 13 || z == -1 || z == 7) ? Blocks.SPRUCE_PLANKS.defaultBlockState()
                    : (x + z) % 2 == 0 ? Blocks.SMOOTH_STONE.defaultBlockState() : Blocks.STONE_BRICKS.defaultBlockState(), 3);
            for (int h = 0; h < 5; h++) l.setBlock(lo.offset(x, h, z), Blocks.AIR.defaultBlockState(), 3);
            if (x == -1 || x == 13 || z == -1 || z == 7) l.setBlock(lo.offset(x, 0, z), Blocks.SPRUCE_FENCE.defaultBlockState(), 3);
        }
        var t = Tournament.get(s);
        p.teleportTo(l, lo.getX() + .5, lo.getY(), lo.getZ() + .5, Set.of(), 0, 0, false);
        t.corner(p, 1);
        p.teleportTo(l, lo.getX() + 12.5, lo.getY(), lo.getZ() + 6.5, Set.of(), 0, 0, false);
        t.corner(p, 2);
        BlockPos table = lo.offset(6, 0, -3);
        l.setBlock(table.below(), Blocks.OAK_PLANKS.defaultBlockState(), 3);
        l.setBlock(table, Blocks.AIR.defaultBlockState(), 3);
        p.teleportTo(l, table.getX() + .5, table.getY(), table.getZ() - 1.5, Set.of(), 0, 20, false);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModBlocks.TOURNAMENT_TABLE));
        p.gameMode.useItemOn(p, l, p.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(table.below()).add(0, .5, 0), Direction.UP, table.below(), false));
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        check(l.getBlockState(table).is(ModBlocks.TOURNAMENT_TABLE) && t.table != null, "operator places the table");
        check(t.arenaSet(), "arena set");
        // money
        var market = new Auction(s);
        var f = foe(l);
        for (int i = 0; i < 4; i++) {
            p.getInventory().setItem(8, new ItemStack(ModItems.HEARTH_MARK, 64)); market.deposit(p, 64);
            f.getInventory().setItem(8, new ItemStack(ModItems.HEARTH_MARK, 64)); market.deposit(f, 64);
        }
        ServerConfig.tournamentCountdown = 12;
        ServerConfig.tournamentFight = 40;
        ServerConfig.tournamentWait = 600;
    }

    static int phase(TestSingleplayerContext sp) {
        int[] ph = new int[1];
        sp.getServer().runOnServer(s -> ph[0] = Tournament.get(s).phase);
        return ph[0];
    }

    /** Waits until the tournament reaches {@code want} (or passes it to IDLE); returns the seconds waited. */
    static int waitPhase(ClientGameTestContext ctx, TestSingleplayerContext sp, int want, int max) {
        for (int i = 0; i < max * 2; i++) {
            if (phase(sp) == want) return i / 2;
            ctx.waitTicks(10);
        }
        throw new AssertionError("TRN1 FAIL phase " + want + " not reached (now " + phase(sp) + ")");
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        List<UUID> ours = new ArrayList<>(), theirs = new ArrayList<>();
        final long[] acc = new long[4];
        final Vec3[] homes = new Vec3[2];
        final UUID[] foeId = new UUID[1];
        sp.getServer().runOnServer(s -> {
            topUp(s, 2);
            BlockPos r = O.offset(140, 0, 0);
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) s.overworld().setChunkForced((r.getX() >> 4) + dx, (r.getZ() >> 4) + dz, true);
        });
        ctx.waitTicks(60);
        sp.getServer().runOnServer(s -> {
            setup(s, ours, theirs);
            var l = s.overworld();
            var p = player(s);
            var f = foe(l);
            var a = AuctionState.get(s);
            // validation
            check("err_stake".equals(Tournament.announce(p, 1, 0, false, List.of())), "a stake is needed");
            check("err_format".equals(Tournament.announce(p, 4, 10, false, List.of())), "format 4x4");
            check("err_town".equals(Tournament.announce(new FakePlayer(l, new GameProfile(UUID.randomUUID(), "Nobody")), 1, 10, false, List.of())), "no town");
            acc[0] = a.balance(p.getUUID()); acc[1] = a.balance(FOE);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND, 5));
            check(Tournament.announce(p, 1, 30, true, List.of(ours.get(0))) == null, "1x1 announced");
            var t = Tournament.get(s);
            check(t.phase == Tournament.OPEN && t.sides[0].fighters.equals(List.of(ours.get(0))) && p.getMainHandItem().isEmpty()
                    && t.sides[0].items.getCount() == 5 && a.frozen(p.getUUID()) == 30, "stake held, fighter picked");
            check(news(s, "tournament_open"), "news: challenge");
            check("err_busy".equals(Tournament.announce(p, 1, 30, false, List.of())), "one match at a time");
            check("err_own".equals(Tournament.join(p, List.of())), "own town cannot accept");
            f.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.EMERALD, 5));
            check("err_same".equals(Tournament.join(f, List.of())), "the same items are needed");
            f.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND, 7));
            check(Tournament.join(f, List.of()) == null, "challenge accepted");
            check(t.phase == Tournament.COUNTDOWN && f.getMainHandItem().getCount() == 2 && t.sides[1].fighters.size() == 1
                    && a.frozen(FOE) == 30, "same stake from the challenger");
            check(news(s, "tournament_set"), "news: match set");
            // the challenger's fighter is weak, ours carries a sword worth checking
            var mine = (SettlerEntity) l.getEntity(ours.get(0));
            var foeF = (SettlerEntity) l.getEntity(t.sides[1].fighters.getFirst());
            foeId[0] = foeF.getUUID();
            mine.getMainHandItem().setDamageValue(3);
            foeF.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            Tournament.get(s).bets.clear();
        });
        ctx.waitTicks(80);   // 12 s countdown: teleport 10 s before the start
        sp.getServer().runOnServer(s -> {
            var t = Tournament.get(s);
            var l = s.overworld();
            check(t.placed && t.phase == Tournament.COUNTDOWN, "teams on the arena before the start");
            // settlers stroll during the countdown: home is where each stood when teleported
            homes[0] = net.minecraft.world.phys.Vec3.atBottomCenterOf(t.homeOf(ours.get(0)));
            homes[1] = net.minecraft.world.phys.Vec3.atBottomCenterOf(t.homeOf(foeId[0]));
            var box = t.box();
            for (var side : t.sides) for (UUID id : side.fighters) {
                var e = (SettlerEntity) l.getEntity(id);
                check(e != null && box.inflate(1).contains(e.position()) && Tournament.fighter(e), "fighter in the arena " + id);
            }
            var foeF = (SettlerEntity) l.getEntity(t.sides[1].fighters.getFirst());
            float hp = foeF.getHealth();
            foeF.hurtServer(l, l.damageSources().playerAttack(player(s)), 5f);
            check(foeF.getHealth() == hp, "no damage before the start, none from players");
            foeF.setHealth(14f);
            foeF.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            var ops = s.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var tag = Tournament.CODEC.encodeStart(ops, t).getOrThrow();
            var back = Tournament.CODEC.parse(ops, tag).getOrThrow();
            check(back.phase == Tournament.COUNTDOWN && back.placed && back.sides[0].fighters.equals(t.sides[0].fighters)
                    && back.sides[1].items.getCount() == 5 && back.arenaSet() && back.deadline == t.deadline, "saved on the arena");
        });
        int waited = waitPhase(ctx, sp, Tournament.FIGHT, 20);
        log("TRN1 fight started after " + waited + " s");
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> { mc.setScreenAndShow(null); mc.gui.hud.getChat().clearMessages(true); mc.gui.hud.clearTitles(); });
        sp.getServer().runOnServer(s -> {
            var t = Tournament.get(s);
            var p = player(s);
            var box = t.box();
            p.teleportTo(s.overworld(), box.getCenter().x, box.minY + 3, box.maxZ + 4, Set.of(), 180f, 30f, false);
        });
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_trn1_fight");
        for (int i = 0; i < 3 && phase(sp) == Tournament.FIGHT; i++) {
            sp.getServer().runOnServer(s -> {
                var t = Tournament.get(s);
                for (var side : t.sides) for (UUID id : side.fighters) {
                    var e = (SettlerEntity) s.overworld().getEntity(id);
                    if (e != null) log("TRN1 DIAG " + e.getName().getString() + " hp=" + e.getHealth() + " target=" + (e.getTarget() == null ? "-" : e.getTarget().getName().getString())
                            + " d=" + (e.getTarget() == null ? 0 : (int) e.distanceTo(e.getTarget())) + " nav=" + e.getNavigation().isInProgress() + " noAi=" + e.isNoAi());
                }
            });
            ctx.waitTicks(40);
        }
        int fight = waitPhase(ctx, sp, Tournament.IDLE, 45);
        log("TRN1 fight lasted " + fight + " s");
        sp.getServer().runOnServer(s -> {
            var l = s.overworld();
            var a = AuctionState.get(s);
            var p = player(s);
            check(news(s, "tournament_win"), "won by knock-out (not on time)");
            var mine = (SettlerEntity) l.getEntity(ours.get(0));
            var foeF = (SettlerEntity) l.getEntity(foeId[0]);
            var box = Tournament.get(s).box();
            check(mine != null && mine.isAlive() && !Tournament.fighter(mine) && !box.contains(mine.position())
                    && mine.position().distanceTo(homes[0]) < 10, "our fighter home " + (mine == null ? "null" : mine.isAlive() + " " + Tournament.fighter(mine) + " " + box.contains(mine.position()) + " " + mine.position() + " vs " + homes[0]));
            check(foeF != null && foeF.isAlive() && !Tournament.fighter(foeF) && foeF.position().distanceTo(homes[1]) < 10,
                    "knocked-out fighter alive and home " + (foeF == null ? "null" : foeF.isAlive() + " " + Tournament.fighter(foeF) + " " + foeF.position() + " vs " + homes[1]));
            check(foeF.getHealth() == foeF.getMaxHealth(), "healed at home");
            check(mine.getMainHandItem().getDamageValue() == 3, "no wear on the sword (" + mine.getMainHandItem().getDamageValue() + ")");
            check(a.balance(p.getUUID()) == acc[0] + 30 && a.frozen(p.getUUID()) == 0 && a.balance(FOE) == acc[1] - 30 && a.frozen(FOE) == 0,
                    "winner takes both mark stakes");
            check(a.mail(p.getUUID()).stream().filter(x -> x.is(Items.DIAMOND)).mapToInt(ItemStack::getCount).sum() == 10, "both item stakes in the mailbox");
            check(Tournament.get(s).last.contains("New") || !Tournament.get(s).last.isEmpty(), "last result kept");
        });

        // 2x2 decided on time: one rival knocked out, nobody moves
        sp.getServer().runOnServer(s -> {
            ServerConfig.tournamentCountdown = 11;
            ServerConfig.tournamentFight = 10;
            var p = player(s);
            var f = foe(s.overworld());
            check(Tournament.announce(p, 2, 10, false, List.of()) == null, "2x2 announced");
            check(Tournament.join(f, List.of()) == null, "2x2 accepted");
            check(Tournament.get(s).sides[0].fighters.size() == 2 && Tournament.get(s).sides[1].fighters.size() == 2, "two each");
        });
        waitPhase(ctx, sp, Tournament.FIGHT, 20);
        sp.getServer().runOnServer(s -> {
            var t = Tournament.get(s);
            var l = s.overworld();
            for (var side : t.sides) for (UUID id : side.fighters) ((SettlerEntity) l.getEntity(id)).setNoAi(true);
            var a1 = (SettlerEntity) l.getEntity(t.sides[0].fighters.get(0));
            var a2 = (SettlerEntity) l.getEntity(t.sides[0].fighters.get(1));
            var b1 = (SettlerEntity) l.getEntity(t.sides[1].fighters.get(0));
            float hp = a2.getHealth();
            a2.hurtServer(l, l.damageSources().mobAttack(a1), 3f);
            check(a2.getHealth() == hp, "no friendly fire");
            b1.setInvulnerableTime(0);
            b1.hurtServer(l, l.damageSources().mobAttack(a1), 500f);
            check(b1.isAlive() && b1.getHealth() == 1f && Tournament.out(b1), "deadly blow = knocked out with 1 HP");
            b1.setInvulnerableTime(0);
            b1.hurtServer(l, l.damageSources().mobAttack(a2), 5f);
            check(b1.isAlive() && b1.getHealth() == 1f, "a knocked-out fighter takes no more blows");
            check(t.phase == Tournament.FIGHT, "fight goes on with 2 against 1");
        });
        waitPhase(ctx, sp, Tournament.IDLE, 20);
        sp.getServer().runOnServer(s -> {
            check(news(s, "tournament_win_time"), "time limit: more fighters standing wins");
            var l = s.overworld();
            for (UUID id : ours) { var e = (SettlerEntity) l.getEntity(id); if (e != null) e.setNoAi(false); }
            for (var e : l.getEntitiesOfClass(SettlerEntity.class, new net.minecraft.world.phys.AABB(RIVAL).inflate(8))) e.setNoAi(false);
            var p = player(s);
            var f = foe(l);
            ServerConfig.tournamentFight = 10;
            acc[0] = AuctionState.get(s).balance(p.getUUID()); acc[1] = AuctionState.get(s).balance(FOE);
            check(Tournament.announce(p, 1, 20, false, List.of()) == null && Tournament.join(f, List.of()) == null, "1x1 for a draw");
        });
        waitPhase(ctx, sp, Tournament.FIGHT, 20);
        sp.getServer().runOnServer(s -> {
            var t = Tournament.get(s);
            var l = s.overworld();
            for (var side : t.sides) for (UUID id : side.fighters) { var e = (SettlerEntity) l.getEntity(id); e.setNoAi(true); e.setHealth(e.getMaxHealth()); }
        });
        waitPhase(ctx, sp, Tournament.IDLE, 20);
        sp.getServer().runOnServer(s -> {
            var a = AuctionState.get(s);
            check(news(s, "tournament_draw"), "equal teams on time: draw");
            check(a.balance(player(s).getUUID()) == acc[0] && a.balance(FOE) == acc[1] && a.frozen(FOE) == 0, "draw: stakes back");
            var l = s.overworld();
            for (var e : l.getEntitiesOfClass(SettlerEntity.class, new net.minecraft.world.phys.AABB(O).inflate(200))) {
                if (e.isNoAi() && (ours.contains(e.getUUID()) || theirs.contains(e.getUUID()) || Objects.equals(e.settlementId(), town(s).id))) e.setNoAi(false);
                check(!Tournament.fighter(e), "no fighter flag left " + e.getName().getString());
            }
            // open challenge expires, withdraw, arena protection
            var p = player(s);
            check(Tournament.announce(p, 1, 5, false, List.of()) == null && Tournament.withdraw(p) == null
                    && Tournament.get(s).phase == Tournament.IDLE && a.frozen(p.getUUID()) == 0, "withdraw refunds");
            var t = Tournament.get(s);
            BlockPos inside = BlockPos.containing(t.box().getCenter());
            check(WaveTRN1Test.mayBuild(s, p, inside), "operator builds");
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            s.getPlayerList().deop(p.nameAndId());
            check(!WaveTRN1Test.mayBuild(s, p, inside), "players cannot build on the arena");
            check(WaveTRN1Test.mayBuild(s, p, inside.offset(40, 0, 0)), "outside is fine");
            s.getPlayerList().op(p.nameAndId());
            p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            Tournament.get(s).bets.clear();
            io.github.operagtx.hearthholm.town.tournament.TournamentNet.send(p, "");
        });
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            check(mc.gui.screen() instanceof TournamentScreen, "tournament screen");
            mc.gui.hud.getChat().clearMessages(true);
        });
        ctx.waitTicks(3);
        ctx.takeScreenshot("hh_trn1_table");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        sp.getServer().runOnServer(s -> {
            ServerConfig.tournamentCountdown = 300; ServerConfig.tournamentFight = 300; ServerConfig.tournamentWait = 1800;
        });
        log("TRN1 RESULT: fails=0");
    }

    static boolean mayBuild(MinecraftServer s, net.minecraft.world.entity.player.Player p, BlockPos pos) {
        try {
            var m = Tournament.class.getDeclaredMethod("mayBuild", net.minecraft.world.level.Level.class, net.minecraft.world.entity.player.Player.class, BlockPos.class);
            m.setAccessible(true);
            return (boolean) m.invoke(null, s.overworld(), p, pos);
        } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
    }
}
