package io.github.operagtx.hearthholm.test.harness;

/** A client test, run on its own thread once the title screen is up (see {@link HarnessRunner}). */
public interface ClientGameTest {
    void runTest(ClientGameTestContext ctx);
}
