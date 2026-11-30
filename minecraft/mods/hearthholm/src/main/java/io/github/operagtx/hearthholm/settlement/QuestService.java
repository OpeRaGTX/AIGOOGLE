package io.github.operagtx.hearthholm.settlement;

import io.github.operagtx.hearthholm.block.TownHallDeskBlock;
import io.github.operagtx.hearthholm.block.TownHallDeskBlockEntity;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.CraftPlanner;
import io.github.operagtx.hearthholm.crafting.Mint;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.town.Caravan;
import io.github.operagtx.hearthholm.town.MerchantArchetype;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;
import java.util.*;
import static io.github.operagtx.hearthholm.settlement.SettlementService.*;

/** Wave S1 (pure move out of SettlementService): the side quests (story quests, the quest dialog actions, the master's pickaxe quest). SettlementService keeps the public methods as delegates. */
public final class QuestService {
    private QuestService() {}

    public static void startStoryQuest(ServerPlayer player, ServerLevel level, Settlement s, String questId) {
        var q = io.github.operagtx.hearthholm.quest.StoryQuests.get(questId);
        if (q == null) return;
        if (!q.isServerEligible(s.residents)) {
            player.sendSystemMessage(Component.translatable("quest.hearthholm.requirements_not_met").withStyle(ChatFormatting.RED));
            return;
        }
        if (io.github.operagtx.hearthholm.quest.StoryQuests.WOLF_MADNESS_ID.equals(questId)) {
            io.github.operagtx.hearthholm.quest.WolfMadnessQuest.start(level, s, player);
            return;
        }
        s.setQuestState(questId, "dialog_pending");
        manager(level).setDirty();

        SettlerEntity miner = null;
        int maxLvl = -1;
        for (ResidentRecord r : s.residents) {
            if (r.profession.equals(Professions.MINER.id()) && r.level >= 3) {
                if (level.getEntity(r.uuid) instanceof SettlerEntity se && se.isAlive()) {
                    if (r.level > maxLvl) {
                        maxLvl = r.level;
                        miner = se;
                    }
                }
            }
        }
        if (miner != null) {
            miner.approachPlayerForQuest(player, questId);
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.miner_approaching", miner.getName()).withStyle(ChatFormatting.GOLD));
        } else {
            Component title = Component.translatable("quest.hearthholm." + questId + ".title");
            Component speaker = Component.translatable("quest.hearthholm.speaker.foreman");
            ServerPlayNetworking.send(player, new Payloads.OpenQuestDialog(0, questId, 0, title, speaker, 0, Professions.MINER.id()));
        }
    }

    public static void handleQuestAction(ServerPlayer player, Payloads.QuestAction a) {
        ServerLevel level = player.level();
        SettlerEntity settler = level.getEntity(a.entityId()) instanceof SettlerEntity se ? se : null;
        Settlement s = settler != null ? settler.settlement() : null;
        if (s == null) {
            for (Settlement candidate : manager(level).all()) {
                if (candidate.contains(level.dimension(), BlockPos.containing(player.position()))
                        || candidate.isQuestActive(a.questId())
                        || (settler != null && settler.getUUID().toString().equals(candidate.quests.get("wolf_madness:wanderer")))) {
                    s = candidate;
                    break;
                }
            }
        }
        if (s == null) return;

        if (a.action() == Payloads.QuestAction.ACCEPT) {
            if (io.github.operagtx.hearthholm.quest.StoryQuests.WOLF_MADNESS_ID.equals(a.questId())) {
                io.github.operagtx.hearthholm.quest.WolfMadnessQuest.onDialogAccept(player, s, settler);
                return;
            }
            s.setQuestState(a.questId(), "active");
            if (settler != null) {
                settler.clearQuestApproach();
                settler.showBubble(Component.translatable("quest.hearthholm.masters_pickaxe.miner_waiting"), 160);
            }
            Identifier pickaxeId = BuiltInRegistries.ITEM.getKey(ModItems.OBSIDIAN_PICKAXE);
            if (s.orders.stream().noneMatch(o -> o.id().equals(pickaxeId))) {
                s.orders.add(new Settlement.Order(ModItems.OBSIDIAN_PICKAXE, 1));
            }
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.quest_accepted",
                    Component.translatable("quest.hearthholm." + a.questId() + ".title")).withStyle(ChatFormatting.GREEN));
            player.playSound(SoundEvents.PLAYER_LEVELUP, 0.7f, 1.2f);
            manager(level).setDirty();
        } else if (a.action() == Payloads.QuestAction.DETAILS) {
            if (settler != null) {
                Component title = Component.translatableWithFallback("quest.hearthholm." + a.questId() + ".title", "Задание");
                Component speaker = "wolf_madness".equals(a.questId())
                        ? Component.translatableWithFallback("quest.hearthholm.speaker.wanderer", "Путник (" + settler.getName().getString() + ")", settler.getName())
                        : Component.translatableWithFallback("quest.hearthholm.speaker.miner", settler.getName().getString() + " (Шахтёр)", settler.getName());
                ServerPlayNetworking.send(player, new Payloads.OpenQuestDialog(
                        settler.getId(), a.questId(), 1, title, speaker, settler.profile().appearance(), settler.professionId()
                ));
            }
        } else if (a.action() == Payloads.QuestAction.CANCEL) {
            if (settler != null) {
                settler.clearQuestApproach();
                settler.showBubble(Component.literal("..."), 6000);
            }
        }
    }

    public static void completeMastersPickaxeQuest(ServerLevel level, Settlement s, SettlerEntity miner) {
        if (!s.isQuestActive("masters_pickaxe")) return;
        s.setQuestState("masters_pickaxe", "completed");
        s.addRenown(30);
        miner.addThought("masters_tool", 30, 72000L);

        if (!miner.getMainHandItem().is(ModItems.OBSIDIAN_PICKAXE)) {
            for (int i = 0; i < miner.inventory().getContainerSize(); i++) {
                ItemStack st = miner.inventory().getItem(i);
                if (st.is(ModItems.OBSIDIAN_PICKAXE)) {
                    ItemStack old = miner.getMainHandItem();
                    miner.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, st);
                    miner.inventory().setItem(i, old);
                    break;
                }
            }
        }

        miner.showBubble(Component.translatable("quest.hearthholm.masters_pickaxe.miner_complete"), 200);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.quest_masters_pickaxe_done").withStyle(ChatFormatting.GOLD));
        level.playSound(null, miner.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0f, 1.0f);
        manager(level).setDirty();
    }
}
