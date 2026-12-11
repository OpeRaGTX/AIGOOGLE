package io.github.operagtx.hearthholm.test.server;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.List;
import java.util.function.Consumer;

/**
 * NeoForge server GameTests of hearthholm_test (both dists): {@code ./gradlew runGameTestServer} runs them all on a
 * dedicated test server and exits. Each test is a function on a plate structure from {@code tools/gen_test_structures.py}.
 */
@Mod("hearthholm_test")
public final class ServerGameTests {
    /** name, structure, time limit (ticks), the test itself. */
    record Def(String name, String structure, int maxTicks, Consumer<GameTestHelper> fn) {}

    static final List<Def> TESTS = List.of(
            new Def("nav_road_preference", "arena_32x32", 600, NavGameTests::roadPreference),
            new Def("nav_long_route_cached", "arena_64x24", 1600, NavGameTests::longRouteCached),
            new Def("nav_crowd_pass", "arena_32x32", 500, NavGameTests::crowdPass),
            new Def("nav_doors_and_gates", "arena_32x32", 700, NavGameTests::doorsAndGates));

    public ServerGameTests(IEventBus modBus) {
        modBus.addListener((RegisterEvent e) -> e.register(Registries.TEST_FUNCTION, h -> {
            for (Def d : TESTS) h.register(id(d.name), d.fn);
        }));
        modBus.addListener((RegisterGameTestsEvent e) -> {
            Holder<TestEnvironmentDefinition<?>> env = e.registerEnvironment(id("plain"), new TestEnvironmentDefinition.AllOf(List.of()));
            for (Def d : TESTS) {
                e.registerTest(id(d.name), new FunctionGameTestInstance(ResourceKey.create(Registries.TEST_FUNCTION, id(d.name)),
                        new TestData<>(env, id(d.structure), d.maxTicks, 5, true)));
            }
        });
    }

    static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("hearthholm_test", path);
    }
}
