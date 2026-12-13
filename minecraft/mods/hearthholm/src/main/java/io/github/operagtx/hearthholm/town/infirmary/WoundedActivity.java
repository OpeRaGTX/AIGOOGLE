package io.github.operagtx.hearthholm.town.infirmary;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;

/** INF1: a wounded resident lies in the infirmary cot and does nothing else until {@link Infirmary} lets them up. */
public final class WoundedActivity implements Activity {
    private final SettlerEntity s;

    public WoundedActivity(SettlerEntity s) { this.s = s; }

    @Override public boolean wants() { return Infirmary.wounded(s); }

    @Override public boolean tick() {
        if (!Infirmary.wounded(s)) return false;
        s.getNavigation().stop();
        s.setTarget(null);
        return true;
    }
}
