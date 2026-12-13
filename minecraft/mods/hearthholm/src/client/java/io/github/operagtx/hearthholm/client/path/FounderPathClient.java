package io.github.operagtx.hearthholm.client.path;

import io.github.operagtx.hearthholm.client.screen.HhTheme;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/** NEW1: the client side of the founder's path - the done steps, step icons and the "step done" toast. */
public final class FounderPathClient {
    public static final int STEPS = 7;
    private static int done, daily = -1;
    private static boolean dailyDone;

    private FounderPathClient() {}

    public static int done() { return done; }

    public static boolean isDone(int step) { return (done & 1 << step) != 0; }

    public static int count() { return Integer.bitCount(done); }

    /** QST1: today's task (a deed id, -1 unknown) and whether it is done. */
    public static int daily() { return daily; }

    public static boolean dailyDone() { return dailyDone; }

    public static ItemStack dailyIcon(int deed) {
        return deed == io.github.operagtx.hearthholm.town.path.FounderPath.BUY ? new ItemStack(Items.EMERALD) : icon(deed);
    }

    public static boolean complete() { return count() >= STEPS; }

    public static ItemStack icon(int step) {
        return switch (step) {
            case 0 -> new ItemStack(ModBlocks.TOWN_HALL_DESK);
            case 1 -> new ItemStack(Items.BED.white());
            case 2 -> new ItemStack(ModBlocks.FARM_MARKER);
            case 3 -> new ItemStack(ModItems.HEARTH_MARK);
            case 4 -> new ItemStack(ModBlocks.CONTRACT_BOARD);
            case 5 -> new ItemStack(ModBlocks.TOURNAMENT_TABLE);
            case 6 -> new ItemStack(Items.BELL);
            default -> new ItemStack(ModItems.FOUNDERS_CHRONICLE);
        };
    }

    /** The reward item of a step, mirrored from the server table (shown in the book and the toast). */
    public static ItemStack reward(int step) {
        return io.github.operagtx.hearthholm.town.path.FounderPath.reward(step);
    }

    public static void receive(Payloads.PathView v) {
        done = v.done();
        daily = v.daily();
        dailyDone = v.dailyDone();
        if (v.fresh() == io.github.operagtx.hearthholm.town.path.FounderPath.DAILY_TOAST)
            Minecraft.getInstance().gui.toastManager().addToast(new StepToast(-1 - v.daily(), v.marks()));
        else if (v.fresh() >= 0) Minecraft.getInstance().gui.toastManager().addToast(new StepToast(v.fresh(), v.marks()));
    }

    /** A dark card with a gold edge: step icon, "Founder's path · 3/7", the step name and what it paid. */
    static final class StepToast implements Toast {
        private static final int W = 176, H = 32;
        private final int step, count;
        private final long marks;
        private Visibility visibility = Visibility.SHOW;

        StepToast(int step, long marks) {
            this.step = step;
            this.marks = marks;
            this.count = FounderPathClient.count();
        }

        @Override public int width() { return W; }
        @Override public int height() { return H; }
        @Override public Visibility getWantedVisibility() { return visibility; }

        @Override
        public void update(ToastManager manager, long ms) {
            visibility = ms >= 6000 * manager.getNotificationDisplayTimeMultiplier() ? Visibility.HIDE : Visibility.SHOW;
        }

        @Override
        public @Nullable SoundEvent getSoundEvent() { return SoundEvents.UI_TOAST_CHALLENGE_COMPLETE; }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, Font font, long ms) {
            g.fill(0, 0, W, H, HhTheme.BORDER_DARK);
            g.fill(1, 1, W - 1, H - 1, HhTheme.BG_TOP);
            g.fill(1, 1, 3, H - 1, step < 0 ? HhTheme.CYAN : HhTheme.ACCENT);
            g.fill(7, 6, 27, 26, HhTheme.INSET);
            boolean day = step < 0, all = step >= STEPS;
            int deed = -1 - step;
            g.item(day ? dailyIcon(deed) : icon(step), 9, 8);
            Component head = day ? Component.translatable("daily.hearthholm.toast")
                    : all ? Component.translatable("path.hearthholm.toast_all")
                    : Component.translatable("path.hearthholm.toast", count, STEPS);
            g.text(font, head, 33, 4, day ? HhTheme.CYAN : HhTheme.ACCENT, false);
            Component name = Component.translatable(day ? "daily.hearthholm.kind" + deed
                    : all ? "path.hearthholm.complete_short" : "path.hearthholm.step" + step);
            g.text(font, font.substrByWidth(name, W - 38).getString(), 33, 13, HhTheme.TITLE, false);
            ItemStack r = day ? io.github.operagtx.hearthholm.town.path.FounderPath.dailyItem() : reward(step);
            if (day && marks > 0) {
                g.text(font, Component.translatable("daily.hearthholm.reward_marks", marks), 33, 22, HhTheme.DIM, false);
                return;
            }
            Component pay = marks > 0 ? Component.translatable("path.hearthholm.reward_marks", marks, r.getCount(), r.getHoverName())
                    : Component.translatable("path.hearthholm.reward_item", r.getCount(), r.getHoverName());
            g.text(font, font.substrByWidth(pay, W - 38).getString(), 33, 22, HhTheme.DIM, false);
        }
    }
}
