package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.diplomacy.Diplomacy;
import io.github.operagtx.hearthholm.town.diplomacy.DiplomacyState;
import io.github.operagtx.hearthholm.town.protect.Guests;
import io.github.operagtx.hearthholm.town.protect.Protection;
import io.github.operagtx.hearthholm.world.village.NeighbourState;
import io.github.operagtx.hearthholm.world.village.VillageData;
import io.github.operagtx.hearthholm.world.village.VillageKind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * PROT1 (HH_FAST_PROT): another player's town protects its land from the test player outside a raid - no breaking,
 * no placing, no chests, no hitting its animals - while doors still open; an ally may use a crafting table but not a
 * chest; a guest may build but not use the war table; an NPC village is protected until its raid; creative players
 * and one's own town are free; {@code /hearthholm guest} and the town hall's Owners view know the guests.
 */
final class WavePROTTest {
    private final List<String> failures = new ArrayList<>();

    private void check(boolean ok, String label) {
        if (!ok) { failures.add(label); log("PROT FAIL " + label); }
        else log("PROT ok " + label);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        new WavePROTTest().exercise(ctx, sp);
    }

    private static BlockHitResult hit(BlockPos p) {
        return new BlockHitResult(Vec3.atCenterOf(p).add(0, 0.5, 0), Direction.UP, p, false);
    }

    private void exercise(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        sp.getServer().runOnServer(server -> {
            ServerLevel l = server.overworld();
            ServerPlayer p = player(server);
            GameType mode = p.gameMode.getGameModeForPlayer();
            p.setGameMode(GameType.SURVIVAL);
            try {
                BlockPos c0 = O.offset(-110, 0, 0);
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) l.setChunkForced((c0.getX() >> 4) + dx, (c0.getZ() >> 4) + dz, true);
                BlockPos c = new BlockPos(c0.getX(), l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c0.getX(), c0.getZ()), c0.getZ());
                Settlement rival = SettlementManager.get(server).create(UUID.randomUUID(), "Rival", l.dimension(), c);
                BlockPos wall = c.offset(3, 0, 0), chest = c.offset(4, 0, 2), door = c.offset(2, 0, -3), floor = c.offset(5, -1, -1);
                BlockPos table = c.offset(-3, 0, 2), war = c.offset(-3, 0, -2);
                l.setBlock(wall, Blocks.OAK_PLANKS.defaultBlockState(), 3);
                l.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3);
                l.setBlock(door, Blocks.OAK_DOOR.defaultBlockState(), 3);
                l.setBlock(door.above(), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), 3);
                l.setBlock(table, Blocks.CRAFTING_TABLE.defaultBlockState(), 3);
                l.setBlock(war, ModBlocks.WAR_TABLE.defaultBlockState(), 3);
                check(Protection.land(l, p, wall).role() == Protection.Role.STRANGER, "the test player is a stranger in the rival town");

                // ---- a stranger ----
                p.gameMode.destroyBlock(wall);
                check(l.getBlockState(wall).is(Blocks.OAK_PLANKS), "a stranger cannot break a block of another town");
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COBBLESTONE, 4));
                p.gameMode.useItemOn(p, l, p.getMainHandItem(), InteractionHand.MAIN_HAND, hit(floor));
                check(!l.getBlockState(floor.above()).is(Blocks.COBBLESTONE) && p.getMainHandItem().getCount() == 4, "a stranger cannot place a block there");
                p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                p.gameMode.useItemOn(p, l, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit(chest));
                check(p.containerMenu == p.inventoryMenu, "a stranger cannot open a chest");
                p.closeContainer();
                p.gameMode.useItemOn(p, l, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit(door));
                check(l.getBlockState(door).getValue(DoorBlock.OPEN), "a stranger may open a door");
                check(!Protection.mayUse(l, p, table, l.getBlockState(table)), "a stranger may not use the crafting table");
                check(Protection.changesWorld(new ItemStack(Items.WATER_BUCKET)) && Protection.changesWorld(new ItemStack(Items.FLINT_AND_STEEL))
                        && !Protection.changesWorld(new ItemStack(Items.BREAD)), "buckets and flint change the world, bread does not");
                var cow = net.minecraft.world.entity.EntityTypes.COW.create(l, EntitySpawnReason.COMMAND);
                cow.snapTo(c.getX() + 0.5, c.getY(), c.getZ() + 4.5, 0f, 0f);
                l.addFreshEntity(cow);
                float hp = cow.getHealth();
                p.attack(cow);
                check(cow.getHealth() == hp, "a stranger cannot hit the town's cow");
                cow.discard();

                // ---- an ally ----
                Settlement mine = town(server);
                DiplomacyState d = DiplomacyState.get(server);
                DiplomacyState.Pact pact = d.getOrCreatePact(mine.id, rival.id, SettlementService.day(l));
                d.replacePact(pact.withLevel(Diplomacy.UNION, SettlementService.day(l)));
                check(Protection.land(l, p, wall).role() == Protection.Role.ALLY, "a union makes the player an ally");
                check(Protection.mayUse(l, p, table, l.getBlockState(table)) && !Protection.mayUse(l, p, chest, l.getBlockState(chest)),
                        "an ally may use the crafting table, not the chest");
                check(!Protection.mayBuild(l, p, wall, false), "an ally still cannot build");
                d.replacePact(pact.withLevel(0, SettlementService.day(l)));

                // ---- a guest ----
                Guests.get(server).add(rival.id, p.getUUID(), p.getScoreboardName());
                p.gameMode.destroyBlock(wall);
                check(l.getBlockState(wall).isAir(), "a guest may break blocks");
                check(Protection.mayUse(l, p, chest, l.getBlockState(chest)) && !Protection.mayUse(l, p, war, l.getBlockState(war)),
                        "a guest may open a chest but not use the war table");
                Guests.get(server).remove(rival.id, p.getUUID());

                // ---- free: creative, own town ----
                p.setGameMode(GameType.CREATIVE);
                check(Protection.mayBuild(l, p, wall, false), "a creative player is not stopped");
                p.setGameMode(GameType.SURVIVAL);
                check(Protection.mayBuild(l, p, DESK.offset(2, 0, 2), false), "the player's own town is free for its founder");

                // ---- an NPC village ----
                BlockPos vp = O.offset(0, 0, -150);
                l.setChunkForced(vp.getX() >> 4, vp.getZ() >> 4, true);
                vp = new BlockPos(vp.getX(), l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, vp.getX(), vp.getZ()), vp.getZ());
                VillageData v = new VillageData(UUID.randomUUID(), 987654321L, VillageKind.FOREST, 3, vp, Direction.SOUTH);
                v.setBuilt(true);
                NeighbourState.get(server).put(v);
                check(!Protection.mayBuild(l, p, vp.offset(2, 0, 2), false), "an NPC village is protected");
                v.setRaidActive(true);
                check(Protection.mayBuild(l, p, vp.offset(2, 0, 2), false), "during its raid the NPC village is not");
                v.setRaidActive(false);
                v.setDropped(true);

                // ---- commands and the Owners view ----
                p.teleportTo(DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5);
                server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "hearthholm guest add " + p.getScoreboardName());
                check(Guests.get(server).is(mine.id, p.getUUID()), "/hearthholm guest add adds a guest to the town one stands in");
                var view = SettlementService.ownersView(p, mine, DESK);
                check(view.guests().stream().anyMatch(g -> g.id().equals(p.getUUID())), "the town hall's Owners view lists the guest");
                server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "hearthholm guest remove " + p.getScoreboardName());
                check(!Guests.get(server).is(mine.id, p.getUUID()), "/hearthholm guest remove removes the guest");

                for (BlockPos q : new BlockPos[]{chest, door, door.above(), table, war}) l.setBlock(q, Blocks.AIR.defaultBlockState(), 3);
                SettlementManager.get(server).remove(rival.id);
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) l.setChunkForced((c0.getX() >> 4) + dx, (c0.getZ() >> 4) + dz, false);
            } finally {
                p.setGameMode(mode);
            }
        });
        log("PROT RESULT: fails=" + failures.size() + " " + failures);
        if (!failures.isEmpty()) throw new AssertionError(failures);
    }
}
