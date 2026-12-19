package io.github.operagtx.stagecraft;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.Vec3;

/** One server-side tool operation per author. A new take replaces a clip only on finish. */
final class Wand extends Item {
    private static final Map<UUID, Actor> active = new HashMap<>();

    Wand(Properties properties) { super(properties); }

    static void tell(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal("§6[Stagecraft] §f" + text));
    }
    static void clear() { active.clear(); }
    static void cancel(ServerPlayer p, String why) {
        Actor a = active.remove(p.getUUID());
        if (a != null) a.director.endTool(false, why);
    }
    static void release(UUID user, Actor a) { active.remove(user, a); }
    static void select(ServerPlayer p, Actor actor) { active.put(p.getUUID(), actor); }
    static boolean finish(ServerPlayer p) {
        Actor a = active.get(p.getUUID());
        if (a == null) return false;
        a.director.endTool(Stagecraft.author(p) && a.level() == p.level(), "нет прав или смена мира");
        return true;
    }
    static void interact(ServerPlayer p, BlockPos pos) {
        Actor a = active.get(p.getUUID());
        if (a == null || !a.director.recording()) return;
        var state = p.level().getBlockState(pos);
        var block = state.getBlock();
        if (block instanceof ChestBlock) a.director.capture(p, pos, "", null);
        // RightClickBlock precedes use. The recorder verifies the transition after use.
        else if (block instanceof LeverBlock || block instanceof ButtonBlock && !state.getValue(ButtonBlock.POWERED))
            a.director.capture(p, pos, BuiltInRegistries.BLOCK.getKey(block).toString(),
                !state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED));
    }
    static void broken(ServerPlayer p, BlockPos pos) {
        Actor a = active.get(p.getUUID());
        if (a != null) a.director.capture(p, pos, BuiltInRegistries.BLOCK.getKey(p.level().getBlockState(pos).getBlock()).toString(), null);
    }

    @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer p && !finish(p))
            tell(p, "ПКМ по блоку — создать NPC, по NPC — открыть редактор");
        return InteractionResult.SUCCESS;
    }
    @Override public InteractionResult useOn(UseOnContext context) {
        if (!(context.getPlayer() instanceof ServerPlayer p)) return InteractionResult.SUCCESS;
        if (!Stagecraft.author(p)) {
            tell(p, "Для жезла нужны права оператора");
            return InteractionResult.FAIL;
        }
        BlockPos pos = context.getClickedPos().relative(context.getClickedFace());
        Actor selected = active.get(p.getUUID());
        if (selected != null) {
            if (selected.director.recording() || p.isShiftKeyDown() || p.level() != selected.level()) finish(p);
            else selected.director.mark(p, pos);
            return InteractionResult.SUCCESS;
        }
        Actor a = new Actor(Stagecraft.ACTOR, p.level());
        a.snapTo(Vec3.atBottomCenterOf(pos), p.getYRot()+180, 0);
        if (!p.level().noCollision(a) || !p.level().addFreshEntity(a)) {
            tell(p, "Нет места для NPC");
            return InteractionResult.FAIL;
        }
        a.home = pos;
        a.configure(new Script());
        Protocol.editor(p, a);
        return InteractionResult.SUCCESS;
    }
}
