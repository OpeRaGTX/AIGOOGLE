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
 * Wave N5 (BlueprintLibrary) filled {@link #RARE_BLUEPRINT_IDS}; once every rare plan is unlocked (by tier or by scroll), expeditions
 * grant bonus Hearth Marks instead of a blueprint scroll.
 */
public final class ExpeditionRewards {
    /** Wave N5: the rare plans a blueprint scroll can unlock before the town tier does. */
    public static final List<String> RARE_BLUEPRINT_IDS = List.of("bathhouse", "library", "manor");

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
                if (!io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.isUnlocked(io.github.operagtx.hearthholm.Hearthholm.id(id), s.tier().index(), s.civic.unlocked)) locked.add(id);   // wave N5: a plan the tier already opens is no reward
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
