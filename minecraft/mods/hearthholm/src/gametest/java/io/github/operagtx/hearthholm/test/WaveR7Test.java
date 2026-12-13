package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.core.*;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.*;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.skills.*;
import io.github.operagtx.hearthholm.crafting.*;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.test.harness.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.*;
import net.minecraft.util.ProblemReporter;
import com.mojang.serialization.JsonOps;
import java.util.*;
import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

final class WaveR7Test {
    private final List<String> failures = new ArrayList<>();
    private void check(boolean ok,String label) {
        if (!ok) { failures.add(label); log("R7 FAIL " + label); }
    }
    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        new WaveR7Test().exercise(ctx,sp);
    }
    private void exercise(ClientGameTestContext ctx,TestSingleplayerContext sp) {
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        UUID[] resident = new UUID[1];
        sp.getServer().runOnServer(server -> {
            var l = server.overworld(); var p = player(server); var st = town(server);
            topUp(server,1);
            var e = settlers(server).getFirst(); resident[0] = e.getUUID();
            e.setFamily(FamilyData.adult(SettlementService.day(l))); e.setNoAi(true); e.markArrived();
            e.setProfession(Professions.BUILDER);
            var stock = Storage.resolve(l,st.storagePositions());
            Storage.take(stock,x -> x.is(ModItems.HEARTH_MARK),10000);
            Storage.insert(stock,new ItemStack(ModItems.HEARTH_MARK,10));
            e.setXp(e.professionId(),Balance.LEVEL_XP[1]);
            check(!PerkShop.buy(p,e,"builder_fast"),"level 2 refused");
            e.setXp(e.professionId(),Balance.LEVEL_XP[2]);
            check(!PerkShop.buy(p,e,"builder_fast") && stock(server,ModItems.HEARTH_MARK)==10,"10 marks refused");
            Storage.insert(stock,new ItemStack(ModItems.HEARTH_MARK,15));
            e.setXp(e.professionId(),Balance.LEVEL_XP[4]);
            check(!PerkShop.buy(p,e,"builder_thrift"),"previous skill required");
            check(PerkShop.buy(p,e,"builder_fast") && stock(server,ModItems.HEARTH_MARK)==0,"exact 25 marks");
            Storage.insert(stock,new ItemStack(ModItems.HEARTH_MARK,64));
            Storage.insert(stock,new ItemStack(ModItems.HEARTH_MARK,36));
            SettlementService.openSettler(p,e);
        });
        ctx.waitForScreen(io.github.operagtx.hearthholm.client.screen.SettlerScreen.class); ctx.waitTicks(12); ctx.takeScreenshot("hh_r7_skills");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        sp.getServer().runOnServer(server -> {
            var l = server.overworld(); var p = player(server); var st = town(server);
            var e = (SettlerEntity)l.getEntity(resident[0]);
            var stock = Storage.resolve(l,st.storagePositions());
            check(PerkShop.buy(p,e,"builder_thrift") && stock(server,ModItems.HEARTH_MARK)==0,"exact 100 marks");
            var out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING,l.registryAccess());
            e.saveWithoutId(out);
            var clone = ModEntities.SETTLER.create(l,EntitySpawnReason.LOAD);
            clone.load(TagValueInput.create(ProblemReporter.DISCARDING,l.registryAccess(),out.buildResult()));
            check(clone.perks.equals(e.perks),"entity round trip");
            var json = ResidentRecord.CODEC.encodeStart(JsonOps.INSTANCE,e.record()).getOrThrow();
            check(ResidentRecord.CODEC.parse(JsonOps.INSTANCE,json).getOrThrow().perks.equals(e.perks),"resident round trip");
            json.getAsJsonObject().remove("perks");
            check(ResidentRecord.CODEC.parse(JsonOps.INSTANCE,json).getOrThrow().perks.isEmpty(),"legacy resident record");
            e.setProfession(Professions.GUARD); e.setXp(e.professionId(),Balance.LEVEL_XP[4]);
            e.perks.add("guard_bodyguard");
            var hp=e.getMaxHealth(); var atk=e.getAttributeValue(Attributes.ATTACK_DAMAGE);
            for (Item armor : List.of(Items.IRON_HELMET,Items.IRON_CHESTPLATE,Items.IRON_LEGGINGS,Items.IRON_BOOTS))
                Storage.insert(stock,new ItemStack(armor));
            Storage.insert(stock,new ItemStack(ModItems.HEARTH_MARK,50));
            check(SettlementService.promote(p,e,st) && e.xp(Professions.KNIGHT_ID)==0 && e.level(Professions.KNIGHT_ID)==1,"rank starts at one");
            check(e.getMaxHealth()>=hp && e.getAttributeValue(Attributes.ATTACK_DAMAGE)>=atk && Perks.active(e,"guard_bodyguard"),"rank keeps strength and skill");
            e.perks.add("knight_oath"); check(!PerkHooks.allowDeath(e,l.damageSources().generic(),999)
                    && PerkHooks.allowDeath(e,l.damageSources().generic(),999),"oath once per day");
            e.setProfession(Professions.ARCHER); e.setXp(e.professionId(),Balance.LEVEL_XP[4]);
            check(SettlementService.promote(p,e,st) && e.isArcherStealthed(),"promoted archer keeps stealth");
            e.setProfession(Professions.HAULER); e.perks.addAll(List.of("hauler_legs","hauler_bag")); e.refreshCombatStats();
            check(e.inventory().getContainerSize()==18+Balance.HAULER_BAG_SLOTS && e.getAttributeValue(Attributes.MOVEMENT_SPEED)>.5,"hauler speed and bag");
            e.setProfession(Professions.COOK); e.perks.addAll(List.of("cook_hearty","cook_feast"));
            var bread = new ItemStack(Items.BREAD); var regular = Storage.nutrition(bread);
            ArtisanSkills.batch(e,Map.of(Items.WHEAT,3),bread);
            check(Storage.nutrition(bread)==(int)Math.ceil(regular*1.25) && bread.getOrDefault(ModComponents.COOK_MARK,0)==3,"meal components");
            int before=stock(server,Items.BREAD); Storage.insert(stock,bread.copy());
            check(stock(server,Items.BREAD)==before+1,"warehouse counts marked food");
            e.eat(bread.copy()); check(e.hasEffect(net.minecraft.world.effect.MobEffects.REGENERATION),"resident eats feast");
            e.setProfession(Professions.SMITH); e.perks.addAll(List.of("smith_armorer","smith_temper"));
            var sword=new ItemStack(Items.IRON_SWORD); ArtisanSkills.batch(e,Map.of(),sword);
            check(sword.getEnchantments().size()==2,"smith enchantments");
            check(Recipes.usable(l,Items.STONE,Workshop.MASONRY,false,true).stream().anyMatch(o -> !o.cooking()),"mason without furnace");
            extras(l,e);
            var water=O.offset(-6,5,6);
            for (var pos : BlockPos.betweenClosed(water.offset(-5,-1,-5),water.offset(5,4,6))) {   // a 3x3 pond sunk into the lawn
                int dx=Math.abs(pos.getX()-water.getX()), dz=Math.abs(pos.getZ()-water.getZ()), dy=pos.getY()-water.getY();
                l.setBlock(pos,dy==-1 ? Blocks.DIRT.defaultBlockState() : dy==0 ? (dx<=1 && dz<=1 ? Blocks.WATER.defaultBlockState()
                        : Blocks.GRASS_BLOCK.defaultBlockState()) : Blocks.AIR.defaultBlockState(),2);
            }
            e.teleportTo(water.getX()+2.5,water.getY()+1,water.getZ()+.5);
            e.setProfession(Professions.FISHER); e.perks.add("fisher_net");
            var task=FishingNet.work(e,l,water,water);
            if (task!=null) for(int i=0;i<20 && task.tick(e)==io.github.operagtx.hearthholm.entity.ai.Task.Status.RUNNING;i++) {}
            if (l.getBlockEntity(water) instanceof FishingNet net) {
                int old=Balance.NET_CATCH_TICKS;
                try { Balance.NET_CATCH_TICKS=1; for(int i=0;i<3;i++) FishingNet.tick(l,water,net.getBlockState(),net); }
                finally { Balance.NET_CATCH_TICKS=old; }
                check(!net.catchBox.isEmpty() && net.getBlockState().getValue(FishingNetBlock.FULL),"net catches fish");
            } else check(false,"fisher places net");
            camera(p,water);
        });
        sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(60); sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true)); ctx.waitTicks(3); ctx.takeScreenshot("hh_r7_net");
        sp.getServer().runOnServer(server -> {
            var l=server.overworld(); var e=(SettlerEntity)l.getEntity(resident[0]); var p=player(server);
            var water=O.offset(-6,5,6);
            var net=(FishingNet)l.getBlockEntity(water);
            if (net != null) {
                var task=FishingNet.work(e,l,water,water);
                if (task!=null) for(int i=0;i<20 && task.tick(e)==io.github.operagtx.hearthholm.entity.ai.Task.Status.RUNNING;i++) {}
                check(net.catchBox.isEmpty() && !net.getBlockState().getValue(FishingNetBlock.FULL),"net emptied");
            }
            e.setProfession(Professions.HERDER); e.setXp(e.professionId(),Balance.LEVEL_XP[2]);
            Storage.insert(Storage.resolve(l,town(server).storagePositions()),new ItemStack(ModItems.HEARTH_MARK,25));
            check(PerkShop.buy(p,e,"herder_hunter"),"hunter purchase");
            var dog=Hunting.dog(e); check(dog!=null,"bound shepherd dog");
            if(dog!=null) {
                dog.snapTo(e.getX()+1,e.getY(),e.getZ(),0,0);
                dog.setNoAi(true); dog.setYHeadRot(15); dog.setYBodyRot(15);
                var cow = EntityTypes.COW.create(l,EntitySpawnReason.COMMAND);
                cow.snapTo(dog.getX()+.4,dog.getY(),dog.getZ(),0,0);
                l.addFreshEntity(cow); cow.setHealth(1);
                // wave W4: the dog, like its herder, hunts only inside drawn hunting grounds - a buried marker, all of its grid drawn
                var marker=e.blockPosition().below(2);
                l.setBlock(marker,ModBlocks.HUNT_MARKER.defaultBlockState(),3);
                SettlementService.onWorkSitePlaced(l,marker,null);
                if (l.getBlockEntity(marker) instanceof io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity w) {
                    var z=w.zoneForEdit();
                    z.setRect(io.github.operagtx.hearthholm.zone.WorkZone.SURFACE,0,0,z.size()-1,z.size()-1,true);
                    w.zoneChanged();
                }
                check(io.github.operagtx.hearthholm.entity.ai.jobs.HerderJob.huntable(l,town(server),cow),"quarry inside the hunting grounds");
                Hunting.track(e,cow); cow.setNoAi(true);
                dog.tickCount=15; dog.assist(l);
                check(!cow.isAlive(),"dog strikes owner's quarry");
                e.perks.add("herder_butcher");
                int meat=e.count(s -> s.is(Items.BEEF)), leather=e.count(s -> s.is(Items.LEATHER));
                Hunting.finish(e,cow,true);
                check(e.count(s -> s.is(Items.BEEF))==meat+Balance.HUNT_EXTRA_MEAT
                        && e.count(s -> s.is(Items.LEATHER))==leather+Balance.BUTCHER_EXTRA,"hunt bonuses");
                dog.assist(l);
                check(!dog.getMainHandItem().isEmpty(),"carries fresh drops in mouth");
                if (!dog.getMainHandItem().isEmpty()) {
                    var item=dog.getMainHandItem().getItem(); int amount=dog.getMainHandItem().getCount();
                    int held=e.count(s -> s.is(item));
                    dog.assist(l);
                    check(dog.getMainHandItem().isEmpty() && e.count(s -> s.is(item))==held+amount,"hands loot to herder");
                }
                var pet=EntityTypes.COW.create(l,EntitySpawnReason.COMMAND);   // the dog's mouth is empty here, so it would bite
                pet.snapTo(dog.getX()+.4,dog.getY(),dog.getZ(),0,0); pet.setBaby(true); l.addFreshEntity(pet); pet.setNoAi(true);
                Hunting.track(e,pet); float health=pet.getHealth(); dog.assist(l);
                check(dog.getMainHandItem().isEmpty() && health==pet.getHealth(),"calf protected"); pet.discard();
                dog.setItemSlot(EquipmentSlot.MAINHAND,e.takeFirst(s -> s.is(Items.BEEF),2));   // the catch, staged for the photo
                // the photo: herder and dog on the lawn by the pond, the dog side-on with the catch in its mouth
                // (farther than arm's reach, or the dog hands the catch over at once)
                e.snapTo(water.getX()+4.5,water.getY()+1,water.getZ()-1,120,0); e.setYHeadRot(120); e.setYBodyRot(120);
                dog.snapTo(water.getX()+2.4,water.getY()+1,water.getZ()+1.5,35,0); dog.setYHeadRot(35); dog.setYBodyRot(35);
                p.teleportTo(l,water.getX()+3.6,water.getY()+2.2,water.getZ()+4.2,Set.of(),165f,22f,false);
            }
        });
        sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(80); sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true)); ctx.waitTicks(3); ctx.takeScreenshot("hh_r7_dog");
        sp.getServer().runOnServer(server -> {
            var l=server.overworld(); var e=(SettlerEntity)l.getEntity(resident[0]); var dog=Hunting.dog(e);
            if(dog!=null) { dog.hurtServer(l,l.damageSources().generic(),1000); check(dog.isAlive() && dog.getHealth()==1,"dog survives lethal hit"); }
        });
        log("R7 RESULT: fails="+failures.size()+" "+failures);
        if(!failures.isEmpty()) throw new AssertionError(failures);
    }
    private void extras(ServerLevel level, SettlerEntity e) {
        int thrift=Balance.THRIFT_PERCENT, twice=Balance.DOUBLE_PERCENT, fruit=Balance.FARM_BOUNTY_PERCENT,
                build=Balance.BUILDER_THRIFT_PERCENT, arrows=Balance.ARROW_SAVE_PERCENT, treasure=Balance.TREASURE_PERCENT;
        try {
            Balance.THRIFT_PERCENT=Balance.DOUBLE_PERCENT=Balance.FARM_BOUNTY_PERCENT=Balance.BUILDER_THRIFT_PERCENT=
                    Balance.ARROW_SAVE_PERCENT=Balance.TREASURE_PERCENT=100;
            for (var trade : List.of(Professions.CARPENTER,Professions.MASON)) {
                e.setProfession(trade); e.inventory().clearContent(); e.perks.addAll(Perks.forProfession(trade.id()));
                ArtisanSkills.batch(e,Map.of(Items.OAK_LOG,1),new ItemStack(Items.OAK_PLANKS,4));
                check(e.count(s->s.is(Items.OAK_LOG))==1,"ingredient refund "+trade.id());
                if(trade==Professions.CARPENTER) check(e.count(s->s.is(Items.OAK_PLANKS))==4,"extra batch");
            }
            e.setProfession(Professions.BUILDER); e.store(new ItemStack(Items.STONE));
            check(CitySkills.delay(e,100)==80 && CitySkills.payBlock(e,Items.STONE) && e.hasItem(Items.STONE),"builder delay and cost");
            e.setProfession(Professions.FARMER); e.perks.addAll(Perks.forProfession(e.professionId()));
            FieldSkills.bounty(e,Blocks.WHEAT);
            check(e.count(s->s.is(Items.WHEAT))==1,"extra wheat");
            var site=(io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity)level.getBlockEntity(FARM);
            site.setWorkerId(e.getUUID());
            var pos=FARM.offset(1,0,1);
            level.setBlock(pos.below(),Blocks.FARMLAND.defaultBlockState(),3);
            level.setBlock(pos,Blocks.WHEAT.defaultBlockState(),3);
            int growth=Balance.FARM_GROWTH_PERCENT;
            try {
                Balance.FARM_GROWTH_PERCENT=4096*256;
                FieldSkills.pulse(e,level);
                check(level.getBlockState(pos).getValue(net.minecraft.world.level.block.CropBlock.AGE)>0,"extra field growth");
            } finally { Balance.FARM_GROWTH_PERCENT=growth; }
            e.setProfession(Professions.FISHER); e.perks.add("fisher_treasure");
            check(FishingNet.rod(e)==net.minecraft.world.level.storage.loot.BuiltInLootTables.FISHING_TREASURE,"treasure table");
            e.setProfession(Professions.ARCHER); e.perks.add("archer_arrows"); e.store(new ItemStack(Items.ARROW));
            check(PerkHooks.spendArrow(e) && e.hasItem(Items.ARROW),"arrow conserved");
            var ally = ModEntities.SETTLER.create(level,EntitySpawnReason.COMMAND);
            ally.setup(e.profile(),e.settlementId()); ally.markArrived(); ally.setNoAi(true);
            ally.snapTo(e.getX()+1,e.getY(),e.getZ(),0,0); level.addFreshEntity(ally);
            e.setProfession(Professions.GUARD);
            check(PerkHooks.damage(e,20)==15,"bodyguard near resident");
            e.teleportTo(e.getX(),e.getY()+40,e.getZ());
            check(PerkHooks.damage(e,20)==20,"bodyguard alone");
            e.teleportTo(ally.getX()+1,ally.getY(),ally.getZ());
            e.setProfession(Professions.HEALER); e.perks.addAll(Perks.forProfession(e.professionId()));
            ally.setHealth(ally.getMaxHealth()*.8f);
            check(io.github.operagtx.hearthholm.entity.ai.jobs.HealerJob.findPatient(e,4,x -> x==ally)==ally,"medic treats at 80 percent");
            check(!PerkHooks.allowDeath(ally,level.damageSources().generic(),999) && ally.getHealth()==Balance.LAST_CHANCE_HEALTH
                    && PerkHooks.allowDeath(ally,level.damageSources().generic(),999),"one rescue per healer per day");
            e.setProfession(Professions.CAVALRYMAN); e.perks.addAll(List.of("warrior_dash","cavalryman_banner"));
            e.tickCount=40; e.skillState.tick(e,level);
            check(ally.hasEffect(ModEffects.RALLIED),"banner rallies ally");
            var zombie=EntityTypes.HUSK.create(level,EntitySpawnReason.COMMAND);
            zombie.snapTo(e.getX()+6,e.getY(),e.getZ(),0,0); zombie.setNoAi(true); level.addFreshEntity(zombie);
            e.setTarget(zombie); e.setOnGround(true); zombie.setOnGround(true); e.skillState.tick(e,level);
            check(e.skillState.dashHit(e) && e.getDeltaMovement().horizontalDistance()>1,"dismounted dash");
            e.setTarget(null); e.setDeltaMovement(0,0,0); e.setProfession(Professions.CROSSBOWMAN); e.perks.add("crossbowman_blast");
            var bolt=net.minecraft.world.entity.projectile.ProjectileUtil.getMobArrow(e,new ItemStack(Items.ARROW),1,new ItemStack(Items.CROSSBOW));
            for(int i=1;i<=Balance.BLAST_EVERY;i++) {
                e.skillState.markArrow(e,bolt,true); check(bolt.entityTags().contains("hh_blast")==(i==Balance.BLAST_EVERY),"bolt "+i);
            }
            ally.teleportTo(zombie.getX()+1,zombie.getY(),zombie.getZ());
            float zh=zombie.getHealth(), ah=ally.getHealth();
            PerkHooks.blast(bolt,new net.minecraft.world.phys.EntityHitResult(zombie));
            check(zombie.getHealth()<zh && ally.getHealth()==ah,"blast only hits enemies");
            zombie.discard(); ally.discard();
        } finally {
            Balance.THRIFT_PERCENT=thrift; Balance.DOUBLE_PERCENT=twice; Balance.FARM_BOUNTY_PERCENT=fruit;
            Balance.BUILDER_THRIFT_PERCENT=build; Balance.ARROW_SAVE_PERCENT=arrows; Balance.TREASURE_PERCENT=treasure;
        }
    }

    private static void camera(ServerPlayer p,BlockPos at) {
        p.teleportTo(p.level(),at.getX()+.5,at.getY()+2,at.getZ()+4.5,Set.of(),180f,35f,false);
    }
}