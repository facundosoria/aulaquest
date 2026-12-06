package com.utn.socialnotifications.bienestar.port.simulated;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.bienestar.port.LivesPort.LivesSnapshot;
import com.utn.socialnotifications.bienestar.port.RankingPort.RankingSnapshot;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The demo lives and ranking answer only while the simulation is on, from its defaults. */
class SimulatedLivesAndRankingPortTest {

    private final BienestarSimulationProperties properties = new BienestarSimulationProperties();
    private final SimulatedLivesPort lives = new SimulatedLivesPort(properties);
    private final SimulatedRankingPort ranking = new SimulatedRankingPort(properties);

    @Test
    void offTheyKnowNothing() {
        assertThat(lives.livesFor(UUID.randomUUID(), UUID.randomUUID())).isEmpty();
        assertThat(ranking.snapshotFor(UUID.randomUUID(), UUID.randomUUID())).isEmpty();
    }

    @Test
    void onTheyAnswerTheDefaults() {
        properties.setEnabled(true);
        properties.setDefaultLivesCurrent(2);

        assertThat(lives.livesFor(UUID.randomUUID(), UUID.randomUUID())).contains(new LivesSnapshot(2, 3, true));
        assertThat(ranking.snapshotFor(UUID.randomUUID(), UUID.randomUUID()))
                .contains(new RankingSnapshot(300, 50, 250));
    }
}
