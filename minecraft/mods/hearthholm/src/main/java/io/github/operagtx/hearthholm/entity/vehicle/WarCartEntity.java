package io.github.operagtx.hearthholm.entity.vehicle;

import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.town.war.Armies;
import io.github.operagtx.hearthholm.town.war.WarRules;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Wave WAR3: the war cart - a covered cart pulled by a mule, made by the carpenter. It goes with the army (the march
 * engine gives it the tail of the formation), carries 27 slots of loot and can be smashed (60 HP): then its cargo
 * spills on the field. The town's managers open it with a right click.
 */
public class WarCartEntity extends PathfinderMob {
    public static final int SLOTS = 27;
    private final SimpleContainer cargo = new SimpleContainer(SLOTS);
    private @Nullable UUID campaign, town;
    private int repath;

    public WarCartEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes().add(Attributes.MAX_HEALTH, 60).add(Attributes.MOVEMENT_SPEED, 0.27)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.9).add(Attributes.ARMOR, 4).add(Attributes.FOLLOW_RANGE, 64)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
    }

    public SimpleContainer cargo() { return cargo; }
    public @Nullable UUID campaign() { return campaign; }
    public @Nullable UUID town() { return town; }

    public void bind(@Nullable UUID campaign, @Nullable UUID town) {
        this.campaign = campaign;
        this.town = town;
    }

    /** Free room for one more stack (or merging into one). */
    public boolean canTake(ItemStack st) { return cargo.canAddItem(st); }

    public ItemStack take(ItemStack st) { return cargo.addItem(st); }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        Armies.Goal g = Armies.goal(getUUID());
        if (g == null) { getNavigation().stop(); return; }
        double d2 = position().distanceToSqr(g.pos());
        if (d2 > 28 * 28) {   // left behind: catch up (as stragglers do)
            Vec3 p = g.pos();
            teleportTo(p.x, p.y, p.z);
            getNavigation().stop();
            return;
        }
        if (d2 > 2.5 * 2.5) {
            if (--repath <= 0 || getNavigation().isDone()) {
                repath = 10;
                getNavigation().moveTo(g.pos().x, g.pos().y, g.pos().z, g.speed());
            }
        } else getNavigation().stop();
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer sp) {
            Settlement s = town == null ? null : SettlementManager.get(sp.level().getServer()).byId(town);
            if (s != null && !SettlementService.canManage(sp, s)) return InteractionResult.PASS;
            sp.openMenu(new SimpleMenuProvider((id, inv, p) -> ChestMenu.threeRows(id, inv, cargo), getName()));
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void die(DamageSource source) {
        if (level() instanceof ServerLevel sl && !isRemoved()) {
            for (ItemStack st : cargo.removeAllItems()) {
                var it = spawnAtLocation(sl, io.github.operagtx.hearthholm.town.war.War.unmark(st));
                if (campaign != null) WarRules.markDrop(it, campaign);
            }
            spawnAtLocation(sl, new ItemStack(Items.STICK, 6));
            spawnAtLocation(sl, new ItemStack(Items.LEAD));
        }
        super.die(source);
    }

    @Override public boolean removeWhenFarAway(double distance) { return false; }
    @Override public boolean isPushable() { return false; }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        cargo.storeAsItemList(out.list("Cargo", ItemStack.CODEC));
        out.storeNullable("Campaign", UUIDUtil.CODEC, campaign);
        out.storeNullable("Town", UUIDUtil.CODEC, town);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        cargo.fromItemList(in.listOrEmpty("Cargo", ItemStack.CODEC));
        campaign = in.read("Campaign", UUIDUtil.CODEC).orElse(null);
        town = in.read("Town", UUIDUtil.CODEC).orElse(null);
    }
}
