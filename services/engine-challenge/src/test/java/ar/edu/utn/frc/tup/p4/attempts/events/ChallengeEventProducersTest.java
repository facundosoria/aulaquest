package ar.edu.utn.frc.tup.p4.attempts.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Verifies which producers the engine accepts on challenges.events while Tema 04 and 05 rename (#295). */
class ChallengeEventProducersTest {

    private static final String OLD_PRACTICAL = "practical-challenge-service";
    private static final String NEW_PRACTICAL = "tema-05-practical-challenge-service";
    private static final String OLD_THEORETICAL = "theoretical-challenge-service";
    private static final String NEW_THEORETICAL = "tema-04-theoretical-challenge-service";

    private final ChallengeEventProducers producers = ChallengeEventProducers.of(
            List.of(OLD_PRACTICAL, NEW_PRACTICAL), List.of(OLD_THEORETICAL, NEW_THEORETICAL));

    // --- Owner of each name ------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {OLD_PRACTICAL, NEW_PRACTICAL})
    void bothTema05NamesArePractical(String producer) {
        assertThat(producers.typeOf(producer)).contains(ChallengeType.PRACTICAL);
    }

    @ParameterizedTest
    @ValueSource(strings = {OLD_THEORETICAL, NEW_THEORETICAL})
    void bothTema04NamesAreTheoretical(String producer) {
        assertThat(producers.typeOf(producer)).contains(ChallengeType.THEORETICAL);
    }

    @ParameterizedTest
    @ValueSource(strings = {"tema-03-challenges-service", "another-service", "",
        "tema-05-practical-challenge-service-v2", "TEMA-05-PRACTICAL-CHALLENGE-SERVICE",
        " tema-05-practical-challenge-service", "tema-05-"})
    void anyOtherNameHasNoOwner(String producer) {
        assertThat(producers.typeOf(producer)).isEmpty();
    }

    @Test
    void aNullProducerHasNoOwner() {
        assertThat(producers.typeOf(null)).isEmpty();
    }

    // --- Names worth reporting ---------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"tema-05-practical-service", "tema-04-quiz-service", "theme-05-practical-challenge-service",
        "theme-04-theoretical-challenge-service", NEW_PRACTICAL + "-v2"})
    void anUnlistedContentTeamNameIsReported(String producer) {
        assertThat(producers.isUnlistedContentProducer(producer)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {OLD_PRACTICAL, NEW_PRACTICAL, OLD_THEORETICAL, NEW_THEORETICAL})
    void anAcceptedNameIsNeverReported(String producer) {
        assertThat(producers.isUnlistedContentProducer(producer)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"tema-03-challenges-service", "tema-08-accounting-service", "another-service",
        "TEMA-05-PRACTICAL-CHALLENGE-SERVICE", "tema-05-", "tema-5-practical", ""})
    void otherTeamsAndMalformedNamesAreNotReported(String producer) {
        assertThat(producers.isUnlistedContentProducer(producer)).isFalse();
    }

    @Test
    void aNullProducerIsNotReported() {
        assertThat(producers.isUnlistedContentProducer(null)).isFalse();
    }

    // --- Building the lists ------------------------------------------------------------------

    @Test
    void namesAreTrimmedAndBlankEntriesIgnored() {
        ChallengeEventProducers configured = ChallengeEventProducers.of(
                Arrays.asList(" " + NEW_PRACTICAL + " ", "", null, "  "), List.of(OLD_THEORETICAL));

        assertThat(configured.practical()).containsExactly(NEW_PRACTICAL);
        assertThat(configured.typeOf(NEW_PRACTICAL)).contains(ChallengeType.PRACTICAL);
    }

    @Test
    void repeatedNamesAreKeptOnce() {
        ChallengeEventProducers configured = ChallengeEventProducers.of(
                List.of(OLD_PRACTICAL, OLD_PRACTICAL, NEW_PRACTICAL), List.of(OLD_THEORETICAL));

        assertThat(configured.practical()).containsExactly(OLD_PRACTICAL, NEW_PRACTICAL);
    }

    @Test
    void theNamesKeepTheirConfigurationOrder() {
        assertThat(producers.practical()).containsExactly(OLD_PRACTICAL, NEW_PRACTICAL);
        assertThat(producers.theoretical()).containsExactly(OLD_THEORETICAL, NEW_THEORETICAL);
    }

    @Test
    void theExposedNamesCannotBeChanged() {
        assertThatThrownBy(() -> producers.practical().add("x")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> producers.theoretical().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void aSingleNamePerOwnerIsEnough() {
        ChallengeEventProducers contracted = ChallengeEventProducers.of(List.of(NEW_PRACTICAL), List.of(NEW_THEORETICAL));

        assertThat(contracted.typeOf(OLD_PRACTICAL)).isEmpty();
        assertThat(contracted.typeOf(NEW_PRACTICAL)).contains(ChallengeType.PRACTICAL);
    }

    @Test
    void anOwnerWithoutNamesIsRejected() {
        assertThatThrownBy(() -> ChallengeEventProducers.of(List.of(), List.of(OLD_THEORETICAL)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("At least one practical producer is required");
        assertThatThrownBy(() -> ChallengeEventProducers.of(List.of(OLD_PRACTICAL), List.of(" ")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("At least one theoretical producer is required");
    }

    @Test
    void aMissingListIsRejected() {
        assertThatThrownBy(() -> ChallengeEventProducers.of(null, List.of(OLD_THEORETICAL)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aNameCannotBelongToBothOwners() {
        assertThatThrownBy(() -> ChallengeEventProducers.of(List.of(OLD_PRACTICAL, "shared-service"),
                List.of("shared-service")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Producer shared-service cannot belong to both content owners");
    }
}
