package io.github.operagtx.hearthholm.expedition;

import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Hook for rare blueprint rewards from world expeditions.
 * Wave N5 (BlueprintLibrary) fills {@link #RARE_BLUEPRINT_IDS}; while empty, expeditions
 * grant bonus Hearth Marks instead of a blueprint scroll.
 */
public final class ExpeditionRewards {
    /** Populated by N5; intentionally empty in N9 so N5/N6 zones remain untouched. */
    public static final List<String> RARE_BLUEPRINT_IDS = List.of();

    private ExpeditionRewards() {}

    public record BonusReward(@Nullable String unlockedBlueprintId, int bonusMarks) {
        public ItemStack marksStack() {
            return bonusMarks > 0 ? new ItemStack(ModItems.HEARTH_MARK, bonusMarks) : ItemStack.EMPTY;
        }
    }

    /** Grants an unowned rare blueprint if registered in N5, otherwise grants Hearth Marks. */
    public static BonusReward rollBonus(Settlement s, int danger, RandomSource rng) {
        if (!RARE_BLUEPRINT_IDS.isEmpty()) {
            List<String> locked = new ArrayList<>();
            for (String id : RARE_BLUEPRINT_IDS) {
                if (!s.civic.unlocked.contains(id)) locked.add(id);
            }
            if (!locked.isEmpty()) {
                String picked = locked.get(rng.nextInt(locked.size()));
                return new BonusReward(picked, 0);
            }
        }
        int marks = 4 + danger * 2 + rng.nextInt(3);
        return new BonusReward(null, marks);
    }
}
