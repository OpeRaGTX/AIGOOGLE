package io.github.operagtx.hearthholm.block;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.registry.ModBlockEntities;
import io.github.operagtx.hearthholm.settlement.FallenHero;
import io.github.operagtx.hearthholm.town.Memorials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** Block entity storing which fallen settlement resident a Memorial Stone is dedicated to. */
public class MemorialStoneBlockEntity extends BlockEntity {
    private @Nullable UUID settlementId;
    private @Nullable UUID heroId;
    private Component heroName = Component.empty();
    private Identifier profession = Professions.UNEMPLOYED_ID;
    private int heroLevel = 1;
    private long deathDay = 1;
    private boolean defender;

    public MemorialStoneBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.MEMORIAL_STONE, pos, state);
    }

    public @Nullable UUID settlementId() { return settlementId; }
    public @Nullable UUID heroId() { return heroId; }
    public Component heroName() { return heroName; }
    public Identifier profession() { return profession; }
    public int heroLevel() { return heroLevel; }
    public long deathDay() { return deathDay; }
    public boolean defender() { return defender; }

    public void setSettlementId(@Nullable UUID settlementId) {
        this.settlementId = settlementId;
        setChanged();
    }

    public void setHero(FallenHero hero) {
        this.heroId = hero.id();
        this.heroName = hero.profile().listName();
        this.profession = hero.profession();
        this.heroLevel = hero.level();
        this.deathDay = hero.day();
        this.defender = hero.defender();
        setChanged();
    }

    public void clearHero() {
        this.heroId = null;
        this.heroName = Component.empty();
        this.profession = Professions.UNEMPLOYED_ID;
        this.heroLevel = 1;
        this.deathDay = 1;
        this.defender = false;
        setChanged();
    }

    @Override
    protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        out.storeNullable("Settlement", UUIDUtil.CODEC, settlementId);
        out.storeNullable("HeroId", UUIDUtil.CODEC, heroId);
        out.store("HeroName", ComponentSerialization.CODEC, heroName);
        out.putString("Profession", profession.toString());
        out.putInt("HeroLevel", heroLevel);
        out.putLong("DeathDay", deathDay);
        out.putBoolean("Defender", defender);
    }

    @Override
    protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        settlementId = in.read("Settlement", UUIDUtil.CODEC).orElse(null);
        heroId = in.read("HeroId", UUIDUtil.CODEC).orElse(null);
        heroName = in.read("HeroName", ComponentSerialization.CODEC).orElse(Component.empty());
        Identifier parsed = Identifier.tryParse(in.getStringOr("Profession", Professions.UNEMPLOYED_ID.toString()));
        profession = parsed != null ? parsed : Hearthholm.id("unemployed");
        heroLevel = Math.max(1, in.getIntOr("HeroLevel", 1));
        deathDay = Math.max(1L, in.getLongOr("DeathDay", 1L));
        defender = in.getBooleanOr("Defender", false);
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        super.preRemoveSideEffects(pos, state);
        if (level instanceof ServerLevel sl && settlementId != null) {
            Memorials.onStoneRemoved(sl, pos, settlementId);
        }
    }
}
