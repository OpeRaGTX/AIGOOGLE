package io.github.operagtx.stagecraft.test;

import io.github.operagtx.stagecraft.*;
import io.github.operagtx.stagecraft.test.harness.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.*;
import static net.minecraft.world.InteractionHand.MAIN_HAND;

/** Runs against the installed jar. Only the fixture and assertions touch server internals. */
public final class StagecraftClientTest implements ClientGameTest {
    private ClientGameTestContext ctx;
    private TestServerContext server;
    private void brush() {
        equip(Stagecraft.BRUSH);
        var left = new BlockPos(-1,0,-1);
        var middle = new BlockPos(0,0,-1);
        var right = new BlockPos(1,0,-1);
        server.runOnServer(s -> {
            s.overworld().setBlockAndUpdate(left,Blocks.BRICKS.defaultBlockState());
            s.overworld().setBlockAndUpdate(middle,Blocks.CHEST.defaultBlockState());
            s.overworld().setBlockAndUpdate(right,Blocks.BRICKS.defaultBlockState());
        });
        ctx.waitTicks(5);
        block(left); block(right);
        waitScreen("BrushScreen");
        click("Материал • minecraft:stone");
        ctx.takeScreenshot("materials");
        click("Назад");
        click("Показать форму");
        air();
        waitScreen("BrushScreen");
        ctx.takeScreenshot("brush");
        click("Фигуры");
        click("Сохранить просмотренную форму");
        click("Подтвердить замену");
        air();
        click("Фигуры");
        click("Загрузить от первого угла");
        air();
        waitScreen("BrushScreen");
        click("Применить");
        for (int i=0;i<4;i++) {
            Block expected = i%2==0 ? Blocks.STONE : Blocks.BRICKS;
            ctx.waitFor(mc -> mc.level.getBlockState(left).is(expected) && mc.level.getBlockState(right).is(expected),50);
            server.runOnServer(s -> require(s.overworld().getBlockState(middle).is(Blocks.CHEST),"chest overwritten"));
            if (i<3) {
                air();
                waitScreen("BrushScreen");
                click(i%2==0?"Отменить правку":"Повторить");
            }
        }
        server.runOnServer(s -> {
            for (var pos : new BlockPos[]{left,middle,right}) s.overworld().setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        });
        log("BRUSH + CHEST PROTECTION + UNDO + REDO");
    }
    private void obstructionAndPreview() {
        server.runOnServer(s -> player(s).setGameMode(GameType.CREATIVE));
        equip(Stagecraft.WAND);
        interact("Studio");
        click("Сцены");
        ctx.takeScreenshot("mechanisms");
        click("Предпросмотр");
        ctx.waitFor(mc -> clientActor(mc).getZ()>4,120);
        ctx.waitFor(mc -> {
            require(!powered(mc,LEVER) && !powered(mc,BUTTON), "preview activated redstone");
            return clientActor(mc).getZ()<1.2;
        },160);
        server.runOnServer(s -> s.overworld().setBlockAndUpdate(SLAB.above(),Blocks.BRICKS.defaultBlockState()));
        equip(Items.STICK);
        answer("свет");
        ctx.waitFor(mc -> clientActor(mc).getZ()<-1,50);
        ctx.waitTicks(80);
        require(ctx.computeOnClient(mc -> mc.gui.screen()==null && !powered(mc,LEVER) && !powered(mc,BUTTON)),
            "interrupted take advanced dialogue or powered a control");
        server.runOnServer(s -> {
            require(actor(s).getZ()<1.3,"wall ignored");
            require(actor(s).getMainHandItem().is(Items.IRON_SWORD),"prop not restored");
            s.overworld().setBlockAndUpdate(SLAB.above(),Blocks.AIR.defaultBlockState());
            player(s).setGameMode(GameType.SURVIVAL);
        });
        log("PREVIEW + OBSTRUCTION");
    }
    private void connect() {
        ctx.runOnClient(mc -> {
            String host="127.0.0.1:25582";
            var data = new net.minecraft.client.multiplayer.ServerData("Gate",host,
                net.minecraft.client.multiplayer.ServerData.Type.OTHER);
            net.minecraft.client.gui.screens.ConnectScreen.startConnecting(mc.gui.screen(),mc,
                net.minecraft.client.multiplayer.resolver.ServerAddress.parseString(host),data,false,null);
        });
        ctx.waitFor(mc -> mc.level!=null && mc.player!=null && mc.gui.screen()==null && clientActor(mc)!=null,1000);
        ctx.waitTicks(15);
    }
    private void command(String text) {
        ctx.runOnClient(mc -> mc.player.connection.sendCommand(text));
        ctx.waitTicks(6);
    }
    private void disconnect() {
        ctx.runOnClient(mc -> { mc.level.disconnect(net.minecraft.network.chat.Component.literal("Reconnect")); mc.disconnectWithProgressScreen(); });
        ctx.waitFor(mc -> mc.level==null,400);
        ctx.setScreen(net.minecraft.client.gui.screens.TitleScreen::new);
        ctx.waitTicks(15);
    }
    private void edit(int i,String text) {
        ctx.runOnClient(mc -> ((EditBox)mc.gui.screen().renderables.stream().filter(EditBox.class::isInstance)
            .skip(i).findFirst().orElseThrow()).setValue(text));
    }
    private void answerWithoutPass() {
        command("item replace entity @s weapon.mainhand with minecraft:feather");
        answer("маяк");
        ctx.waitTicks(35);
        require(ctx.computeOnClient(mc -> clientActor(mc).getZ()<1.2),"ignored item condition");
        log("ITEM GATE");
    }
    private void dedicated() {
        connect();
        command("gamemode creative");
        command("tp @s 0.5 0 -2.5 0 0");
        command("item replace entity @s weapon.mainhand with stagecraft:wand");
        ctx.waitFor(mc -> mc.player.getMainHandItem().is(Stagecraft.WAND));
        interact("Studio");
        click("Шаблоны");
        click("Сохранить в ячейку");
        click("Подтвердить замену шаблона");
        ctx.waitTicks(8);
        block(new BlockPos(2,-1,-1));
        waitScreen("Studio");
        click("Шаблоны");
        click("Загрузить из ячейки");
        click("Подтвердить замену NPC");
        ctx.waitTicks(10);
        require(ctx.computeOnClient(mc -> mc.level.getEntitiesOfClass(Actor.class,
            mc.player.getBoundingBox().inflate(12)).size()==2),"expected two NPCs");
        // Rebuild the shifted set. Lantern posts occupy the duplicate track on the original map.
        command("fill 2 0 -3 2 1 -3 minecraft:air");
        command("fill 2 0 4 2 1 4 minecraft:air");
        command("setblock 2 0 1 minecraft:stone_slab");
        command("setblock 3 0 5 minecraft:chest");
        command("setblock 1 0 4 minecraft:lever[face=floor]");
        command("setblock 1 0 5 minecraft:stone_button[face=floor]");
        interact("Studio");
        click("Диалог");
        click("Условия");
        edit(0,"stick");
        edit(1,"gate");
        edit(3,"open");
        edit(4,"Предъявите пропуск");
        click("Сцены");
        click("Сигнал");
        edit(1,"К сундуку");
        click("Сохранить");
        ctx.waitTicks(8);
        answerWithoutPass();
        command("item replace entity @s weapon.mainhand with minecraft:stick");
        command("gamemode survival");
        command("deop Tester");
        ctx.waitFor(mc -> !net.minecraft.commands.Commands.LEVEL_GAMEMASTERS.check(mc.player.permissions()));
        replay(true);
        disconnect();
        connect();
        resume();
        replay(false);
        disconnect();
        log("DEDICATED CREATE + EDIT + TWO ACTORS + DEOP + RECONNECT");
    }
    private void mode(String label) {
        interact("Studio");
        click("Режим");
        click(label);
        click("Тест режима");
        ctx.waitTicks(3);
    }
    private void behaviors() {
        server.runOnServer(s -> player(s).setGameMode(GameType.CREATIVE));
        equip(Stagecraft.WAND);
        mode("Стоит");
        Vec3 post = server.computeOnServer(s -> actor(s).position());
        ctx.waitTicks(35);
        require(server.computeOnServer(s -> actor(s).distanceToSqr(post)<.02),"standing");
        mode("Гуляет");
        server.waitFor(s -> actor(s).distanceToSqr(post)>1,120);
        log("STILL + ROAM");
        server.runOnServer(s -> {
            var p=player(s);
            Actor a=actor(s);
            p.teleportTo(a.getX(),a.getY(),a.getZ()-1.5);
        });
        ctx.waitTicks(3);
        mode("Следует");
        server.runOnServer(s -> player(s).teleportTo(.5,0,-5.5));
        server.waitFor(s -> actor(s).distanceToSqr(player(s))<5,160);
        log("FOLLOW");
        mode("Страж");
        Zombie zombie=server.computeOnServer(s -> {
            Zombie mob=new Zombie(s.overworld());
            mob.snapTo(2.5,0,-4.5);
            mob.setNoAi(true);
            mob.setItemInHand(MAIN_HAND,new ItemStack(Items.STICK));
            mob.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,new ItemStack(Items.IRON_HELMET));
            s.overworld().addFreshEntity(mob);
            player(s).setGameMode(GameType.SURVIVAL);
            return mob;
        });
        server.waitFor(s -> zombie.getHealth()<20,130);
        server.runOnServer(s -> zombie.discard());
        ctx.waitTicks(35);
        server.runOnServer(s -> {
            require(player(s).getHealth()==20,"guard attacked player");
            player(s).setGameMode(GameType.CREATIVE);
            player(s).teleportTo(.5,0,-2.5);
        });
        ctx.waitTicks(20);
        log("GUARD");
        mode("Враг");
        server.runOnServer(s -> player(s).teleportTo(.5,0,-5.5));
        ctx.waitTicks(35);
        server.runOnServer(s -> log("creative "+player(s).position()+" npc "+actor(s).position()));
        require(server.computeOnServer(s -> actor(s).distanceToSqr(player(s))>4),"chased creative");
        server.runOnServer(s -> player(s).setGameMode(GameType.SPECTATOR));
        ctx.waitTicks(30);
        require(server.computeOnServer(s -> actor(s).distanceToSqr(player(s))>4),"chased spectator");
        server.runOnServer(s -> player(s).setGameMode(GameType.SURVIVAL));
        server.waitFor(s -> player(s).getHealth()<20,100);
        server.runOnServer(s -> {
            player(s).setGameMode(GameType.CREATIVE);
            player(s).setHealth(20);
        });
        ctx.waitTicks(40);
        server.runOnServer(s -> { log("return "+actor(s).position()); player(s).teleportTo(.5,0,-2.5); });
        ctx.waitTicks(8);
        require(server.computeOnServer(s -> actor(s).distanceToSqr(player(s))>4),"did not return");
        log("HOSTILE SURVIVAL + CREATIVE + SPECTATOR");
        mode("Патруль");
        for (int i=0;i<2;i++) {
            server.waitFor(s -> actor(s).getX()<.1,120);
            server.waitFor(s -> actor(s).getX()>.9,120);
        }
        equip(Items.STICK);
        server.runOnServer(s -> player(s).setGameMode(GameType.SURVIVAL));
        ctx.waitTicks(5);
        log("PATROL TWO LAPS");
    }
    private static final BlockPos LEVER = new BlockPos(-1,0,5);
    private static final BlockPos BUTTON = new BlockPos(-1,0,6);
    private static boolean powered(Minecraft mc,BlockPos pos) {
        return mc.level.getBlockState(pos).getValue(LeverBlock.POWERED);
    }
    private static void resetLever(MinecraftServer s) {
        var level = s.overworld();
        var state = level.getBlockState(LEVER);
        if (state.getValue(LeverBlock.POWERED)) ((LeverBlock)state.getBlock()).pull(state,level,LEVER,null);
    }
    private static final BlockPos CHEST = new BlockPos(1,0,6);
    private static final BlockPos SLAB = new BlockPos(0,0,2);
    private static void log(String text) { System.out.println("SC_TEST " + text); }
    private static void require(boolean value,String msg) { if (!value) throw new AssertionError(msg); }
    private static ServerPlayer player(MinecraftServer s) { return s.getPlayerList().getPlayers().getFirst(); }
    private static Actor actor(MinecraftServer s) {
        return s.overworld().getEntities(Stagecraft.ACTOR,a -> true).getFirst();
    }
    private static java.util.UUID gateId;
    private static Actor clientActor(Minecraft mc) {
        for (var entity : mc.level.entitiesForRendering()) if (entity instanceof Actor a && (gateId==null || gateId.equals(a.getUUID()))) { gateId=a.getUUID(); return a; }
        return null;
    }
    private void waitScreen(String name) {
        ctx.waitFor(mc -> mc.gui.screen()!=null && mc.gui.screen().getClass().getSimpleName().equals(name),80);
    }
    private void click(String name) { ctx.clickScreenButton(name); ctx.waitTick(); }
    private void block(BlockPos pos) {
        ctx.runOnClient(mc -> mc.gameMode.useItemOn(mc.player,MAIN_HAND,
            new BlockHitResult(Vec3.atCenterOf(pos).add(0,.5,0),Direction.UP,pos,false)));
        ctx.waitTicks(3);
    }
    private void air() {
        ctx.runOnClient(mc -> mc.gameMode.useItem(mc.player,MAIN_HAND));
        ctx.waitTicks(4);
    }
    private void interact(String screen) {
        ctx.runOnClient(mc -> {
            Actor a=clientActor(mc);
            mc.gameMode.interact(mc.player,a,new EntityHitResult(a),MAIN_HAND);
        });
        waitScreen(screen);
    }
    private void answer(String text) {
        interact("Conversation");
        ctx.runOnClient(mc -> ((EditBox)mc.gui.screen().renderables.stream().filter(EditBox.class::isInstance)
            .findFirst().orElseThrow()).setValue(text));
        click("Ответить");
    }
    private void equip(Item item) {
        server.runOnServer(s -> player(s).setItemInHand(MAIN_HAND,new ItemStack(item)));
        ctx.waitFor(mc -> mc.player.getMainHandItem().is(item),40);
    }
    private void fixture(MinecraftServer s) {
        ServerLevel l=s.overworld();
        for (int x=-12;x<=12;x++) for(int z=-10;z<=14;z++) {
            var b = Math.abs(x)<=1 ? Blocks.COBBLESTONE : Blocks.GRASS_BLOCK;
            l.setBlockAndUpdate(new BlockPos(x,-1,z),b.defaultBlockState());
        }
        for (int x=-10;x<=10;x++) for (int y=0;y<=4;y++) {
            if (Math.abs(x)<3 && y<4) continue;
            var b = Math.abs(x)==3 ? Blocks.SPRUCE_LOG : y==4 ? Blocks.DEEPSLATE_BRICKS : Blocks.STONE_BRICKS;
            l.setBlockAndUpdate(new BlockPos(x,y,0),b.defaultBlockState());
        }
        for (int z : new int[]{-3,4,8}) for(int x : new int[]{-2,2}) {
            l.setBlockAndUpdate(new BlockPos(x,0,z),Blocks.SPRUCE_FENCE.defaultBlockState());
            l.setBlockAndUpdate(new BlockPos(x,1,z),Blocks.LANTERN.defaultBlockState());
        }
        l.setBlockAndUpdate(SLAB,Blocks.STONE_SLAB.defaultBlockState());
        for (int x=-10; x<=10; x++) {
            for (int z=1; z<=12; z++) {
                if (Math.abs(x)!=10 && z!=12) continue;
                for (int y=0; y<=3; y++) {
                    var brick = (x+z+y)%6==0 ? Blocks.MOSSY_STONE_BRICKS : Blocks.STONE_BRICKS;
                    l.setBlockAndUpdate(new BlockPos(x,y,z),(Math.abs(x)%5==0 && z%4==0 ? Blocks.SPRUCE_LOG : brick).defaultBlockState());
                }
                if ((x+z)%2==0) l.setBlockAndUpdate(new BlockPos(x,4,z),Blocks.CHISELED_STONE_BRICKS.defaultBlockState());
            }
        }
        l.setBlockAndUpdate(LEVER,Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE,AttachFace.FLOOR));
        l.setBlockAndUpdate(BUTTON,Blocks.STONE_BUTTON.defaultBlockState().setValue(ButtonBlock.FACE,AttachFace.FLOOR));
        l.setBlockAndUpdate(LEVER.west(),Blocks.REDSTONE_LAMP.defaultBlockState());
        l.setBlockAndUpdate(BUTTON.west(),Blocks.REDSTONE_LAMP.defaultBlockState());
        l.setBlockAndUpdate(CHEST,Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING,Direction.WEST));
        ((ChestBlockEntity)l.getBlockEntity(CHEST)).setItem(0,new ItemStack(Items.DIAMOND));
        l.setRespawnData(LevelData.RespawnData.of(l.dimension(),new BlockPos(0,0,-3),0,0));
        player(s).teleportTo(.5,0,-2.5);
    }
    private void commission() {
        equip(Stagecraft.WAND);
        block(new BlockPos(0,-1,0));
        waitScreen("Studio");
        click("Страж ворот");
        click("Облик  ›  Нур");
        ctx.takeScreenshot("catalog");
        click("Нур");
        ctx.takeScreenshot("studio");
        click("Путь");
        click("Отметить точки");
        block(new BlockPos(-1,-1,0));
        block(new BlockPos(1,-1,0));
        air();
        interact("Studio");
        click("Сцены");
        click("Начать запись");
        ctx.waitTicks(3);
        equip(Items.TORCH);
        ctx.getInput().lookAt(0,0);
        ctx.getInput().holdKey(o -> o.keySprint);
        ctx.getInput().holdKey(o -> o.keyUp);
        ctx.waitFor(mc -> mc.player.getZ()>4.4,80);
        ctx.getInput().releaseKey(o -> o.keyUp);
        ctx.getInput().releaseKey(o -> o.keySprint);
        ctx.waitTicks(5);
        equip(Items.STICK);
        ctx.getInput().lookAt(LEVER);
        ctx.waitTicks(3);
        block(LEVER);
        ctx.getInput().lookAt(BUTTON);
        ctx.waitTicks(3);
        block(BUTTON);
        require(ctx.computeOnClient(mc -> powered(mc,LEVER) && powered(mc,BUTTON)), "recording controls");
        equip(Items.TRIPWIRE_HOOK);
        ctx.getInput().lookAt(CHEST);
        ctx.waitTicks(4);
        block(CHEST);
        ctx.waitFor(mc -> mc.gui.screen()!=null,40);
        ctx.runOnClient(mc -> mc.player.closeContainer());
        ctx.waitTicks(20);
        equip(Stagecraft.WAND);
        air();
        server.runOnServer(s -> player(s).teleportTo(.5,0,-2.5));
        ctx.waitTicks(8);
        server.runOnServer(StagecraftClientTest::resetLever);
        ctx.getInput().lookAt(0,4);
        interact("Studio");
        click("Сцены");
        click("Сцена 1 / 4");
        edit(0,"Проверка");
        click("Затем • нет");
        click("Задержка 0 т.");
        click("Начать запись");
        ctx.waitTicks(8);
        air();
        interact("Studio");
        click("Режим");
        click("Патруль");
        click("Диалог");
        click("Сцена • нет");
        click("Сцена • 1 К сундуку");
        click("Переход • конец");
        click("→ 1 Назови пароль.");
        click("Реплика 1 / 8");
        edit(0,"Сигнал подан.");
        edit(2,"Показать ещё раз");
        click("Сцена • нет");
        click("Переход • конец");
        click("→ 1 Назови пароль.");
        click("→ 2 Сигнал подан.");
        click("Продолжить • После сцены");
        click("Ветка 1 • верно");
        edit(2,"Спасибо");
        click("Ветка 2 • неверно");
        click("Реплика 2 / 8");
        edit(0,"Теперь ты знаешь, как открыть ворота.");
        edit(2,"Понятно");
        for(int i=3;i<=8;i++) click("Реплика "+i+" / 8");
        ctx.takeScreenshot("dialogue");
        click("Сохранить");
        ctx.waitForScreen(null);
        equip(Items.STICK);
        server.runOnServer(s -> player(s).setGameMode(GameType.SURVIVAL));
        ctx.waitTicks(5);
        log("WAND + ROUTE + RECORD + SAVE");
    }
    private void resume() {
        interact("Conversation");
        click("Понятно");
        ctx.waitForScreen(null);
        log("BOOKMARK AFTER REJOIN");
    }
    private void replay(boolean repeat) {
        answer("ошибка");
        for(int i=0;i<12;i++) {
            ctx.waitTicks(5);
            require(ctx.computeOnClient(mc -> Math.abs(clientActor(mc).getZ()-.5)<1),"wrong password started scene");
        }
        answer(" МАЯК ");
        boolean slab=false, lid=false, prop=false, sprint=false, pulse=false;
        for(int i=0;i<160;i++) {
            ctx.waitTick();
            int flags=ctx.computeOnClient(mc -> {
                Actor a=clientActor(mc);
                var c=(ChestBlockEntity)mc.level.getBlockEntity(CHEST);
                require(mc.gui.screen()==null,"dialogue opened before end of scene chain");
                return (powered(mc,BUTTON) && mc.level.getBlockState(BUTTON.west()).getValue(RedstoneLampBlock.LIT)?16:0)
                    | (a.isSprinting()?8:0) | (a.getY()>.35 && a.getZ()>1 ? 1:0) | (a.getMainHandItem().is(Items.TRIPWIRE_HOOK)?2:0)
                    | (c.getOpenNess(1)>.4 && mc.gui.screen()==null ? 4:0);
            });
            pulse|=(flags&16)>0;
            sprint|=(flags&8)>0;
            slab|=(flags&1)>0;
            prop|=(flags&2)>0;
            if ((flags&4)>0 && !lid) { lid=true; ctx.takeScreenshot("chest"); }
            if (prop && lid && slab) {
                if (System.getenv("SC_DEDICATED")!=null) {
                    require(ctx.computeOnClient(mc -> mc.level.getEntitiesOfClass(Actor.class,
                        mc.player.getBoundingBox().inflate(16)).stream().anyMatch(a -> a.getX()>2.25 && a.getZ()>3)),
                        "template actor did not respond to signal");
                    require(ctx.computeOnClient(mc -> powered(mc,LEVER.offset(2,0,-1))),"template lever");
                    log("TEMPLATE + SIGNAL");
                }
                break;
            }
        }
        require(sprint && slab && prop && lid,"replay: sprint="+sprint+" slab="+slab+" prop="+prop+" lid="+lid);
        require(pulse, "no button pulse at lamp");
        waitScreen("Conversation");
        require(ctx.computeOnClient(mc -> !powered(mc,BUTTON)), "button failed to reset");
        require(ctx.computeOnClient(mc -> powered(mc,LEVER)
            && mc.level.getBlockState(LEVER.west()).getValue(RedstoneLampBlock.LIT)), "no steady lever signal");
        if (repeat && server!=null) server.runOnServer(s -> require(actor(s).getMainHandItem().is(Items.IRON_SWORD),
            "dialogue before end of scene"));
        // The equipment broadcast can arrive after the dialogue packet.
        ctx.waitFor(mc -> clientActor(mc).getMainHandItem().is(Items.IRON_SWORD),10);
        ctx.takeScreenshot("after");
        click(repeat ? "Показать ещё раз" : "Спасибо");
        if (repeat) {
            ctx.waitFor(mc -> clientActor(mc).getZ()<-1,60);
            ctx.waitFor(mc -> clientActor(mc).getZ()>4,100);
        }
        ctx.waitFor(mc -> clientActor(mc).getZ()<1.2,200);
        require(ctx.computeOnClient(mc -> mc.gui.screen()==null && powered(mc,LEVER)), "repeat flipped lever or opened dialogue");
        log("BUTTON + LAMPS + LEVER + CHAIN + DIALOGUE");
        log("PASSWORD DENY + ACCEPT + SPRINT + SLAB + HAND + LID + RETURN");
    }
    private void legacy(String save) {
        gateId=null;
        ctx.runOnClient(mc -> mc.createWorldOpenFlows().openWorld(save,() -> {}));
        ctx.waitFor(mc -> mc.level!=null && mc.player!=null && mc.gui.screen()==null && clientActor(mc)!=null,1800);
        ctx.waitTicks(12);
        answer("свет");
        ctx.waitFor(mc -> clientActor(mc).getY()>.35 && clientActor(mc).getZ()>1,100);
        ctx.waitFor(mc -> clientActor(mc).getMainHandItem().is(Items.TRIPWIRE_HOOK)
            && ((ChestBlockEntity)mc.level.getBlockEntity(CHEST)).getOpenNess(1)>.4,100);
        ctx.waitFor(mc -> clientActor(mc).getZ()<1.2,160);
        ctx.runOnClient(Minecraft::disconnectWithSavingScreen);
        ctx.waitFor(mc -> mc.level==null,1200);
        log("LEGACY SLAB + HAND + LID + RETURN");
    }
    @Override public void runTest(ClientGameTestContext context) {
        ctx=context;
        if (System.getenv("SC_DEDICATED")!=null) { dedicated(); return; }
        String save;
        try (var world=ctx.worldBuilder().adjustSettings(ui -> {
            ui.setName("Stagecraft Gates");
            ui.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            ui.setAllowCommands(true);
        }).create()) {
            server=world.getServer();
            save=world.getWorldSaveDirectory().getFileName().toString();
            log("WORLD "+save);
            ctx.waitTicks(12);
            server.runOnServer(this::fixture);
            ctx.waitTicks(12);
            brush();
            commission();
            if (System.getenv("SC_SKIP_AI")==null) behaviors();
            obstructionAndPreview();
            replay(true);
            server.runOnServer(s -> require(((ChestBlockEntity)s.overworld().getBlockEntity(CHEST))
                .getItem(0).is(Items.DIAMOND),"missing diamond"));
        }
        ctx.runOnClient(mc -> mc.createWorldOpenFlows().openWorld(save,() -> {}));
        ctx.waitFor(mc -> mc.level!=null && mc.player!=null && mc.gui.screen()==null && clientActor(mc)!=null,1800);
        ctx.waitTicks(10);
        resume();
        replay(false);
        ctx.runOnClient(mc -> {
            var reopened=mc.getSingleplayerServer();
            reopened.execute(() -> resetLever(reopened));
        });
        ctx.waitFor(mc -> !powered(mc,LEVER),40);
        ctx.waitTicks(6);
        ctx.runOnClient(Minecraft::disconnectWithSavingScreen);
        ctx.waitFor(mc -> mc.level==null,1200);
        log("SAVE + REOPEN + REPLAY");
        String old=System.getenv("SC_LEGACY_WORLD");
        if (old!=null) {
            ctx.waitTicks(20);
            legacy(old);
        }
    }
}
