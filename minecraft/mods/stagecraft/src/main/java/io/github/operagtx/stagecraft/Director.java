package io.github.operagtx.stagecraft;

import com.mojang.serialization.Codec;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.Vec3;
import org.slf4j.LoggerFactory;

final class Director {
    // Old frames omit powered: an empty id animates a lid, any other id records a break.
    record Action(long pos, String block, Boolean powered) {
        boolean matches(BlockState state) {
            return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals(block);
        }
    }
    record Frame(double x, double y, double z, float yaw, float pitch, boolean crouch,
                 boolean sprint, boolean swing, String main, String off, Action action) {
        Frame shifted(BlockPos delta,BlockPos home) {
            Vec3 at=pos().add(delta.getX(),delta.getY(),delta.getZ());
            if (!(at.distanceToSqr(Vec3.atCenterOf(home))<=256*256) || !Float.isFinite(yaw) || !Float.isFinite(pitch)
                || main.length()>128 || off.length()>128) throw new IllegalArgumentException("frame");
            Action translated = action==null ? null :
                new Action(BlockPos.of(action.pos).offset(delta).asLong(),Objects.requireNonNull(action.block),action.powered);
            return new Frame(at.x,at.y,at.z,yaw,pitch,crouch,sprint,swing,main,off,translated);
        }
        Vec3 pos() { return new Vec3(x,y,z); }
    }
    private final Actor a;
    private final List<List<Frame>> clips = new ArrayList<>();
    private final List<Frame> take = new ArrayList<>();
    private final List<Script.Point> points = new ArrayList<>();
    private UUID user;
    private Protocol.Continuation continuation;
    boolean awaiting(UUID player) {
        return continuation != null && continuation.player().equals(player);
    }
    private int slot = -1, index, delay;
    private boolean preview, swung, responding;
    private Action action;
    private Vec3 restore;
    private float restoreYaw, restorePitch;
    private BlockPos chest;
    private int lid;

    Director(Actor a) {
        this.a = a;
        for (int i = 0; i < Script.SLOTS; i++) clips.add(new ArrayList<>());
    }
    List<List<Frame>> tracks() { return List.copyOf(clips); }
    void replace(List<List<Frame>> tracks) {
        clips.clear();
        clips.addAll(tracks);
    }
    int[] lengths() { return clips.stream().mapToInt(List::size).toArray(); }
    String[] starts() {
        return clips.stream().map(c -> c.isEmpty() ? "нет записи" :
            BlockPos.containing(c.getFirst().pos()).toShortString()).toArray(String[]::new);
    }
    boolean playing() { return user == null && slot >= 0; }
    boolean recording() { return user != null && slot >= 0; }
    boolean busy() { return user != null || slot >= 0; }
    private ServerPlayer operator() {
        return user == null ? null : ((ServerLevel)a.level()).getServer().getPlayerList().getPlayer(user);
    }
    void report(String msg) {
        LoggerFactory.getLogger("stagecraft").info("{}: {}", a.getUUID(), msg);
        for (var p : ((ServerLevel)a.level()).getServer().getPlayerList().getPlayers())
            if (Stagecraft.author(p)) Wand.tell(p, a.script.name + " • " + msg);
    }

    void begin(ServerPlayer p, int scene) {
        if (busy()) { Wand.tell(p, "Запись не началась — NPC занят"); return; }
        if (scene >= 0 && a.script.scenes[scene].title.isBlank()) {
            Wand.tell(p, "Запись не началась — не выбрана сцена"); return;
        }
        Wand.cancel(p, "выбран другой NPC");
        user = p.getUUID();
        slot = scene;
        Wand.select(p, a);
        a.resetMode();
        take.clear();
        points.clear();
        points.addAll(a.script.route);
        action = null;
        swung = false;
        Wand.tell(p, recording() ? "Идёт запись от текущей позиции. ПКМ жезлом в воздух — закончить"
            : "ПКМ по блокам — точки пути. ПКМ в воздух — закончить");
    }
    void mark(ServerPlayer p, BlockPos pos) {
        if (points.size() >= 32 || a.distanceToSqr(Vec3.atBottomCenterOf(pos)) > 48*48) {
            Wand.tell(p, "Лимит 32 точки в 48 блоках от NPC"); return;
        }
        points.add(new Script.Point(pos.getX(), pos.getY(), pos.getZ(), 10,
            Math.round(net.minecraft.util.Mth.wrapDegrees(p.getYRot()))));
        Wand.tell(p, "Точка " + points.size() + " • " + pos.toShortString());
    }
    void endTool(boolean commit, String reason) {
        if (user == null) return;
        Wand.release(user, a);
        if (commit && recording() && take.isEmpty()) { commit = false; reason = "нет кадров"; }
        if (!commit) report((recording() ? "Запись" : "Разметка") + " прервана — " + reason);
        else {
            if (recording()) clips.set(slot, List.copyOf(take));
            else a.script.route = new ArrayList<>(points);
            a.revision++;
            report(recording() ? "Запись сохранена • " + take.size() + " кадров" : "Маршрут сохранён • " + points.size());
        }
        user = null;
        slot = -1;
        take.clear();
        points.clear();
        action = null;
        a.resetMode();
    }
    void capture(ServerPlayer p, BlockPos pos, String block, Boolean powered) {
        if (recording() && p.level() == a.level() && p.distanceToSqr(Vec3.atCenterOf(pos)) < 64)
            action = new Action(pos.asLong(), block, powered);
    }
    private static String prop(ItemStack stack) {
        return stack.isEmpty() || stack.is(Stagecraft.WAND) || stack.is(Stagecraft.BRUSH) ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }
    private void sample(ServerPlayer p) {
        if (!take.isEmpty() && take.getLast().pos().distanceToSqr(p.position()) > 4) {
            endTool(false, "скачок позиции больше 2 блоков за тик"); return;
        }
        if (action != null && !action.block.isEmpty()) {
            var state = a.level().getBlockState(BlockPos.of(action.pos));
            if (action.powered == null) {
                if (!state.isAir()) action = null; // break denied
            } else if (!action.matches(state) || !state.hasProperty(POWERED)
                    || !action.powered.equals(state.getValue(POWERED))) {
                action = null; // cancelled or suppressed use
            }
        }
        take.add(new Frame(p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(), p.isShiftKeyDown(),
            p.isSprinting(), p.isSwinging() && !swung, prop(p.getMainHandItem()), prop(p.getOffhandItem()), action));
        swung = p.isSwinging();
        action = null;
        if (take.size() == 2400) {
            Wand.tell(p, "Достигнут лимит 120 секунд");
            endTool(true, "");
        }
    }

    boolean play(int scene, boolean test, Protocol.Continuation next) {
        if (busy()) { report("Запуск отклонён — NPC занят"); return false; }
        String error = a.script.checkScene(scene, lengths());
        if (error != null) { report("Не удалось запустить • " + error); return false; }
        a.resetMode();
        restore = a.position();
        restoreYaw = a.getYRot();
        restorePitch = a.getXRot();
        preview = test;
        responding = false;
        continuation = next;
        start(scene);
        return true;
    }
    // Signals are one-hop. A recipient cannot bounce the cue back to its sender.
    private void signal(ServerLevel level, String title) {
        boolean delivered = false;
        for (Actor other : level.getEntitiesOfClass(Actor.class,a.getBoundingBox().inflate(48))) {
            if (other==a || other.director.busy()) continue;
            for (int i=0;i<Script.SLOTS;i++) {
                if (!other.script.scenes[i].title.equals(title)) continue;
                if (other.director.play(i,false,null)) {
                    other.director.responding = true;
                    delivered = true;
                }
                break;
            }
        }
        if (!delivered) report("Нет получателя сигнала «"+title+"»");
    }
    private void start(int scene) {
        slot = scene;
        index = 0;
        delay = a.script.scenes[slot].delay;
        report((preview ? "Предпросмотр" : "Старт") + " • " + a.script.scenes[slot].title);
    }
    void interrupt(String why) {
        if (user != null) endTool(false, why);
        if (playing()) finish("Сцена прервана на кадре " + index + " — " + why, false);
        closeLid();
    }
    private void finish(String reason, boolean completed) {
        report(reason);
        slot = -1;
        a.setShiftKeyDown(false);
        a.setSprinting(false);
        a.setPose(Pose.STANDING);
        a.dress(a.script);
        if (preview) a.snapTo(restore, restoreYaw, restorePitch);
        a.resetMode();
        if (continuation != null) {
            continuation.finish(a,completed);
            continuation = null;
        }
    }
    private void closeLid() {
        if (chest != null && a.level().hasChunkAt(chest)
            && a.level().getBlockState(chest).getBlock() instanceof ChestBlock block)
            a.level().blockEvent(chest, block, 1, 0);
        chest = null;
    }
    private void perform(ServerLevel level, Action act) {
        BlockPos pos = BlockPos.of(act.pos);
        if (!level.hasChunkAt(pos) || a.distanceToSqr(Vec3.atCenterOf(pos)) > 64) {
            report("Действие пропущено — блок недоступен"); return;
        }
        var state = level.getBlockState(pos);
        if (act.powered != null) {
            if (preview) return;
            Script.Scene scene = a.script.scenes[slot];
            if (!act.matches(state)) {
                report("Механизм изменён • " + pos.toShortString());
            } else if (state.getBlock() instanceof ButtonBlock button) {
                if (!scene.skipButtons && !state.getValue(POWERED)) button.press(state,level,pos,null);
            } else if (state.getBlock() instanceof LeverBlock lever) {
                boolean current = state.getValue(POWERED);
                if (current != scene.lever.target(current,act.powered)) lever.pull(state,level,pos,null);
            }
        } else if (act.block.isEmpty()) {
            if (state.getBlock() instanceof ChestBlock block) {
                closeLid();
                chest = pos;
                lid = 30;
                level.blockEvent(pos, block, 1, 1);
            } else report("Сундук не найден • " + pos.toShortString());
        } else if (!preview && a.script.scenes[slot].breakBlocks) {
            if (!state.hasBlockEntity() && state.getDestroySpeed(level,pos) >= 0
                && act.matches(state))
                level.destroyBlock(pos, false);
            else report("Блок изменён или защищён • " + pos.toShortString());
        }
    }

    boolean tick(ServerLevel level) {
        if (recovered) { report("Предыдущий дубль прерван выгрузкой мира"); recovered = false; }
        if (chest != null && --lid <= 0) closeLid();
        if (user != null) {
            var p = operator();
            if (p == null || !p.isAlive() || !Stagecraft.author(p) || p.level() != level)
                endTool(false, "оператор недоступен");
            else if (recording()) sample(p);
            return true;
        }
        if (!playing()) return false;
        if (delay-- > 0) return true;
        List<Frame> clip = clips.get(slot);
        if (index == clip.size()) {
            int next = a.script.scenes[slot].then;
            if (next >= 0) start(next);
            else finish("Сцена завершена",true);
            return true;
        }
        Frame f = clip.get(index);
        a.setShiftKeyDown(f.crouch);
        a.setPose(f.crouch ? Pose.CROUCHING : Pose.STANDING);
        a.setSprinting(f.sprint);
        Vec3 dest = f.pos();
        if (!level.getWorldBorder().isWithinBounds(dest)) { interrupt("граница мира"); return true; }
        if (!level.hasChunkAt(BlockPos.containing(dest))) { interrupt("участок выгружен"); return true; }
        // Check the recorded feet height, not a full cube at floor(y). A slab may share that cell.
        var box = a.getBoundingBox().move(dest.subtract(a.position())).deflate(.001);
        if (!level.noBlockCollision(a, box)) {
            if (level.noBlockCollision(a, box.move(0, .5, 0))) dest = dest.add(0, .5, 0);
            else { interrupt("препятствие у " + BlockPos.containing(dest).toShortString()); return true; }
        }
        String cue = a.script.scenes[slot].signal;
        if (index==0 && !preview && !responding && !cue.isBlank()) signal(level,cue);
        a.setDeltaMovement(Vec3.ZERO);
        a.setPos(dest);
        a.setYRot(f.yaw);
        a.setYBodyRot(f.yaw);
        a.setYHeadRot(f.yaw);
        a.setXRot(f.pitch);
        if (index == 0 || !clip.get(index-1).main.equals(f.main) || !clip.get(index-1).off.equals(f.off))
            a.hands(f.main, f.off);
        if (f.swing) a.swingForAttack(InteractionHand.MAIN_HAND);
        if (f.action != null) perform(level, f.action);
        index++;
        return true;
    }

    void save(ValueOutput out) {
        for (int i=0; i<clips.size(); i++) {
            var list = out.list("Clip"+i, Codec.STRING);
            for (Frame frame : clips.get(i)) list.add(Script.JSON.toJson(frame));
        }
        out.putBoolean("Interrupted", busy());
    }
    private boolean recovered;
    void load(ValueInput in) {
        for (int i=0; i<clips.size(); i++) {
            var frames = new ArrayList<Frame>();
            for (String json : in.listOrEmpty("Clip"+i, Codec.STRING)) frames.add(Script.JSON.fromJson(json, Frame.class));
            clips.set(i, frames);
        }
        recovered = in.getBooleanOr("Interrupted", false);
    }
}
