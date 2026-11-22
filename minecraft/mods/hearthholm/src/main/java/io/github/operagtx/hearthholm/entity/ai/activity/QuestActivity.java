package io.github.operagtx.hearthholm.entity.ai.activity;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.network.Payloads;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Runs up to the player when a story quest begins, carrying a speech bubble '...'
 * and opening the RPG dialogue on arrival.
 */
public final class QuestActivity implements Activity {
    private final SettlerEntity s;
    private int repath;
    private int ticks;

    public QuestActivity(SettlerEntity s) {
        this.s = s;
    }

    @Override
    public boolean wants() {
        return s.questPlayerTarget() != null && s.questPlayerTarget().isAlive() && s.questPlayerTarget().level() == s.level();
    }

    @Override
    public void start() {
        if (s.isSleeping()) s.stopSleeping();
        repath = 0;
        ticks = 0;
        s.showBubble(Component.literal("..."), 6000);
    }

    @Override
    public boolean tick() {
        ServerPlayer target = s.questPlayerTarget();
        String questId = s.questApproachingId();
        if (target == null || !target.isAlive() || target.level() != s.level() || questId == null) {
            s.clearQuestApproach();
            return false;
        }
        ticks++;
        double d2 = s.distanceToSqr(target);
        if (d2 <= 9.0) {
            s.getNavigation().stop();
            s.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
            Component title = Component.translatableWithFallback("quest.hearthholm." + questId + ".title", "Задание");
            Component speaker = "wolf_madness".equals(questId)
                    ? Component.translatableWithFallback("quest.hearthholm.speaker.wanderer", "Путник (" + s.getName().getString() + ")", s.getName())
                    : Component.translatableWithFallback("quest.hearthholm.speaker.miner", s.getName().getString() + " (Шахтёр)", s.getName());
            ServerPlayNetworking.send(target, new Payloads.OpenQuestDialog(
                    s.getId(), questId, 0, title, speaker, s.profile().appearance(), s.professionId()
            ));
            s.clearQuestApproach();
            return false;
        }

        if (--repath <= 0) {
            repath = 15;
            s.getNavigation().moveTo(target, 1.25 * s.moveFactor());
        }

        if (ticks > 600) {
            s.clearQuestApproach();
            return false;
        }
        return true;
    }

    @Override
    public void stop() {
        s.getNavigation().stop();
    }
}
