package com.utn.socialnotifications.bienestar.port.simulated;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.bienestar.port.CurriculumPort.ChallengePlacement;
import com.utn.socialnotifications.bienestar.port.CurriculumPort.ProgressAvailability;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The demo curriculum: where a challenge belongs and how much progress a student has. */
class SimulatedCurriculumPortTest {

    private final BienestarSimulationProperties properties = new BienestarSimulationProperties();
    private final SimulatedCurriculumPort port = new SimulatedCurriculumPort(properties);

    @Test
    void offItKnowsNothing() {
        properties.setFallbackCourseId(UUID.randomUUID());

        assertThat(port.locate("ch-1")).isEmpty();
        assertThat(port.availableFor(UUID.randomUUID(), UUID.randomUUID())).isEmpty();
    }

    @Test
    void aConfiguredChallengeKeepsItsCourseAndWhetherItIsMandatory() {
        final UUID course = UUID.randomUUID();
        final BienestarSimulationProperties.ChallengeRule rule = new BienestarSimulationProperties.ChallengeRule();
        rule.setCourseId(course);
        rule.setMandatory(false);
        properties.setEnabled(true);
        properties.setChallenges(Map.of("ch-1", rule));

        assertThat(port.locate("ch-1")).contains(new ChallengePlacement(course, false));
    }

    @Test
    void anUnknownChallengeFallsBackToTheDefaultCourseAsMandatory() {
        final UUID fallback = UUID.randomUUID();
        properties.setEnabled(true);
        properties.setFallbackCourseId(fallback);
        properties.setChallenges(Map.of("ch-2", new BienestarSimulationProperties.ChallengeRule()));

        assertThat(port.locate("ch-1")).contains(new ChallengePlacement(fallback, true));
        assertThat(port.locate("ch-2")).contains(new ChallengePlacement(fallback, true));
    }

    @Test
    void withoutAFallbackAnUnknownChallengeIsNowhere() {
        properties.setEnabled(true);

        assertThat(port.locate("ch-1")).isEmpty();
    }

    @Test
    void progressComesFromTheDemoDefaults() {
        properties.setEnabled(true);
        properties.setDefaultMandatoryCompleted(4);

        assertThat(port.availableFor(UUID.randomUUID(), UUID.randomUUID()))
                .contains(new ProgressAvailability(4, 10, 3));
    }
}
