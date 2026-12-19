package io.github.operagtx.stagecraft;

import com.google.gson.Gson;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Predicate;

/** Small editable part of an actor. Recorded frames never travel in an editor request. */
public final class Script {
    public static final Gson JSON = new Gson();
    public static final int SLOTS = 4, NODES = 8;
    public enum Mode {
        STILL("Стоит"), ROAM("Гуляет"), PATROL("Патруль"), GUARD("Страж"), HOSTILE("Враг"), FOLLOW("Следует");
        public final String label;
        Mode(String label) { this.label = label; }
    }
    public static final String[] LOOKS = {"Стив", "Алекс", "Нур", "Зомби", "Кадавр", "Утопленник"};
    public String name = "Актёр";
    public int look, hp = 20, damage = 3, speed = 100, range = 12;
    public String hand = "", offhand = "", helmet = "", follow = "";
    public Mode mode = Mode.STILL;
    public boolean loop = true, returnHome = true, nearest = true;
    public List<Point> route = new ArrayList<>();
    public record Point(int x, int y, int z, int pause, int yaw) {}
    public Node[] nodes = new Node[NODES];
    public Scene[] scenes = new Scene[SLOTS];

    public static final class Node {
        public String text = "", answers = "";
        public Edge yes = new Edge(), no = new Edge();
        public boolean free() { return !answers.isBlank(); }
        public boolean accepts(String s) {
            return Arrays.stream(answers.split(",")).map(String::strip)
                .anyMatch(a -> !a.isEmpty() && a.equalsIgnoreCase(s.strip()));
        }
    }
    public static final class Rule {
        public String item = "", key = "", expect = "", write = "", denial = "";
        public boolean shared;
    }
    public enum Timing {
        AFTER("После сцены"), CLICK("По ПКМ после сцены"), NOW("Сразу");
        public final String label;
        Timing(String label) { this.label = label; }
        public Timing cycle() { return values()[(ordinal()+1)%values().length]; }
    }
    public enum Lever {
        RECORDED("как в записи"), TOGGLE("переключить"), ON("включить"), OFF("выключить"), SKIP("пропуск");
        public final String label;
        Lever(String label) { this.label = label; }
        public Lever cycle() { return values()[(ordinal()+1)%values().length]; }
        public boolean target(boolean current, boolean recorded) {
            return switch (this) {
                case RECORDED -> recorded;
                case TOGGLE -> !current;
                case ON -> true;
                case OFF -> false;
                case SKIP -> current;
            };
        }
    }
    public static final class Edge {
        public Timing timing = Timing.AFTER;
        public Rule rule = new Rule();
        public String button = "", reply = "";
        public int next = -1, scene = -1;
    }
    public static final class Scene {
        public String title = "", signal = "";
        public int delay, then = -1;
        public boolean breakBlocks, skipButtons;
        public Lever lever = Lever.RECORDED;
    }
    public Script() {
        Arrays.setAll(nodes, i -> new Node());
        Arrays.setAll(scenes, i -> new Scene());
        nodes[0].text = "Здравствуй, путник!";
        nodes[0].yes.button = "До встречи";
    }
    public String encode() { return JSON.toJson(this); }
    public static Script decode(String s) { return JSON.fromJson(s, Script.class); }

    public String validate(int[] lengths, Predicate<String> validItem) {
        if (name.isBlank() || name.length() > 40 || mode == null || look < 0 || look >= LOOKS.length
            || hp < 1 || hp > 200 || damage < 1 || damage > 40 || range < 2 || range > 48
            || speed < 10 || speed > 200 || follow.length() > 16) return "Проверьте имя и характеристики";
        for (String item : List.of(hand, offhand, helmet))
            if (!item.isBlank() && !validItem.test(item)) return "Нет предмета " + item;
        if (nodes.length != NODES || scenes.length != SLOTS || route.size() > 32
            || encode().getBytes(StandardCharsets.UTF_8).length > 20000) return "Слишком много данных";
        for (Point p : route)
            if (p.pause < 0 || p.pause > 1200 || p.yaw < -180 || p.yaw > 180) return "Ошибка точки пути";
        if (mode == Mode.PATROL && route.isEmpty()) return "Сначала отметьте маршрут";
        for (int i = 0; i < SLOTS; i++) {
            Scene s = scenes[i];
            if (s.lever == null || s.delay < 0 || s.delay > 1200 || s.title.length() > 32 || s.signal.length() > 32) return "Проверьте сцену " + (i+1);
            if (s.then != -1) {
                String error = checkScene(s.then, lengths);
                if (error != null) return error;
            }
        }
        if (nodes[0].text.isBlank()) return "Нет первой реплики";
        for (Node n : nodes) {
            if (n.text.length() > 160 || n.answers.length() > 120) return "Слишком длинная реплика";
            for (Edge e : List.of(n.yes, n.no)) {
                if (e.timing == null) return "Выберите время перехода";
                if (e.button.length() > 40 || e.reply.length() > 120) return "Слишком длинный ответ";
                var r = e.rule;
                if (!r.item.isBlank() && !validItem.test(r.item)) return "Нет предмета " + r.item;
                if (r.key.length()>32 || r.expect.length()>32 || r.write.length()>32 || r.denial.length()>120)
                    return "Слишком длинное условие";
                if (r.key.isBlank() && (!r.expect.isBlank() || !r.write.isBlank())) return "Укажите имя переменной";
                if (e.next != -1 && (e.next < 0 || e.next >= NODES || nodes[e.next].text.isBlank()))
                    return "Переход в пустую реплику " + (e.next + 1);
                if (e.scene != -1) {
                    String error = checkScene(e.scene, lengths);
                    if (error != null) return error;
                }
            }
        }
        return null;
    }

    public String checkScene(int i, int[] lengths) {
        for (int n = 0; ; n++) {
            if (i < 0 || i >= SLOTS || scenes[i].title.isBlank()) return "Нет сцены " + (i+1);
            if (lengths[i] == 0) return "Нет записи для «" + scenes[i].title + "»";
            if (n >= SLOTS) return "Сцены образуют цикл";
            i = scenes[i].then;
            if (i == -1) return null;
        }
    }
}
