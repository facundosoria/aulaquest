package ar.edu.utn.frc.tup.p4.progress.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.progress.builder.AttemptEntityTestDataBuilder;
import ar.edu.utn.frc.tup.p4.progress.builder.AttemptResultEntityTestDataBuilder;
import ar.edu.utn.frc.tup.p4.progress.model.CountedAttemptRule;
import ar.edu.utn.frc.tup.p4.progress.service.ChallengeScoreResolver.ChallengeScore;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Edge cases of the counted-score rule and result visibility (G09-HU41). */
class ChallengeScoreResolverTest {

    private final ChallengeVersionRepository versions = mock(ChallengeVersionRepository.class);
    private ChallengeScoreResolver resolver;

    @BeforeEach
    void setUp() {
        when(versions.findAllById(any())).thenAnswer(invocation -> {
            Iterable<UUID> ids = invocation.getArgument(0);
            List<ChallengeVersionEntity> pinned = new ArrayList<>();
            ids.forEach(id -> pinned.add(version(id)));
            return pinned;
        });
        resolver = new ChallengeScoreResolver(new ProgressResultVisibility(versions, Clock.systemUTC()));
    }

    @Test
    void bestComparesRawPercentagesOfThePinnedScales() {
        UUID largeVersion = UUID.randomUUID();
        UUID smallVersion = UUID.randomUUID();
        AttemptEntity first = attempt(largeVersion, 1, AttemptStatus.COMPLETED);
        AttemptEntity second = attempt(smallVersion, 2, AttemptStatus.COMPLETED);
        ChallengeVersionEntity large = version(largeVersion);
        large.setMaxScore(100);
        ChallengeVersionEntity small = version(smallVersion);
        small.setMaxScore(10);
        doReturn(List.of(large, small)).when(versions).findAllById(any());
        ChallengeScore score = resolver.resolve(List.of(first, second),
                List.of(result(first, "80"), result(second, "10")), CountedAttemptRule.BEST, true);
        assertThat(score.countedAttemptId()).isEqualTo(second.getId());
        assertThat(score.countedScore()).isEqualByComparingTo("10");
    }

    @Test
    @DisplayName("A student does not see the preliminary result of a pending manual attempt")
    void studentDoesNotSeePreliminaryManualResults() {
        UUID versionId = UUID.randomUUID();
        AttemptEntity graded = attempt(versionId, 1, AttemptStatus.COMPLETED);
        AttemptEntity pending = attempt(versionId, 2, AttemptStatus.PENDING_MANUAL);
        List<AttemptResultEntity> results = List.of(result(graded, "90.00"), result(pending, "100.00"));

        ChallengeScore student = resolver.resolve(
                List.of(graded, pending), results, CountedAttemptRule.BEST, true);
        ChallengeScore staff = resolver.resolve(
                List.of(graded, pending), results, CountedAttemptRule.BEST, false);

        // The preliminary score never counts for anyone: only an attempt closed with a verdict is
        // eligible. What the student additionally loses is the sight of that attempt, which is what
        // masks their challenge status while the professor grades.
        assertThat(student.hiddenAttempts()).containsExactly(pending.getId());
        assertThat(student.hasHiddenAttempts()).isTrue();
        assertThat(student.bestScore()).isEqualByComparingTo("90.00");
        assertThat(student.countedScore()).isEqualByComparingTo("90.00");
        assertThat(student.countedAttemptId()).isEqualTo(graded.getId());
        assertThat(staff.hiddenAttempts()).isEmpty();
        assertThat(staff.hasHiddenAttempts()).isFalse();
        assertThat(staff.bestScore()).isEqualByComparingTo("90.00");
        assertThat(staff.countedAttemptId()).isEqualTo(graded.getId());
    }

    @Test
    @DisplayName("LAST selects the latest definitive result before hiding it, never an earlier visible one")
    void lastSelectsTheEmbargoedLatestResultAndHidesIt() {
        UUID openVersionId = UUID.randomUUID();
        UUID embargoedVersionId = UUID.randomUUID();
        AttemptEntity visible = attempt(openVersionId, 1, AttemptStatus.COMPLETED);
        AttemptEntity embargoed = attempt(embargoedVersionId, 2, AttemptStatus.COMPLETED);
        ChallengeVersionEntity embargoedVersion = version(embargoedVersionId);
        embargoedVersion.setResultsVisibility(ResultsVisibility.AFTER_CLOSE);
        embargoedVersion.setDueDate(LocalDateTime.now().plusDays(7));
        Map<UUID, ChallengeVersionEntity> pinned = Map.of(
                openVersionId, version(openVersionId), embargoedVersionId, embargoedVersion);
        List<AttemptEntity> attempts = List.of(visible, embargoed);
        List<AttemptResultEntity> results = List.of(failedResult(visible, "60.00"), result(embargoed, "90.00"));

        ChallengeScore student = resolver.resolveWithVersions(attempts, results, CountedAttemptRule.LAST, true, pinned);
        ChallengeScore staff = resolver.resolveWithVersions(attempts, results, CountedAttemptRule.LAST, false, pinned);

        assertThat(student.hiddenAttempts()).containsExactly(embargoed.getId());
        assertThat(student.countedAttemptId()).isNull();
        assertThat(student.countedScore()).isNull();
        assertThat(student.bestScore()).isNull();
        assertThat(staff.countedAttemptId()).isEqualTo(embargoed.getId());
        assertThat(staff.countedScore()).isEqualByComparingTo("90.00");
        assertThat(staff.bestScore()).isEqualByComparingTo("90.00");
    }

    @Test
    @DisplayName("BEST only reads the pinned scale of scored attempts")
    void bestIgnoresTheScaleOfAnUnscoredAttempt() {
        UUID scoredVersionId = UUID.randomUUID();
        AttemptEntity scored = attempt(scoredVersionId, 1, AttemptStatus.COMPLETED);
        AttemptEntity unscored = attempt(UUID.randomUUID(), 2, AttemptStatus.COMPLETED);

        ChallengeScore score = resolver.resolveWithVersions(List.of(scored, unscored),
                List.of(result(scored, "70.00")), CountedAttemptRule.BEST, false,
                Map.of(scoredVersionId, version(scoredVersionId)));

        assertThat(score.countedAttemptId()).isEqualTo(scored.getId());
    }

    @Test
    @DisplayName("The counted attempt follows BEST, LAST and FIRST_PASSED")
    void countedAttemptFollowsTheConfiguredRule() {
        UUID versionId = UUID.randomUUID();
        AttemptEntity first = attempt(versionId, 1, AttemptStatus.COMPLETED);
        AttemptEntity second = attempt(versionId, 2, AttemptStatus.COMPLETED);
        AttemptEntity third = attempt(versionId, 3, AttemptStatus.COMPLETED);
        List<AttemptEntity> attempts = List.of(first, second, third);
        List<AttemptResultEntity> results = List.of(
                failedResult(first, "60.00"), result(second, "80.00"), failedResult(third, "70.00"));

        assertThat(resolver.resolve(attempts, results, CountedAttemptRule.BEST, false).countedAttemptId())
                .isEqualTo(second.getId());
        assertThat(resolver.resolve(attempts, results, CountedAttemptRule.LAST, false).countedAttemptId())
                .isEqualTo(third.getId());
        assertThat(resolver.resolve(attempts, results, CountedAttemptRule.FIRST_PASSED, false).countedAttemptId())
                .isEqualTo(second.getId());
    }

    @Test
    @DisplayName("Recovery attempts never define the counted score")
    void recoveryAttemptsDoNotCount() {
        UUID versionId = UUID.randomUUID();
        AttemptEntity normal = attempt(versionId, 1, AttemptStatus.COMPLETED);
        AttemptEntity recovery = AttemptEntityTestDataBuilder.anAttempt()
                .withChallengeVersionId(versionId).withAttemptNumber(null).asRecovery().build();
        List<AttemptResultEntity> results = List.of(result(normal, "50.00"), result(recovery, "90.00"));

        ChallengeScore score = resolver.resolve(
                List.of(normal, recovery), results, CountedAttemptRule.BEST, false);

        assertThat(score.countedAttemptId()).isEqualTo(normal.getId());
        assertThat(score.countedScore()).isEqualByComparingTo("50.00");
        assertThat(score.bestScore()).isEqualByComparingTo("50.00");
    }

    @Test
    @DisplayName("A preliminary result never counts until the attempt closes with a verdict")
    void preliminaryResultOfAnOpenAttemptDoesNotCount() {
        UUID versionId = UUID.randomUUID();
        AttemptEntity started = AttemptEntityTestDataBuilder.anAttempt()
                .withChallengeVersionId(versionId).asStarted().build();
        AttemptEntity pending = attempt(versionId, 2, AttemptStatus.PENDING_MANUAL);

        ChallengeScore score = resolver.resolve(
                List.of(started, pending), List.of(result(started, "75.00"), result(pending, "95.00")),
                CountedAttemptRule.BEST, false);

        assertThat(score.bestScore()).isNull();
        assertThat(score.countedScore()).isNull();
        assertThat(score.countedAttemptId()).isNull();
        assertThat(score.hasHiddenAttempts()).isFalse();
    }

    @Test
    @DisplayName("An empty history answers with no score and no hidden attempt")
    void emptyHistoryHasNoScore() {
        ChallengeScore score = resolver.resolve(List.of(), List.of(), CountedAttemptRule.LAST, false);

        assertThat(score.bestScore()).isNull();
        assertThat(score.countedScore()).isNull();
        assertThat(score.countedAttemptId()).isNull();
        assertThat(score.hasHiddenAttempts()).isFalse();
        verifyNoInteractions(versions);
    }

    @Test
    @DisplayName("Pinned scales already loaded are reused without another version lookup")
    void resolvedVersionsAreReused() {
        UUID versionId = UUID.randomUUID();
        AttemptEntity first = AttemptEntityTestDataBuilder.anAttempt()
                .withChallengeVersionId(versionId).withAttemptNumber(2)
                .withStatus(AttemptStatus.COMPLETED).build();
        List<AttemptResultEntity> results = List.of(result(first, "100.00"));

        ChallengeScore score = resolver.resolveWithVersions(
                List.of(first), results, CountedAttemptRule.BEST, false,
                Map.of(versionId, version(versionId)));

        assertThat(score.countedScore()).isEqualByComparingTo("100.00");
        verifyNoInteractions(versions);
    }

    @Test
    void rejectsABestAttemptWithoutItsPinnedScale() {
        UUID missing = UUID.randomUUID();
        AttemptEntity attempt = attempt(missing, 1, AttemptStatus.COMPLETED);
        assertThatThrownBy(() -> resolver.resolveWithVersions(List.of(attempt), List.of(result(attempt, "80")),
                CountedAttemptRule.BEST, false, Map.of()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(missing.toString());
        attempt.setChallengeVersionId(null);
        assertThatThrownBy(() -> resolver.resolveWithVersions(List.of(attempt), List.of(result(attempt, "80")),
                CountedAttemptRule.BEST, false, Map.of()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Pinned challenge version");
    }

    private static ChallengeVersionEntity version(UUID id) {
        return ChallengeVersionEntity.builder().id(id).maxScore(100).build();
    }

    private static AttemptEntity attempt(UUID versionId, int number, AttemptStatus status) {
        return AttemptEntityTestDataBuilder.anAttempt()
                .withChallengeVersionId(versionId)
                .withAttemptNumber(number)
                .withStatus(status)
                .build();
    }

    private static AttemptResultEntity result(AttemptEntity attempt, String score) {
        return AttemptResultEntityTestDataBuilder.anAttemptResult()
                .withAttemptId(attempt.getId()).asPassed(score).build();
    }

    private static AttemptResultEntity failedResult(AttemptEntity attempt, String score) {
        return AttemptResultEntityTestDataBuilder.anAttemptResult()
                .withAttemptId(attempt.getId()).asFailed(score).build();
    }
}
