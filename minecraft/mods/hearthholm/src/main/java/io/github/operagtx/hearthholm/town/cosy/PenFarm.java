package io.github.operagtx.hearthholm.town.cosy;

import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.zone.WorkZone;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * Wave U1: the pen farm blueprint. When the builder finishes it, the pasture marker standing in the walkway gets the
 * whole farm (eight pens and the walkway) as its zone, unless the player has already drawn one. The herder then works
 * from the open walkway over the fences (6-block reach) and never opens the pen gates (CLAUDE.md rule 4).
 */
public final class PenFarm {
    public static final String BLUEPRINT = "pen_farm";

    private PenFarm() {}

    /** Called from {@code ConstructionService.finishConstruction}. Returns true when a zone was set. */
    public static boolean onFinished(ServerLevel level, Settlement s, Blueprint bp, BlockPos stake, Direction facing) {
        if (!BLUEPRINT.equals(bp.id().getPath())) return false;
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        BlockPos marker = null;
        for (Blueprint.BuildOp op : bp.ops(stake, facing)) {
            BlockPos p = op.pos();
            minX = Math.min(minX, p.getX()); maxX = Math.max(maxX, p.getX());
            minZ = Math.min(minZ, p.getZ()); maxZ = Math.max(maxZ, p.getZ());
            if (!op.clear() && op.state().is(ModBlocks.HERD_MARKER)) marker = p;
        }
        if (marker == null || !(level.getBlockEntity(marker) instanceof WorkSiteBlockEntity w) || w.hasZone()) return false;
        WorkZone z = w.zoneForEdit();
        int n = z.setRect(WorkZone.SURFACE, z.cellX(minX), z.cellZ(minZ), z.cellX(maxX), z.cellZ(maxZ), true);
        w.zoneChanged();
        w.sync();
        if (n > 0 && s != null) SettlementService.notify(level, s, Component.translatable("message.hearthholm.pen_farm_zone").withStyle(ChatFormatting.GREEN));
        return n > 0;
    }
}
