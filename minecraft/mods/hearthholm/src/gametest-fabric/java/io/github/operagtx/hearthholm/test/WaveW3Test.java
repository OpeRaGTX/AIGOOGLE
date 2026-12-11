package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.BallistaMountBlock;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.combat.BladeArts;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.spare.RepairBuildings;
import io.github.operagtx.hearthholm.entity.ai.tasks.PlaceBlock;
import io.github.operagtx.hearthholm.entity.vehicle.BallistaEntity;
import io.github.operagtx.hearthholm.entity.vehicle.Bolts;
import io.github.operagtx.hearthholm.mixin.LivingEntityAccessor;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.town.lab.Lab;
import io.github.operagtx.hearthholm.town.lab.LabTech;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * W3: special bolts, the ballista tower, parry and the blade whirlwind.
 * <ol>
 *   <li>the tree: two new mechanics nodes and two new martial nodes; the tower plan opens only with its research;</li>
 *   <li>the tower built from its blueprint: the mount (paid with a ballista) sets a ballista of the town on itself;</li>
 *   <li>an archer walks in through the door, climbs the stair steps and mans the tower's ballista by himself;</li>
 *   <li>the ballista on its mount hits a monster right at the tower's foot; with the research the archer fires an
 *   incendiary bolt, and nothing in the town catches fire;</li>
 *   <li>explosive bolt: foes hurt, blocks and a settler next to them untouched; chain bolt: pierces a row of foes;</li>
 *   <li>a destroyed tower ballista: an archer brings a new one from the warehouse and sets it on the mount;</li>
 *   <li>parry: the use key (real input) opens the window, the blow is turned aside, the attacker is stunned, the riposte
 *   hits 1.5x; later blows hurt again; a dual-wielding settler parries by chance;</li>
 *   <li>whirlwind: sneak + attack (real input) cuts three foes around with both blades; a surrounded guard spins too.</li>
 * </ol>
 */
final class WaveW3Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveW3Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("W3 FAIL: " + m);
        }
    }

    private static SettlerEntity adult(ServerLevel l, Settlement st, int nameIdx, BlockPos pos, Profession prof) {
        SettlerProfile profile = new SettlerProfile(nameIdx, nameIdx % 2 == 0, Appearance.PRESETS.get(nameIdx % Appearance.PRESETS.size()).pack(),
                List.of(6, 5, 7, 5, 6), List.of(Hearthholm.id("hardworking")), false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(l, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setFamily(FamilyData.adult(SettlementService.day(l)));
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        l.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.family = e.family();
        st.residents.add(rec);
        e.syncRecord();
        e.setProfession(prof);
        return e;
    }

    private static Husk dummy(ServerLevel l, Vec3 at, float yaw, float hp) {
        Husk h = net.minecraft.world.entity.EntityTypes.HUSK.create(l, EntitySpawnReason.COMMAND);
        h.snapTo(at.x, at.y, at.z, yaw, 0f);
        h.setPersistenceRequired();
        h.setNoAi(true);
        h.getAttribute(Attributes.MAX_HEALTH).setBaseValue(hp);
        h.setHealth(hp);
        l.addFreshEntity(h);
        return h;
    }

    private static Vec3 c(BlockPos p) { return new Vec3(p.getX() + 0.5, p.getY(), p.getZ() + 0.5); }

    /** Teleports the player to {@code eye} looking at {@code at}. */
    private static void look(ServerPlayer p, Vec3 from, Vec3 at) {
        Vec3 d = at.subtract(from.add(0, 1.62, 0));
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG);
        p.teleportTo((ServerLevel) p.level(), from.x, from.y, from.z, java.util.Set.of(), yaw, pitch, false);
    }

    private static Entity ent(ServerLevel l, Map<String, UUID> ids, String key) {
        UUID u = ids.get(key);
        return u == null ? null : l.getEntity(u);
    }

    private static void discard(ServerLevel l, UUID... ids) {
        for (UUID id : ids) if (id != null && l.getEntity(id) != null) l.getEntity(id).discard();
    }

    private static int fireBlocks(ServerLevel l, BlockPos around, int r) {
        int n = 0;
        for (BlockPos p : BlockPos.betweenClosed(around.offset(-r, -3, -r), around.offset(r, 6, r)))
            if (l.getBlockState(p).is(Blocks.FIRE)) n++;
        return n;
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("W3 TEST START");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 1000");
        final Map<String, UUID> ids = new java.util.HashMap<>();
        final BlockPos stake = O.offset(-30, 0, -8);
        final BlockPos[] mount = new BlockPos[1], door = new BlockPos[1];
        final int[] box = new int[6];   // min x, min z, max x, max z of the tower, y of the deck top

        // ---- 1. the tree and the plan's lock ----------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            check(LabTech.Tech.SPECIAL_BOLTS.requires.equals(List.of("ballista")) && LabTech.Tech.BALLISTA_TOWER.requires.equals(List.of("special_bolts")),
                    "Ballista -> Special bolts -> Ballista tower");
            check(LabTech.Tech.PARRY.requires.equals(List.of("dual_wield")) && LabTech.Tech.WHIRLWIND.requires.equals(List.of("parry")),
                    "Dual wielding -> Parry -> Whirlwind");
            check(LabTech.Tech.SPECIAL_BOLTS.branch == LabTech.Branch.MECHANICS && LabTech.Tech.WHIRLWIND.branch == LabTech.Branch.MARTIAL, "branches");
            for (String t : List.of("special_bolts", "ballista_tower", "parry", "whirlwind")) st.lab.done.remove(t);
            st.civic.unlocked.remove("ballista_tower");
            var id = Hearthholm.id("ballista_tower");
            Blueprint bp = BlueprintLibrary.get(id);
            check(bp != null, "the tower blueprint is registered");
            check(!BlueprintLibrary.isUnlocked(id, 3, st.civic.unlocked), "a town-tier settlement cannot build the tower without the research");
            if (bp != null) {
                Map<net.minecraft.world.item.Item, Integer> mats = bp.materials();
                check(mats.getOrDefault(ModItems.BALLISTA, 0) == 1, "the tower's materials include one ballista: " + mats.get(ModItems.BALLISTA));
                check(!mats.containsKey(io.github.operagtx.hearthholm.registry.ModBlocks.BALLISTA_MOUNT.asItem()), "the mount itself is not a material");
                check(!mats.containsKey(Items.GRASS_BLOCK), "no silk-touch blocks");
            }
            st.lab.queue.clear();
            st.lab.queue.add("t:ballista_tower");
            Lab.finish(s.overworld(), st, O, null);
            check(st.lab.done.contains("ballista_tower") && BlueprintLibrary.isUnlocked(id, 0, st.civic.unlocked), "the research opens the tower plan");
        });

        // ---- 2. the tower: built from the blueprint, the mount sets its ballista -----------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            for (int dx = -42; dx <= -16; dx++)
                for (int dz = -24; dz <= 4; dz++) {
                    for (int dy = 0; dy <= 9; dy++) l.setBlock(O.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    l.setBlock(O.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int dy = 2; dy <= 5; dy++) l.setBlock(O.offset(dx, -dy, dz), Blocks.STONE.defaultBlockState(), 2);
                }
            Blueprint bp = BlueprintLibrary.get(Hearthholm.id("ballista_tower"));
            int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            for (var op : bp.ops(stake, Direction.SOUTH)) {
                if (op.clear()) { l.setBlock(op.pos(), Blocks.AIR.defaultBlockState(), 2); continue; }
                l.setBlock(op.pos(), op.state(), 3);
                PlaceBlock.reshapeStairs(l, op.pos());
                if (op.companionPos() != null) l.setBlock(op.companionPos(), op.companionState(), 3);
                if (op.state().getBlock() instanceof BallistaMountBlock) mount[0] = op.pos();
                if (op.state().getBlock() instanceof DoorBlock && op.state().getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER) door[0] = op.pos();
                if (op.state().is(Blocks.STONE_BRICKS) || op.state().is(Blocks.COBBLESTONE) && op.pos().getY() >= stake.getY()) {
                    minX = Math.min(minX, op.pos().getX()); maxX = Math.max(maxX, op.pos().getX());
                    minZ = Math.min(minZ, op.pos().getZ()); maxZ = Math.max(maxZ, op.pos().getZ());
                }
            }
            box[0] = minX; box[1] = minZ; box[2] = maxX; box[3] = maxZ;
            RepairBuildings.recordFinished(st, bp.id(), stake, Direction.SOUTH);
            log("W3 tower: mount=" + mount[0] + " door=" + door[0] + " walls x " + minX + ".." + maxX + " z " + minZ + ".." + maxZ
                    + " in town=" + (SettlementService.manager(l).at(l.dimension(), stake) != null));
        });
        ctx.waitTicks(10);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            check(mount[0] != null && door[0] != null, "the blueprint has a mount and a door");
            if (mount[0] == null) return;
            BallistaEntity b = BallistaMountBlock.ballistaOn(l, mount[0]);
            check(b != null, "the mount sets a ballista on itself");
            if (b == null) return;
            ids.put("ballista", b.getUUID());
            check(st.id.equals(b.settlementId()), "the tower's ballista belongs to the town: " + b.settlementId());
            if (b.settlementId() == null) b.setSettlementId(st.id);
            check(b.onMount() && b.maxPitch() > 55f, "on the mount the ballista may aim steeply down: " + b.maxPitch());
        });

        // ---- 3. an archer climbs the stairs and mans the tower's ballista ------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            if (door[0] == null) return;
            // a few blocks out of the door (the side away from the tower's middle)
            Vec3 mid = new Vec3((box[0] + box[2]) / 2.0 + 0.5, 0, (box[1] + box[3]) / 2.0 + 0.5);
            Vec3 out = c(door[0]).subtract(mid).multiply(1, 0, 1).normalize().scale(4);
            BlockPos start = BlockPos.containing(c(door[0]).add(out));
            SettlerEntity a = adult(l, st, 47, start, Professions.ARCHER);
            a.store(new ItemStack(Items.BOW));
            a.store(new ItemStack(Items.ARROW, 48));
            a.store(new ItemStack(Items.BREAD, 8));
            ids.put("archer", a.getUUID());
            log("W3 archer starts at " + start.toShortString());
        });
        final boolean[] manned = new boolean[1];
        final int[] secs = new int[1];
        for (int t = 0; t < 40 && !manned[0]; t++) {
            ctx.waitTicks(20);
            secs[0] = t + 1;
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                if (ent(l, ids, ("archer")) instanceof SettlerEntity a) {
                    manned[0] = a.getVehicle() instanceof BallistaEntity b && b.getUUID().equals(ids.get("ballista"));
                    if (secs[0] % 5 == 0) {
                        var path = a.getNavigation().getPath();
                        log("W3 archer t=" + secs[0] + "s at " + a.blockPosition().toShortString() + " status=" + a.status().getString()
                                + " path=" + (path == null ? "none" : path.getNodeCount() + " nodes to " + path.getTarget().toShortString() + " reaches=" + path.canReach()));
                    }
                }
            });
        }
        log("W3 archer manned the tower ballista: " + manned[0] + " after " + secs[0] + " s");
        check(manned[0], "the archer climbs the tower's stairs and mans its ballista within 40 s");
        sp.getServer().runOnServer(s -> {
            if (ent(s.overworld(), ids, ("archer")) instanceof SettlerEntity a && !manned[0] && ent(s.overworld(), ids, ("ballista")) instanceof BallistaEntity b)
                a.startRiding(b, true, true);   // keep the rest of the test going
        });

        // ---- 4. the ballista sees the tower's foot; incendiary bolts set nothing alight ----------------------------------
        final BlockPos foot = new BlockPos(box[2] + 2, stake.getY(), (box[1] + box[3]) / 2);
        sp.getServer().runOnServer(s -> {
            Husk h = dummy(s.overworld(), c(new BlockPos(box[2] + 2, stake.getY(), (box[1] + box[3]) / 2)), 270f, 60f);
            ids.put("foot", h.getUUID());
            look(player(s), c(new BlockPos(box[2] + 9, stake.getY(), box[3] + 8)), new Vec3(box[2] - 1, stake.getY() + 3, (box[1] + box[3]) / 2.0));
        });
        final boolean[] hitFoot = new boolean[1];
        final float[] pitch = new float[1];
        for (int t = 0; t < 150 && !hitFoot[0]; t++) {
            ctx.waitTicks(2);
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                Entity h = ent(l, ids, ("foot"));
                if (h instanceof Husk hu && hu.getHealth() < hu.getMaxHealth()) {
                    var src = hu.getLastDamageSource();
                    hitFoot[0] = src != null && src.getDirectEntity() instanceof net.minecraft.world.entity.projectile.arrow.AbstractArrow
                            && src.getEntity() != null && src.getEntity().getUUID().equals(ids.get("archer")) && src.getEntity().getVehicle() instanceof BallistaEntity;
                    if (!hitFoot[0]) { log("W3 foot husk hurt by " + (src == null ? "?" : src.getMsgId() + " / " + src.getDirectEntity())); hu.setHealth(hu.getMaxHealth()); }
                }
                if (ent(l, ids, ("ballista")) instanceof BallistaEntity b) pitch[0] = Math.max(pitch[0], b.getXRot());
            });
        }
        sp.getServer().runOnServer(s -> {
            if (ent(s.overworld(), ids, ("archer")) instanceof SettlerEntity a) log("W3 foot shot: archer arrows left " + a.count(x -> x.is(Items.ARROW)) + "/48");
        });
        log("W3 foot shot: hit by a ballista bolt=" + hitFoot[0] + " max pitch=" + pitch[0]);
        check(hitFoot[0], "the tower ballista hits a monster at the tower's foot (2 blocks from the wall)");
        check(pitch[0] > 30f, "the ballista lowers its bow toward the foot of the tower: " + pitch[0]);
        ctx.runOnClient(mc -> {
            mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
        });
        ctx.waitTicks(5);
        ctx.takeScreenshot("hh_w3_tower");

        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            st.lab.done.add("special_bolts");
            discard(l, ids.get("foot"));
            Bolts.reset();
            if (ent(l, ids, ("archer")) instanceof SettlerEntity a) {
                a.takeItem(Items.ARROW, a.count(x -> x.is(Items.ARROW)) - 8);
                a.store(new ItemStack(ModItems.INCENDIARY_BOLT, 6));
            }
            Husk h = dummy(l, c(foot), 270f, 80f);
            ids.put("burn", h.getUUID());
        });
        final boolean[] burned = new boolean[1];
        final int[] patches = new int[1];
        for (int t = 0; t < 30 && !burned[0]; t++) {
            ctx.waitTicks(10);
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                patches[0] = Math.max(patches[0], Bolts.activePatches());
                Entity h = ent(l, ids, ("burn"));
                burned[0] = h == null || !h.isAlive() || h.getRemainingFireTicks() > 0 && patches[0] > 0;
            });
        }
        ctx.waitTicks(20);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            int left = ent(l, ids, ("archer")) instanceof SettlerEntity a ? a.count(x -> x.is(ModItems.INCENDIARY_BOLT)) : -1;
            int fires = fireBlocks(l, foot, 8);
            log("W3 incendiary: burned=" + burned[0] + " patches=" + patches[0] + " bolts left=" + left + " fire blocks=" + fires);
            check(burned[0] && left < 6, "the archer fires an incendiary bolt and the monster burns");
            check(fires == 0, "the incendiary bolt sets no block alight: " + fires);
        });

        // ---- 5. explosive and chain bolts --------------------------------------------------------------------------------
        final BlockPos g = O.offset(-38, 0, -22);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            discard(l, ids.get("burn"));
            BallistaEntity b = ModEntities.BALLISTA.create(l, EntitySpawnReason.COMMAND);
            b.snapTo(g.getX() + 0.5, g.getY(), g.getZ() + 0.5, 0f, 0f);
            b.setSettlementId(st.id);
            l.addFreshEntity(b);
            ids.put("ground", b.getUUID());
            ids.put("e1", dummy(l, c(g.offset(0, 0, 8)), 180f, 60f).getUUID());
            ids.put("e2", dummy(l, c(g.offset(1, 0, 9)), 180f, 60f).getUUID());
            ids.put("e3", dummy(l, c(g.offset(-1, 0, 9)), 180f, 60f).getUUID());
            l.setBlock(g.offset(2, 0, 8), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            l.setBlock(g.offset(-2, 0, 8), Blocks.GLASS.defaultBlockState(), 3);
            SettlerEntity n = adult(l, st, 21, g.offset(0, 0, 11), Professions.UNEMPLOYED);
            n.setNoAi(true);
            ids.put("bystander", n.getUUID());
            look(player(s), c(g.offset(5, 0, 3)), c(g.offset(0, 0, 8)).add(0, 1, 0));
        });
        ctx.waitTicks(10);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            if (ent(l, ids, ("ground")) instanceof BallistaEntity b) {
                b.setYRot(0f);
                b.setXRot(0f);
                b.fire(l, player(s), null, Bolts.Kind.EXPLOSIVE);
            }
        });
        ctx.waitTicks(4);
        ctx.takeScreenshot("hh_w3_explosive");
        ctx.waitTicks(10);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            int hurt = 0;
            for (String k : List.of("e1", "e2", "e3"))
                if (!(ent(l, ids, (k)) instanceof Husk h) || h.getHealth() < 60f) hurt++;
            float by = ent(l, ids, ("bystander")) instanceof SettlerEntity n ? n.getHealth() / n.getMaxHealth() : -1;
            boolean blocks = l.getBlockState(g.offset(2, 0, 8)).is(Blocks.OAK_PLANKS) && l.getBlockState(g.offset(-2, 0, 8)).is(Blocks.GLASS);
            log("W3 explosive: hurt=" + hurt + "/3 bystander=" + by + " blocks intact=" + blocks);
            check(hurt == 3, "the explosive bolt hurts the whole group: " + hurt);
            check(blocks, "the blast breaks no blocks");
            check(by == 1f, "the blast spares a settler next to the foes");
            discard(l, ids.get("e1"), ids.get("e2"), ids.get("e3"), ids.get("bystander"));
            for (int i = 0; i < 3; i++) ids.put("c" + i, dummy(l, c(g.offset(0, 0, 6 + 2 * i)), 180f, 60f).getUUID());
        });
        ctx.waitTicks(5);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            if (ent(l, ids, ("ground")) instanceof BallistaEntity b) {
                b.setYRot(0f);
                b.setXRot(0f);
                b.fire(l, player(s), null, Bolts.Kind.CHAIN);
            }
        });
        ctx.waitTicks(15);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            int hurt = 0;
            for (int i = 0; i < 3; i++) if (!(ent(l, ids, ("c" + i)) instanceof Husk h) || h.getHealth() < 60f) hurt++;
            log("W3 chain: pierced " + hurt + "/3");
            check(hurt >= 2, "the chain bolt pierces several foes in a row: " + hurt);
            discard(l, ids.get("c0"), ids.get("c1"), ids.get("c2"), ids.get("ground"));
            l.setBlock(g.offset(2, 0, 8), Blocks.AIR.defaultBlockState(), 3);
            l.setBlock(g.offset(-2, 0, 8), Blocks.AIR.defaultBlockState(), 3);
        });

        // ---- 6. the tower's ballista is destroyed: an archer brings a new one --------------------------------------------
        final BlockPos chestPos = O.offset(12, 0, 5);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            if (ent(l, ids, ("ballista")) instanceof BallistaEntity b) {
                b.ejectPassengers();
                b.discard();
            }
            l.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
            if (l.getBlockEntity(chestPos) instanceof Container c) {
                for (int i = 0; i < c.getContainerSize(); i++) c.setItem(i, ItemStack.EMPTY);
                c.setItem(0, new ItemStack(ModItems.BALLISTA));
            }
            st.rescan(l);
            check(st.storagePositions().contains(chestPos), "the test chest belongs to the warehouse");
        });
        final boolean[] rearmed = new boolean[1];
        for (int t = 0; t < 90 && !rearmed[0]; t++) {
            ctx.waitTicks(20);
            secs[0] = t + 1;
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                if (mount[0] == null) return;
                BallistaEntity b = BallistaMountBlock.ballistaOn(l, mount[0]);
                rearmed[0] = b != null;
                if (b != null) ids.put("ballista", b.getUUID());
                if (secs[0] % 15 == 0 && ent(l, ids, ("archer")) instanceof SettlerEntity a)
                    log("W3 rearm t=" + secs[0] + "s archer at " + a.blockPosition().toShortString() + " status=" + a.status().getString());
            });
        }
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            boolean chestEmpty = l.getBlockEntity(chestPos) instanceof Container c
                    && io.github.operagtx.hearthholm.settlement.Storage.count(List.of(c), x -> x.is(ModItems.BALLISTA)) == 0;
            log("W3 rearm: " + rearmed[0] + " after " + secs[0] + " s, chest emptied=" + chestEmpty);
            check(rearmed[0] && chestEmpty, "an archer brings the warehouse's ballista up to the empty mount");
            l.setBlock(chestPos, Blocks.AIR.defaultBlockState(), 3);
            discard(l, ids.get("archer"));
        });

        // ---- 7. parry ----------------------------------------------------------------------------------------------------
        final BlockPos arena = O.offset(-24, 0, -20);
        final float[] hp = new float[6];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            for (String t : List.of("drafting", "fencing", "dual_wield", "parry", "whirlwind")) st.lab.done.add(t);
            ServerPlayer p = player(s);
            p.setGameMode(GameType.SURVIVAL);
            p.setHealth(p.getMaxHealth());
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
            p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.IRON_SWORD));
            p.teleportTo(l, arena.getX() + 0.5, arena.getY(), arena.getZ() + 0.5, java.util.Set.of(), 0f, -40f, false);
        });
        ctx.waitTicks(45);   // the research flags reach the client
        ctx.getInput().lookAt(0f, -40f);
        ctx.waitTicks(25);   // the parry cooldown of a previous press, if any
        ctx.getInput().pressKey(o -> o.keyUse);
        ctx.waitTicks(1);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            boolean open = BladeArts.parrying(p);
            Husk a = dummy(l, p.position().add(0, 0, 1.4), 180f, 40f);
            ids.put("attacker", a.getUUID());
            hp[0] = p.getHealth();
            a.doHurtTarget(l, p);
            hp[1] = p.getHealth();
            log("W3 parry: window open=" + open + " health " + hp[0] + " -> " + hp[1] + " stunned=" + a.hasEffect(MobEffects.WEAKNESS)
                    + " riposte=" + BladeArts.riposteReady(p));
            check(open, "the use key with two blades opens the parry window (client mixin + packet)");
            check(hp[1] == hp[0], "a parried blow deals no damage");
            check(a.hasEffect(MobEffects.WEAKNESS) && a.hasEffect(MobEffects.SLOWNESS), "the attacker is stunned");
            check(BladeArts.riposteReady(p), "the next strike is a riposte");
        });
        ctx.waitTicks(25);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            Husk a = (Husk) ent(l, ids, ("attacker"));
            a.removeAllEffects();
            p.damageCooldownTime = 0;
            hp[2] = p.getHealth();
            a.doHurtTarget(l, p);
            check(p.getHealth() < hp[2], "without a parry the blow hurts again: " + hp[2] + " -> " + p.getHealth());
            // the riposte against a plain blow
            Husk d1 = dummy(l, p.position().add(1.2, 0, 1.2), 180f, 200f), d2 = dummy(l, p.position().add(-1.2, 0, 1.2), 180f, 200f);
            LivingEntityAccessor acc = (LivingEntityAccessor) p;
            acc.hearthholm$setAttackStrengthTicker(1000);
            p.attack(d1);   // the riposte
            float rip = 200f - d1.getHealth();
            acc.hearthholm$setAttackStrengthTicker(1000);
            p.attack(d2);   // a plain blow
            float plain = 200f - d2.getHealth();
            log("W3 riposte: " + rip + " vs plain " + plain);
            check(plain > 0 && Math.abs(rip / plain - 1.5f) < 0.15f, "the riposte hits 1.5x: " + rip + " vs " + plain);
            d1.discard();
            d2.discard();
            a.discard();
            p.setHealth(p.getMaxHealth());
        });

        // ---- 8. whirlwind (real input) -----------------------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
            p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.IRON_AXE));
            for (int i = 0; i < 3; i++) {
                double a = Math.toRadians(90 + i * 120);
                ids.put("w" + i, dummy(l, p.position().add(Math.cos(a) * 2.2, 0, Math.sin(a) * 2.2), 0f, 200f).getUUID());
            }
            p.teleportTo(l, p.getX(), p.getY(), p.getZ(), java.util.Set.of(), 0f, 15f, false);
        });
        ctx.getInput().lookAt(0f, 15f);
        ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
        ctx.waitTicks(40);   // both hands charged
        ctx.getInput().holdKey(o -> o.keyShift);
        ctx.waitTicks(3);
        ctx.getInput().pressKey(o -> o.keyAttack);
        ctx.waitTicks(2);
        ctx.takeScreenshot("hh_w3_whirlwind");
        ctx.getInput().releaseKey(o -> o.keyShift);
        ctx.waitTicks(5);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            int hurt = 0;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 3; i++) if (ent(l, ids, ("w" + i)) instanceof Husk h) {
                sb.append(h.getHealth()).append(' ');
                if (h.getHealth() < 200f - 8f) hurt++;
            }
            log("W3 whirlwind: hp " + sb + " main wear=" + p.getMainHandItem().getDamageValue() + " off wear=" + p.getOffhandItem().getDamageValue());
            check(hurt == 3, "sneak + attack cuts all three foes around with both blades: " + sb);
            check(p.getMainHandItem().getDamageValue() > 0 && p.getOffhandItem().getDamageValue() > 0, "both blades are used");
            discard(l, ids.get("w0"), ids.get("w1"), ids.get("w2"));
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            p.setGameMode(GameType.CREATIVE);
        });
        ctx.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));

        // ---- 9. settlers: chance parries and the whirlwind of a surrounded guard -----------------------------------------
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            SettlerEntity gd = adult(l, st, 52, arena.offset(6, 0, 0), Professions.GUARD);
            gd.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
            gd.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.NETHERITE_AXE));
            gd.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.NETHERITE_HELMET));
            gd.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.NETHERITE_CHESTPLATE));
            gd.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.NETHERITE_LEGGINGS));
            gd.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.NETHERITE_BOOTS));
            ids.put("guard", gd.getUUID());
            // parries: forty blows from the front
            gd.setNoAi(true);
            Husk a = dummy(l, gd.position().add(0, 0, 1.3), 180f, 40f);
            gd.setYRot(0f);
            gd.setYHeadRot(0f);
            int parried = 0;
            for (int i = 0; i < 40; i++) {
                gd.setHealth(gd.getMaxHealth());
                gd.damageCooldownTime = 0;
                a.removeAllEffects();
                a.doHurtTarget(l, gd);
                if (gd.getHealth() == gd.getMaxHealth()) parried++;
            }
            a.discard();
            log("W3 settler parries: " + parried + "/40");
            check(parried >= 3 && parried <= 22, "a dual-wielding settler parries some blows by chance: " + parried + "/40");
            gd.setNoAi(false);
            gd.setHealth(gd.getMaxHealth());
            for (int i = 0; i < 3; i++) {
                double ang = Math.toRadians(i * 120);
                ids.put("s" + i, dummy(l, gd.position().add(Math.cos(ang) * 1.6, 0, Math.sin(ang) * 1.6), 0f, 400f).getUUID());
            }
            gd.setTarget((Husk) ent(l, ids, ("s0")));
        });
        final boolean[] spun = new boolean[1];
        for (int t = 0; t < 12 && !spun[0]; t++) {
            ctx.waitTicks(10);
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                if (!(ent(l, ids, ("guard")) instanceof SettlerEntity gd)) return;
                if (gd.getTarget() == null) gd.setTarget((Husk) ent(l, ids, ("s0")));
                int hurt = 0;
                for (int i = 0; i < 3; i++) if (ent(l, ids, ("s" + i)) instanceof Husk h && h.getHealth() < 400f) hurt++;
                spun[0] = hurt == 3;
            });
        }
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 3; i++) if (ent(l, ids, ("s" + i)) instanceof Husk h) sb.append(h.getHealth()).append(' ');
            log("W3 guard whirlwind: " + spun[0] + " hp " + sb);
            check(spun[0], "a surrounded dual-wielding guard spins and cuts all three foes: " + sb);
            discard(l, ids.get("s0"), ids.get("s1"), ids.get("s2"), ids.get("guard"));
        });

        // ---- 10. the research table with the wider tree ------------------------------------------------------------------
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            for (String t : List.of("ballista_tower", "whirlwind")) st.lab.done.remove(t);
            Lab.open(player(s), st, O);
        });
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_w3_lab");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            for (String t : List.of("special_bolts", "parry", "fencing", "dual_wield")) st.lab.done.remove(t);
        });

        log("W3 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }
}
