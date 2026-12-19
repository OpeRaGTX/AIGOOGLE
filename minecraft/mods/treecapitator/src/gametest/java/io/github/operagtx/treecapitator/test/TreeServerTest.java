package io.github.operagtx.treecapitator.test;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/** Dedicated-server integration suite. Only this class is on the test mod classpath. */
@Mod("treecapitator_test")
public final class TreeServerTest {
    private static final BlockPos BASE = new BlockPos(8,80,8);
    private final List<String> errors = new ArrayList<>();
    private ServerLevel level;
    private ServerPlayer player;
    private BlockPos protectedBlock;
    private int tests;

    public TreeServerTest() {
        NeoForge.EVENT_BUS.addListener(this::run);
        NeoForge.EVENT_BUS.addListener((BreakBlockEvent e) -> {
            if (e.getPos().equals(protectedBlock)) e.setCanceled(true);
        });
    }

    private void run(ServerStartedEvent event) {
        try {
            level = event.getServer().overworld();
            player = FakePlayerFactory.getMinecraft(level);
            player.setGameMode(GameType.SURVIVAL);
            player.snapTo(8.5,80,6.5);
            for (int x=-1; x<=1; x++) for (int z=-1; z<=1; z++) level.getChunk(x,z);
            String features = "oak fancy_oak birch acacia cherry dark_oak pale_oak spruce mega_spruce mega_pine "
                + "jungle_tree mega_jungle_tree azalea_tree mangrove tall_mangrove red_poplar orange_poplar "
                + "yellow_poplar crimson_fungus_planted warped_fungus_planted huge_red_mushroom huge_brown_mushroom crimson_fungus warped_fungus";
            for (int seed : new int[]{42, 123, 1, 79, 4, 7, 12, 34})
                for (String name : features.split(" ")) generated(name,seed);
            for (int seed : new int[]{2, 23, 25, 38}) {
                generated("crimson_fungus",seed);
                generated("warped_fungus",seed);
            }
            edgeCases();
            if (!errors.isEmpty()) throw new AssertionError(errors.toString());
            System.out.println("TREE_TEST PASS cases="+tests);
        } catch (Throwable error) {
            error.printStackTrace();
            System.out.println("TREE_TEST FAIL "+error);
        } finally {
            event.getServer().halt(false);
        }
    }

    private void check(boolean ok,String message) {
        if (!ok) errors.add(message);
    }

    private void set(BlockPos pos,Block block) {
        level.setBlock(pos,block.defaultBlockState(),2);
    }

    private List<ItemEntity> drops() {
        return level.getEntitiesOfClass(ItemEntity.class,new AABB(BASE).inflate(55));
    }

    private int count(Item item) {
        return drops().stream().map(ItemEntity::getItem).filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private void reset(Block soil) {
        protectedBlock = null;
        player.setShiftKeyDown(false);
        player.getInventory().clearContent();
        for (var entity : drops()) entity.discard();
        for (BlockPos p : area()) {
            Block block = p.getY()<BASE.getY() ? soil : Blocks.AIR;
            if (!level.getBlockState(p).is(block)) set(p,block);
        }
    }

    private Iterable<BlockPos> area() {
        return BlockPos.betweenClosed(BASE.offset(-13,-3,-13),BASE.offset(13,51,13));
    }

    private ItemStack equip(Item item) {
        ItemStack tool = new ItemStack(item);
        player.setItemInHand(InteractionHand.MAIN_HAND,tool);
        return tool;
    }

    private boolean trunk(BlockState state) {
        return state.is(BlockTags.LOGS) || state.is(Blocks.MUSHROOM_STEM);
    }

    private boolean canopy(BlockState state) {
        return state.is(BlockTags.LEAVES) || state.is(BlockTags.WART_BLOCKS) || state.is(Blocks.SHROOMLIGHT)
            || state.is(Blocks.RED_MUSHROOM_BLOCK) || state.is(Blocks.BROWN_MUSHROOM_BLOCK)
            || state.is(Blocks.MANGROVE_ROOTS) || state.is(Blocks.MUDDY_MANGROVE_ROOTS);
    }

    private void generated(String name,int seed) {
        tests++;
        reset(name.startsWith("crimson") ? Blocks.CRIMSON_NYLIUM :
            name.startsWith("warped") ? Blocks.WARPED_NYLIUM : Blocks.DIRT);
        var feature = level.registryAccess().lookupOrThrow(Registries.FEATURE).getValue(Identifier.withDefaultNamespace(name));
        boolean placed = false;
        for (int attempt=0; attempt<24 && !placed; attempt++)
            placed = feature.place(level,level.getChunkSource().getGenerator(),RandomSource.create(seed+attempt),BASE);
        if (!placed) {
            errors.add("cannot generate "+name);
            return;
        }
        List<BlockPos> logs = new ArrayList<>();
        int foliage=0, lights=0, wart=0;
        for (var p : area()) {
            var state = level.getBlockState(p);
            if (trunk(state)) logs.add(p.immutable());
            if (canopy(state)) foliage++;
            if (state.is(Blocks.SHROOMLIGHT)) lights++;
            if (state.is(BlockTags.WART_BLOCKS)) wart++;
        }
        if (logs.isEmpty()) { errors.add("no logs "+name); return; }
        BlockPos cut = logs.stream().min(Comparator.comparingInt(p -> p.getY()*100
            +Math.abs(p.getX()-BASE.getX())+Math.abs(p.getZ()-BASE.getZ()))).orElseThrow();
        Block log = level.getBlockState(cut).getBlock();
        ItemStack axe = equip(Items.DIAMOND_AXE);
        player.gameMode.destroyBlock(cut);
        int left=0, leaves=0;
        for (var p : area()) {
            var state = level.getBlockState(p);
            if (trunk(state)) left++;
            if (canopy(state)) {
                if (leaves<2) System.out.println("LEFT "+name+" "+seed+" "+p+" "+state);
                leaves++;
            }
        }
        int loot=count(log.asItem());
        if (wart>0) {
            check(count(Items.SHROOMLIGHT)==lights && count(Items.NETHER_WART_BLOCK)+count(Items.WARPED_WART_BLOCK)==wart,
                name+" cap loot");
        }
        System.out.println("TREE_TEST "+name+" seed="+seed+" logs="+logs.size()+" left="+left+" foliage="+foliage+
            " remains="+leaves+" wear="+axe.getDamageValue()+" drops="+loot);
        if (left>0) System.out.println("WOOD "+name+" "+seed+" "+logs);
        check(left==0 && leaves==0 && foliage>0 && axe.getDamageValue()==logs.size(),name+" incomplete");
        if (log!=Blocks.MUSHROOM_STEM) {
            check(loot==logs.size(),name+" loot");
            for (var entity : drops()) {
                if (!entity.getItem().is(log.asItem())) continue;
                check(Math.abs(entity.getX()-cut.getX()-.5)<.6 && Math.abs(entity.getZ()-cut.getZ()-.5)<.6
                    && Math.abs(entity.getY()-cut.getY())<1,name+" location");
                entity.setNoPickUpDelay();
                entity.playerTouch(player);
            }
            check(player.getInventory().countItem(log.asItem())==logs.size(),name+" pickup");
        }
    }

    private void oak(BlockPos base) {
        for (int i=0;i<5;i++) set(base.above(i),Blocks.OAK_LOG);
        for (BlockPos p : BlockPos.betweenClosed(base.offset(-1,5,-1),base.offset(1,5,1))) set(p,Blocks.OAK_LEAVES);
    }

    private void edgeCases() {
        reset(Blocks.DIRT);
        oak(BASE);
        var axe=equip(Items.IRON_AXE);
        player.setShiftKeyDown(true);
        player.gameMode.destroyBlock(BASE);
        check(count(Items.OAK_LOG)==1 && axe.getDamageValue()==1,"sneak");
        tests++;
        reset(Blocks.DIRT);
        oak(BASE);
        equip(Items.IRON_PICKAXE);
        player.gameMode.destroyBlock(BASE);
        check(count(Items.OAK_LOG)==1,"pickaxe");
        tests++;
        reset(Blocks.DIRT);
        for (int i=0;i<6;i++) set(BASE.above(i),Blocks.OAK_LOG);
        equip(Items.IRON_AXE);
        player.gameMode.destroyBlock(BASE);
        check(count(Items.OAK_LOG)==1,"wooden pillar");
        tests++;
        reset(Blocks.DIRT);
        oak(BASE);
        axe=equip(Items.WOODEN_AXE);
        axe.setDamageValue(axe.getMaxDamage()-2);
        player.gameMode.destroyBlock(BASE);
        check(axe.isEmpty() && count(Items.OAK_LOG)==2 && level.getBlockState(BASE.above(2)).is(Blocks.OAK_LOG),"low tool");
        tests++;
        reset(Blocks.DIRT);
        oak(BASE);
        axe=equip(Items.IRON_AXE);
        protectedBlock=BASE.above(2);
        player.gameMode.destroyBlock(BASE);
        check(axe.getDamageValue()==2 && level.getBlockState(protectedBlock).is(Blocks.OAK_LOG),"veto");
        tests++;
        reset(Blocks.DIRT);
        oak(BASE);
        axe=equip(Items.IRON_AXE);
        axe.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH),1);
        level.setBlock(BASE.above(6),Blocks.OAK_LEAVES.defaultBlockState().setValue(BlockStateProperties.PERSISTENT,true),2);
        player.gameMode.destroyBlock(BASE.above(1));
        check(count(Items.OAK_LEAVES)==9 && count(Items.OAK_LOG)==5 && axe.getDamageValue()==5
            && level.getBlockState(BASE.above(6)).is(Blocks.OAK_LEAVES),"silk + persistent + second log");
        tests++;
        reset(Blocks.DIRT);
        oak(BASE);
        oak(BASE.offset(3,0,0));
        set(BASE.offset(1,4,0),Blocks.OAK_LOG);
        set(BASE.offset(2,4,0),Blocks.OAK_LOG);
        equip(Items.DIAMOND_AXE);
        player.gameMode.destroyBlock(BASE);
        check(count(Items.OAK_LOG)==6 && level.getBlockState(BASE.offset(3,0,0)).is(Blocks.OAK_LOG)
            && level.getBlockState(BASE.offset(3,5,0)).is(Blocks.OAK_LEAVES),"adjacent trees");
        tests++;
        reset(Blocks.DIRT);
        oak(BASE);
        axe=equip(Items.IRON_AXE);
        level.getGameRules().set(GameRules.BLOCK_DROPS,false,level.getServer());
        try {
            player.gameMode.destroyBlock(BASE);
            check(drops().isEmpty(),"disabled drops");
        } finally {
            level.getGameRules().set(GameRules.BLOCK_DROPS,true,level.getServer());
        }
        tests++;
        reset(Blocks.DIRT);
        for (int i=0;i<5;i++) set(BASE.above(i),Blocks.JUNGLE_LOG);
        for (BlockPos p : BlockPos.betweenClosed(BASE.offset(-1,5,-1),BASE.offset(1,5,1))) set(p,Blocks.JUNGLE_LEAVES);
        level.setBlock(BASE.offset(1,3,0),Blocks.COCOA.defaultBlockState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.WEST).setValue(BlockStateProperties.AGE_2,2),2);
        equip(Items.DIAMOND_AXE);
        player.gameMode.destroyBlock(BASE);
        check(count(Items.COCOA_BEANS)==3 && drops().stream().allMatch(e -> e.getY()<BASE.getY()+1),"cocoa loot");
        tests++;
        reset(Blocks.DIRT);
        oak(BASE);
        axe=equip(Items.IRON_AXE);
        player.setGameMode(GameType.CREATIVE);
        player.gameMode.destroyBlock(BASE);
        check(axe.getDamageValue()==0 && drops().isEmpty() && level.getBlockState(BASE.above()).is(Blocks.OAK_LOG),"creative");
        player.setGameMode(GameType.SURVIVAL);
        tests++;
        reset(Blocks.DIRT);
        for (int i=0;i<50;i++) set(BASE.above(i),Blocks.OAK_LOG);
        for (BlockPos p : BlockPos.betweenClosed(BASE.offset(-1,50,-1),BASE.offset(1,50,1))) set(p,Blocks.OAK_LEAVES);
        axe=equip(Items.DIAMOND_AXE);
        axe.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.UNBREAKING),3);
        player.gameMode.destroyBlock(BASE);
        check(axe.getDamageValue()<50 && count(Items.OAK_LOG)==50,"unbreaking");
        System.out.println("TREE_TEST Unbreaking III logs=50 wear="+axe.getDamageValue());
        tests++;
    }
}
