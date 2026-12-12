package io.github.operagtx.hearthholm.registry;

import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/** Procedurally generated sounds (tools/gen_sounds.py). */
public final class ModSounds {
    public static SoundEvent SAW, CHISEL, HAMMER, SIZZLE, BELL, MURMUR, FESTIVAL;
    public static SoundEvent WAR_HORN;
    public static SoundEvent CHOP, PICK, LEVEL_UP, CARAVAN_HORN, QUEST_DONE;
    public static SoundEvent RAID_HORN, ALARM_BELL, RIFT_HUM, BOSS_ROAR;
    /** Wave VIS5: streamed music (tools/gen_music.py) and interface sounds. */
    public static net.minecraft.core.Holder<SoundEvent> MUSIC_TOWN_DAY, MUSIC_TOWN_NIGHT, MUSIC_TOWN_WINTER, MUSIC_FESTIVAL, MUSIC_BATTLE;
    public static SoundEvent UI_CLICK, UI_OPEN;

    private ModSounds() {}

    private static SoundEvent reg(String name) {
        Identifier id = Hearthholm.id(name);
        return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
    }

    private static net.minecraft.core.Holder<SoundEvent> music(String name) {
        Identifier id = Hearthholm.id(name);
        return Registry.registerForHolder(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
    }

    public static void init() {
        SAW = reg("workshop.saw");
        CHISEL = reg("workshop.chisel");
        HAMMER = reg("workshop.hammer");
        SIZZLE = reg("workshop.sizzle");
        BELL = reg("social.bell");
        MURMUR = reg("social.murmur");
        FESTIVAL = reg("social.festival");
        CHOP = reg("workshop.chop");
        PICK = reg("workshop.pick");
        LEVEL_UP = reg("social.level_up");
        CARAVAN_HORN = reg("town.caravan_horn");
        QUEST_DONE = reg("town.quest_done");
        WAR_HORN = reg("party.horn");
        RAID_HORN = reg("threat.raid_horn");
        ALARM_BELL = reg("threat.alarm_bell");
        RIFT_HUM = reg("threat.rift_hum");
        BOSS_ROAR = reg("threat.boss_roar");
        MUSIC_TOWN_DAY = music("music.town_day");
        MUSIC_TOWN_NIGHT = music("music.town_night");
        MUSIC_TOWN_WINTER = music("music.town_winter");
        MUSIC_FESTIVAL = music("music.festival");
        MUSIC_BATTLE = music("music.battle");
        UI_CLICK = reg("ui.click");
        UI_OPEN = reg("ui.open");
    }
}
