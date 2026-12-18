package io.github.operagtx.stagecraft.test;
import io.github.operagtx.stagecraft.Script;

import java.util.function.Predicate;

public final class ScriptCheck {
    static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        int[] clips = new int[Script.SLOTS];
        Predicate<String> item = key -> key.equals("iron_sword");
        Script s = new Script();
        var start = s.nodes[0];
        start.answers = " Свет , маяк, ,";
        check(start.accepts("свет") && start.accepts("  МАЯК  "), "multiple answers");
        check(!start.accepts("") && !start.accepts("ключ"), "empty or wrong password");
        start.yes.next = 1;
        check(s.validate(clips,item).contains("пустую"), "missing line");
        s.nodes[1].text = "Проходи";
        start.yes.scene=0;
        check(s.validate(clips,item).contains("Нет сцены"), "missing scene");
        s.scenes[0].title="К сундуку";
        check(s.validate(clips,item).contains("Нет записи"), "missing recording");
        clips[0]=120;
        s.scenes[0].then=0;
        check(s.validate(clips,item).contains("цикл"), "cycle");
        s.scenes[0].then=-1;
        s.mode=Script.Mode.PATROL;
        check(s.validate(clips,item).contains("маршрут"), "missing route");
        s.route.add(new Script.Point(1,2,3,10,-90));
        s.hand="some_command";
        check(s.validate(clips,item).contains("предмета"), "unknown prop");
        s.hand="iron_sword";
        Script copy = Script.decode(s.encode());
        check(copy.validate(clips,item)==null && copy.route.equals(s.route)
            && copy.nodes[0].yes.scene==0 && copy.nodes[0].no.scene==-1, "round trip");
    }
}
