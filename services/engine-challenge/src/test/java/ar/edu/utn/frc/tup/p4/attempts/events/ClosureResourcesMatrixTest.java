package ar.edu.utn.frc.tup.p4.attempts.events;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardRules;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeClosureResources;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeClosurePayload;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The resources block of a closure event is what Accounting settles: it spends the instances in
 * {@code active_item}, adds or subtracts a life and pays coins and XP (issue #454). This matrix
 * crosses every input that decides that block (category, verdict, item loadout, life hold and exam
 * flag) so a change in one rule cannot silently alter another.
 */
@DisplayName("Closure resources matrix (issue #454)")
class ClosureResourcesMatrixTest {

    private final AttemptClosureEventAssembler assembler =
            new AttemptClosureEventAssembler(new AttemptRewardRules(), Clock.systemUTC());

    /** Items a student can enter with; ids are fresh per test so lists never leak between cases. */
    enum Loadout {
        NONE(),
        SHIELD("ABSORB_FAILURE"),
        COINS("BOOST_COINS"),
        XP("BOOST_XP"),
        SHIELD_COINS_XP("ABSORB_FAILURE", "BOOST_COINS", "BOOST_XP"),
        UNKNOWN("MYSTERY_EFFECT");

        private final String[] effects;

        Loadout(String... effects) {
            this.effects = effects;
        }

        boolean hasShield() {
            return Arrays.asList(effects).contains("ABSORB_FAILURE");
        }
    }

    static Stream<Arguments> completedMatrix() {
        List<Arguments> cases = new ArrayList<>();
        for (ChallengeCategory category : ChallengeCategory.values()) {
            for (AcademicResultStatus verdict : List.of(AcademicResultStatus.PASSED, AcademicResultStatus.FAILED)) {
                for (Loadout loadout : Loadout.values()) {
                    for (boolean hold : List.of(true, false)) {
                        for (boolean exam : List.of(true, false)) {
                            cases.add(Arguments.of(category, verdict, loadout, hold, exam));
                        }
                    }
                }
            }
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "{0} {1} items={2} hold={3} exam={4}")
    @MethodSource("completedMatrix")
    @DisplayName("completed: items are always listed and the life follows category, verdict, shield, hold and exam")
    void completedResources(ChallengeCategory category, AcademicResultStatus verdict, Loadout loadout,
            boolean hold, boolean exam) {
        List<UUID> ids = idsFor(loadout);
        AttemptEntity attempt = attempt(category, loadout, ids, hold, exam);

        Event<ChallengeClosurePayload> event = assembler.completed(attempt, null, null, result(verdict));
        ChallengeClosureResources resources = event.payload().resources();

        assertThat(event.eventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_COMPLETED);
        assertThat(resources.activeItem()).containsExactlyElementsOf(asStrings(ids));
        boolean expectedLoss = category == ChallengeCategory.NORMAL && verdict == AcademicResultStatus.FAILED
                && !loadout.hasShield() && hold && !exam;
        assertThat(resources.subtractLive()).isEqualTo(expectedLoss);
        assertThat(resources.addLive())
                .isEqualTo(category == ChallengeCategory.RECOVERY && verdict == AcademicResultStatus.PASSED);
        assertThat(resources.addLive() && resources.subtractLive()).isFalse();
    }

    static Stream<Arguments> abortedMatrix() {
        List<Arguments> cases = new ArrayList<>();
        for (ClosureReason reason : ClosureReason.values()) {
            for (ChallengeCategory category : ChallengeCategory.values()) {
                for (Loadout loadout : Loadout.values()) {
                    cases.add(Arguments.of(reason, category, loadout));
                }
            }
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "{0} {1} items={2}")
    @MethodSource("abortedMatrix")
    @DisplayName("aborted: the reserved items are reported and nothing is paid or charged")
    void abortedResources(ClosureReason reason, ChallengeCategory category, Loadout loadout) {
        List<UUID> ids = idsFor(loadout);
        AttemptEntity attempt = attempt(category, loadout, ids, true, false);
        attempt.setCoins(new BigDecimal("75.00"));
        attempt.setExperience(120);

        Event<ChallengeClosurePayload> event = assembler.aborted(
                attempt, null, null, reason.name(), ClosurePerformer.system(), null, null);
        ChallengeClosureResources resources = event.payload().resources();

        assertThat(event.eventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_ABORTED);
        assertThat(resources.activeItem()).containsExactlyElementsOf(asStrings(ids));
        assertThat(resources.coins()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(resources.xp()).isZero();
        assertThat(resources.addLive()).isFalse();
        assertThat(resources.subtractLive()).isFalse();
    }

    @ParameterizedTest(name = "reason \"{0}\"")
    @ValueSource(strings = {"cancelled", " EXPIRED ", "Abandoned"})
    @DisplayName("an abort reason written in another case still reports the items")
    void abortReasonIsCaseInsensitive(String reason) {
        List<UUID> ids = idsFor(Loadout.SHIELD_COINS_XP);
        AttemptEntity attempt = attempt(ChallengeCategory.NORMAL, Loadout.SHIELD_COINS_XP, ids, true, false);

        ChallengeClosureResources resources = assembler.aborted(
                attempt, null, null, reason, null, null, null).payload().resources();

        assertThat(resources.activeItem()).containsExactlyElementsOf(asStrings(ids));
    }

    @ParameterizedTest(name = "stored \"{0}\"")
    @ValueSource(strings = {"", "   ", ",", " , , ", "[]", "[\"\"]", "not-an-id", "12345,abc"})
    @DisplayName("a stored value without valid instances sends an empty list, never garbage")
    void storedValueWithoutInstancesSendsAnEmptyList(String stored) {
        AttemptEntity attempt = attempt(ChallengeCategory.NORMAL, Loadout.NONE, List.of(), false, false);
        attempt.setUsedItems(stored);

        ChallengeClosureResources completed = assembler.completed(
                attempt, null, null, result(AcademicResultStatus.PASSED)).payload().resources();
        ChallengeClosureResources aborted = assembler.aborted(
                attempt, null, null, "CANCELLED", null, null, null).payload().resources();

        assertThat(completed.activeItem()).isEmpty();
        assertThat(aborted.activeItem()).isEmpty();
    }

    @Test
    @DisplayName("upper-case instance ids from an older row are still sent")
    void upperCaseIdsAreSent() {
        UUID id = UUID.randomUUID();
        AttemptEntity attempt = attempt(ChallengeCategory.NORMAL, Loadout.NONE, List.of(), false, false);
        attempt.setUsedItems(id.toString().toUpperCase());

        assertThat(assembler.completed(attempt, null, null, result(AcademicResultStatus.PASSED))
                .payload().resources().activeItem()).hasSize(1);
    }

    @Test
    @DisplayName("completed and aborted events of the same attempt list the same items")
    void completedAndAbortedAgree() {
        List<UUID> ids = idsFor(Loadout.SHIELD_COINS_XP);
        AttemptEntity attempt = attempt(ChallengeCategory.NORMAL, Loadout.SHIELD_COINS_XP, ids, true, false);

        List<String> completed = assembler.completed(attempt, null, null, result(AcademicResultStatus.FAILED))
                .payload().resources().activeItem();
        List<String> aborted = assembler.aborted(attempt, null, null, "EXPIRED", null, null, null)
                .payload().resources().activeItem();

        assertThat(completed).isEqualTo(aborted);
    }

    @Test
    @DisplayName("a shield only protects the life when it is in the effects the attempt stored")
    void shieldInstanceWithoutStoredEffectDoesNotProtect() {
        UUID shield = UUID.randomUUID();
        AttemptEntity attempt = attempt(ChallengeCategory.NORMAL, Loadout.NONE, List.of(shield), true, false);
        attempt.setItemEffects(null);

        ChallengeClosureResources resources = assembler.completed(
                attempt, null, null, result(AcademicResultStatus.FAILED)).payload().resources();

        assertThat(resources.activeItem()).containsExactly(shield.toString());
        assertThat(resources.subtractLive()).isTrue();
    }

    @ParameterizedTest(name = "effects \"{0}\"")
    @ValueSource(strings = {"ABSORB_FAILURE", "absorb_failure", " ABSORB_FAILURE ", "BOOST_XP,ABSORB_FAILURE"})
    @DisplayName("the shield is recognised however its stored effect is written")
    void shieldIsRecognisedInAnyWriting(String effects) {
        UUID shield = UUID.randomUUID();
        AttemptEntity attempt = attempt(ChallengeCategory.NORMAL, Loadout.NONE, List.of(shield), true, false);
        attempt.setItemEffects(effects);

        ChallengeClosureResources resources = assembler.completed(
                attempt, null, null, result(AcademicResultStatus.FAILED)).payload().resources();

        assertThat(resources.subtractLive()).isFalse();
        assertThat(resources.activeItem()).containsExactly(shield.toString());
    }

    // ---------------------------------------------------------------- helpers

    private static List<UUID> idsFor(Loadout loadout) {
        return Arrays.stream(loadout.effects).map(effect -> UUID.randomUUID()).toList();
    }

    private static List<String> asStrings(List<UUID> ids) {
        return ids.stream().map(UUID::toString).toList();
    }

    private static AttemptEntity attempt(ChallengeCategory category, Loadout loadout, List<UUID> ids,
            boolean hold, boolean exam) {
        AttemptEntity attempt = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .effectiveRetries(0)
                .id(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .category(category)
                .startedAt(LocalDateTime.of(2026, 10, 1, 10, 0))
                .completedAt(LocalDateTime.of(2026, 10, 1, 10, 30))
                .lifeHoldId(hold ? "hold-" + UUID.randomUUID() : null)
                .build();
        attempt.setExam(exam);
        attempt.setUsedItems(ids.isEmpty() ? null
                : ids.stream().map(UUID::toString).collect(Collectors.joining(",")));
        attempt.setItemEffects(loadout.effects.length == 0 ? null : String.join(",", loadout.effects));
        return attempt;
    }

    private static AttemptResultEntity result(AcademicResultStatus verdict) {
        return AttemptResultEntity.builder()
                .status(verdict)
                .score(verdict == AcademicResultStatus.PASSED ? new BigDecimal("85.00") : new BigDecimal("40.00"))
                .build();
    }
}
