package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.ProcessedEventRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryProcessedEventRegistryTest {

    private final ProcessedEventRegistry registry = new InMemoryProcessedEventRegistry();

    @Test
    @DisplayName("A brand new event is accepted and counted")
    void shouldProcess_newEvent_acceptsAndCountsIt() {
        // GIVEN
        // WHEN
        boolean accepted = registry.shouldProcess("evt-1", "xp_base_dificultad", 1);

        // THEN
        assertThat(accepted).isTrue();
        assertThat(registry.processedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("The same event id is discarded the second time")
    void shouldProcess_duplicateEventId_discardsIt() {
        // GIVEN
        registry.shouldProcess("evt-1", "xp_base_dificultad", 1);

        // WHEN
        boolean accepted = registry.shouldProcess("evt-1", "xp_base_dificultad", 2);

        // THEN
        assertThat(accepted).isFalse();
        assertThat(registry.processedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("An equal or older version of the same parameter is discarded")
    void shouldProcess_outdatedVersion_discardsIt() {
        // GIVEN
        registry.shouldProcess("evt-1", "xp_base_dificultad", 3);

        // WHEN
        boolean accepted = registry.shouldProcess("evt-2", "xp_base_dificultad", 3);

        // THEN
        assertThat(accepted).isFalse();
    }

    @Test
    @DisplayName("A newer version of the same parameter is accepted")
    void shouldProcess_newerVersion_acceptsIt() {
        // GIVEN
        registry.shouldProcess("evt-1", "xp_base_dificultad", 1);

        // WHEN
        boolean accepted = registry.shouldProcess("evt-2", "xp_base_dificultad", 2);

        // THEN
        assertThat(accepted).isTrue();
    }

    @Test
    @DisplayName("Different parameters evolve independently")
    void shouldProcess_differentParameters_evolveIndependently() {
        // GIVEN
        registry.shouldProcess("evt-1", "xp_base_dificultad", 2);

        // WHEN
        boolean accepted = registry.shouldProcess("evt-2", "reintentos_max", 1);

        // THEN
        assertThat(accepted).isTrue();
    }

    @Test
    @DisplayName("A blank or null event id is never accepted")
    void shouldProcess_blankEventId_neverAccepts() {
        // GIVEN
        // WHEN
        boolean acceptedBlank = registry.shouldProcess("", "xp_base_dificultad", 1);
        boolean acceptedNull = registry.shouldProcess(null, "xp_base_dificultad", 1);

        // THEN
        assertThat(acceptedBlank).isFalse();
        assertThat(acceptedNull).isFalse();
    }

    @Test
    @DisplayName("A null param key does not throw and the event is accepted")
    void shouldProcess_nullParamKey_doesNotThrowAndAccepts() {
        // GIVEN an event without a param key

        // WHEN
        boolean accepted = registry.shouldProcess("evt-null-key", null, 1);

        // THEN
        assertThat(accepted).isTrue();
        assertThat(registry.processedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("An event without a version is accepted and skips the version tracking")
    void shouldProcess_nullVersion_acceptsWithoutRecordingVersion() {
        // GIVEN a known parameter key with a recorded version

        // WHEN an event of the same parameter carries no version
        boolean accepted = registry.shouldProcess("evt-null-version", "xp_base_dificultad", null);

        // THEN it is accepted and not discarded by the version check
        assertThat(accepted).isTrue();
        assertThat(registry.processedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("A null version is accepted even when the parameter already recorded a version")
    void shouldProcess_nullVersionWithRecordedParameter_accepts() {
        // GIVEN
        registry.shouldProcess("evt-1", "xp_base_dificultad", 5);

        // WHEN
        boolean accepted = registry.shouldProcess("evt-2", "xp_base_dificultad", null);

        // THEN
        assertThat(accepted).isTrue();
    }

    @Test
    @DisplayName("A negative version older than the recorded one is discarded")
    void shouldProcess_negativeVersion_discardsIt() {
        // GIVEN
        registry.shouldProcess("evt-1", "xp_base_dificultad", 1);

        // WHEN
        boolean accepted = registry.shouldProcess("evt-2", "xp_base_dificultad", -1);

        // THEN
        assertThat(accepted).isFalse();
    }
}