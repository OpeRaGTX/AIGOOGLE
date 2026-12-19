package io.github.operagtx.stagecraft;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/** Four numbered slots in the server's game directory, shared across saves on this installation. */
final class Templates {
    record Bundle(int version,long origin,Script script,List<List<Director.Frame>> clips) {}
    private static final Path DIR=Path.of("stagecraft","templates");
    static void use(ServerPlayer p,Actor actor,int slot,boolean save) {
        Path file=DIR.resolve("actor-"+(slot+1)+".json");
        try {
            if (save) {
                Files.createDirectories(DIR);
                String content=Script.JSON.toJson(new Bundle(1,actor.home.asLong(),actor.script,actor.director.tracks()));
                Path temp=Files.createTempFile(DIR,"actor-",".tmp");
                Files.writeString(temp,content);
                Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);
                Wand.tell(p,"Шаблон сохранён • "+file);
            } else {
                if (!Files.isRegularFile(file)) { Wand.tell(p,"Ячейка пуста"); return; }
                if (Files.size(file)>8_000_000) throw new IOException("размер файла");
                var bundle=Script.JSON.fromJson(Files.readString(file),Bundle.class);
                if (bundle.version!=1 || bundle.clips.size()!=Script.SLOTS) throw new IOException("версия");
                var s=bundle.script;
                String err=s.validate(bundle.clips.stream().mapToInt(List::size).toArray(),Stagecraft::validItem);
                if (err!=null) { Wand.tell(p,err); return; }
                var shift=actor.home.subtract(BlockPos.of(bundle.origin));
                s.route.replaceAll(pt -> new Script.Point(pt.x()+shift.getX(),pt.y()+shift.getY(),pt.z()+shift.getZ(),pt.pause(),pt.yaw()));
                for (var pt:s.route) if (!actor.home.closerThan(new BlockPos(pt.x(),pt.y(),pt.z()),100))
                    throw new IOException("точка вне карты");
                var clips=new ArrayList<List<Director.Frame>>();
                for (var track:bundle.clips) {
                    if (track.size()>2400) throw new IOException("длина клипа");
                    clips.add(track.stream().map(f -> f.shifted(shift,actor.home)).toList());
                }
                actor.director.replace(clips);
                actor.bookmarks.clear();
                actor.configure(s);
                Wand.tell(p,"Шаблон загружен • "+s.name);
            }
        } catch (IOException | RuntimeException ex) {
            Wand.tell(p,"Не удалось обработать шаблон • "+file);
        }
    }
}
