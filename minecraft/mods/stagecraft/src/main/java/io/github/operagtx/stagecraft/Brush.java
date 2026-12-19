package io.github.operagtx.stagecraft;

import java.util.*;
import java.io.IOException;
import java.nio.file.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

final class Brush extends Item {
    enum Shape {
        FILL("Заливка"), WALL("Стены"), FLOOR("Пол"), BALL("Сфера"), COLUMN("Цилиндр"), CLEAR("Очистка");
        final String label;
        Shape(String label) { this.label=label; }
        boolean includes(int x,int y,int z,int w,int h,int d) {
            return switch (this) {
                case WALL -> x==0 || x==w-1 || z==0 || z==d-1;
                case FLOOR -> y==0;
                case BALL, COLUMN -> {
                    double dx=(2.0*x+1-w)/w, dy=(2.0*y+1-h)/h, dz=(2.0*z+1-d)/d;
                    yield dx*dx+dz*dz+(this==BALL?dy*dy:0)<=1;
                }
                default -> true;
            };
        }
    }
    record Options(Shape shape,String block,String filter) {}
    record Figure(Options options,int x,int y,int z) {}
    record Menu(Options options,String bounds,String summary,boolean ready) {}
    private record Change(BlockPos pos,BlockState before,BlockState after) {}
    private record Plan(List<Change> changes,int protectedCount,int volume) {}
    private static final Map<ServerPlayer,Selection> selections = new WeakHashMap<>();
    private static final class Selection {
        ServerLevel level;
        BlockPos a,b;
        Options options = new Options(Shape.FILL,"minecraft:stone","");
        Plan preview;
        List<Change> undo,redo;
        Selection(ServerLevel level) { this.level=level; }
    }
    Brush(Properties properties) { super(properties); }
    private static Selection get(ServerPlayer p) {
        Selection s=selections.get(p);
        if (s==null || s.level!=p.level()) {
            s=new Selection(p.level());
            selections.put(p,s);
        }
        return s;
    }
    @Override public InteractionResult useOn(UseOnContext ctx) {
        if (ctx.getPlayer() instanceof ServerPlayer p && Stagecraft.author(p)) {
            Selection s=get(p);
            BlockPos pos=ctx.getClickedPos().immutable();
            s.preview=null;
            if (p.isShiftKeyDown()) {
                String id=BuiltInRegistries.BLOCK.getKey(p.level().getBlockState(pos).getBlock()).toString();
                s.options=new Options(s.options.shape,id,s.options.filter);
                Wand.tell(p,"Образец • "+id);
            } else if (s.a==null || s.b!=null) {
                s.a=pos; s.b=null;
                Wand.tell(p,"Первый угол • "+pos.toShortString());
            } else {
                s.b=pos;
                open(p,s);
            }
        }
        return InteractionResult.SUCCESS;
    }
    @Override public InteractionResult use(Level level,Player player,InteractionHand hand) {
        if (player instanceof ServerPlayer p && Stagecraft.author(p)) open(p,get(p));
        return InteractionResult.SUCCESS;
    }
    private static void open(ServerPlayer p,Selection s) {
        String bounds=s.b==null?"ПКМ • два угла    Shift + ПКМ • образец":
            s.a.toShortString()+"   →   "+s.b.toShortString();
        String summary=s.preview==null?"Сначала проверьте форму":"Объём "+s.preview.volume+
            "  •  изменений "+s.preview.changes.size()+"  •  защита "+s.preview.protectedCount;
        var menu=new Menu(s.options,bounds,summary,s.preview!=null);
        PacketDistributor.sendToPlayer(p,new Protocol.View(0,true,Script.JSON.toJson(menu)));
    }
    static void release(ServerPlayer p) { selections.remove(p); }
    static void tick(ServerPlayer p) {
        if (p.tickCount%10!=0 || !p.getMainHandItem().is(Stagecraft.BRUSH) || !Stagecraft.author(p)) return;
        var s=get(p);
        if (s.a!=null) particle(p,s.a,true);
        if (s.b!=null) particle(p,s.b,true);
        if (s.preview!=null) {
            var changes=s.preview.changes;
            int stride=Math.max(1,(changes.size()+95)/96);
            for(int i=0;i<changes.size();i+=stride) particle(p,changes.get(i).pos,false);
        }
    }
    private static void particle(ServerPlayer p,BlockPos pos,boolean corner) {
        p.level().sendParticles(p,corner?ParticleTypes.END_ROD:ParticleTypes.HAPPY_VILLAGER,
            true,true,pos.getX()+.5,pos.getY()+1.05,pos.getZ()+.5,corner?5:1,.1,.05,.1,0);
    }

    private static Block resolve(String key) {
        var id=Identifier.tryParse(key);
        if (id==null || !BuiltInRegistries.BLOCK.containsKey(id)) throw new IllegalArgumentException("Нет блока "+key);
        return BuiltInRegistries.BLOCK.getValue(id);
    }
    private static void available(ServerPlayer p,BlockPos pos) {
        var level=p.level();
        if (p.distanceToSqr(Vec3.atCenterOf(pos))>96*96 || !level.isInWorldBounds(pos)
            || !level.getWorldBorder().isWithinBounds(pos) || !level.hasChunkAt(pos))
            throw new IllegalArgumentException("Участок выгружен или недоступен • "+pos.toShortString());
    }
    private static Plan plan(ServerPlayer p,Selection s,Options o) {
        if (s.b==null) throw new IllegalArgumentException("Выберите оба угла");
        available(p,s.a);
        available(p,s.b);
        int w=1+Math.abs(s.a.getX()-s.b.getX()), h=1+Math.abs(s.a.getY()-s.b.getY()), d=1+Math.abs(s.a.getZ()-s.b.getZ());
        if (w*h*d>16384) throw new IllegalArgumentException("Область больше 16 384 блоков");
        Block filter=o.filter.isBlank()?null:resolve(o.filter);
        BlockState out=(o.shape==Shape.CLEAR?Blocks.AIR:resolve(o.block)).defaultBlockState();
        if (out.hasBlockEntity() || out.getDestroySpeed(p.level(),s.a)<0 || !out.getFluidState().isEmpty())
            throw new IllegalArgumentException("Этот материал недоступен для кисти");
        int locked=0, volume=0;
        var changes=new ArrayList<Change>();
        for (var pos:BlockPos.betweenClosed(s.a,s.b)) {
            if (!o.shape.includes(pos.getX()-Math.min(s.a.getX(),s.b.getX()), pos.getY()-Math.min(s.a.getY(),s.b.getY()),
                    pos.getZ()-Math.min(s.a.getZ(),s.b.getZ()),w,h,d)) continue;
            available(p,pos);
            volume++;
            var state=p.level().getBlockState(pos);
            if (state.hasBlockEntity() || state.getDestroySpeed(p.level(),pos)<0 || !state.getFluidState().isEmpty()) {
                locked++;
                continue;
            }
            if (state==out || filter!=null && !state.is(filter)) continue;
            changes.add(new Change(pos.immutable(),state,out));
        }
        return new Plan(changes,locked,volume);
    }

    private static void write(ServerPlayer p,List<Change> changes,boolean reverse) {
        if (changes==null || changes.isEmpty()) throw new IllegalArgumentException("Нет изменений");
        for (var c:changes) {
            available(p,c.pos);
            if (p.level().getBlockState(c.pos)!=(reverse?c.after:c.before))
                throw new IllegalArgumentException("Область изменилась • повторите просмотр");
        }
        for(var c:changes) p.level().setBlock(c.pos,reverse?c.before:c.after,Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        Wand.tell(p,"Изменено блоков • "+changes.size());
    }
    private static void figure(ServerPlayer p,Selection s,int index,boolean save) throws IOException {
        Path path=Path.of("stagecraft","templates","brush-"+index+".json");
        if (s.a==null) throw new IllegalArgumentException("Выберите первый угол");
        if (save) {
            if (s.preview==null) throw new IllegalArgumentException("Сначала покажите форму");
            var d=s.b.subtract(s.a);
            var figure=new Figure(s.options,d.getX(),d.getY(),d.getZ());
            Files.createDirectories(path.getParent());
            Path temp=Files.createTempFile(path.getParent(),"brush-",".tmp");
            Files.writeString(temp,Script.JSON.toJson(figure));
            Files.move(temp,path,StandardCopyOption.REPLACE_EXISTING);
            Wand.tell(p,"Фигура сохранена • "+index);
        } else {
            if (!Files.isRegularFile(path)) throw new IllegalArgumentException("Ячейка пуста");
            if (Files.size(path)>2048) throw new IOException();
            var figure=Script.JSON.fromJson(Files.readString(path),Figure.class);
            if (figure==null || figure.options==null || figure.options.shape==null ||
                figure.options.block==null || figure.options.filter==null) throw new IOException();
            s.b=s.a.offset(figure.x,figure.y,figure.z);
            s.preview=plan(p,s,figure.options);
            s.options=figure.options;
            Wand.tell(p,"Загружена фигура • "+index+". ПКМ в воздух для проверки");
        }
    }
    static void handle(ServerPlayer p,int action,String data) {
        if (!Stagecraft.author(p) || !p.getMainHandItem().is(Stagecraft.BRUSH) || data.length()>512) return;
        var s=get(p);
        try {
            if (action>=10 && action<18) {
                figure(p,s,1+(action-10)%4,action>=14);
                return;
            }
            switch (action) {
                case 0 -> {
                    var o=Script.JSON.fromJson(data,Options.class);
                    if (o==null || o.shape==null || o.block==null || o.filter==null) return;
                    s.preview=plan(p,s,o); s.options=o;
                    Wand.tell(p,"Объём • "+s.preview.volume+", защищено "+s.preview.protectedCount+
                        ". ПКМ в воздух — подтвердить");
                    return;
                }
                case 1 -> {
                    if (s.preview==null || !s.options.equals(Script.JSON.fromJson(data,Options.class))) return;
                    write(p,s.preview.changes,false);
                    s.undo=s.preview.changes; s.redo=null;
                }
                case 2 -> { write(p,s.undo,true); s.redo=s.undo; s.undo=null; }
                case 3 -> { write(p,s.redo,false); s.undo=s.redo; s.redo=null; }
                default -> { return; }
            }
            s.preview=null;
        } catch (IOException ex) {
            Wand.tell(p,"Не удалось прочитать или записать файл фигуры");
        } catch (IllegalArgumentException | com.google.gson.JsonParseException ex) {
            s.preview=null;
            Wand.tell(p,"Кисть • "+ex.getMessage());
        }
    }
}
