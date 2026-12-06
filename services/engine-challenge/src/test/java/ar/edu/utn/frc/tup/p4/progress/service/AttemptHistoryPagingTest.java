package ar.edu.utn.frc.tup.p4.progress.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.progress.model.AttemptHistoryChallengeState;
import ar.edu.utn.frc.tup.p4.progress.model.AttemptHistoryFilterState;
import ar.edu.utn.frc.tup.p4.progress.model.AttemptHistoryQuery;
import ar.edu.utn.frc.tup.p4.progress.model.ChallengeGrade;
import ar.edu.utn.frc.tup.p4.progress.service.AttemptHistoryPaging.CandidateChallenge;
import ar.edu.utn.frc.tup.p4.progress.service.AttemptHistoryPaging.PagedSelection;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("AttemptHistoryPaging Unit Tests")
class AttemptHistoryPagingTest {

    @Test
    @DisplayName("normalize handles diacritics, uppercase and empty strings")
    void normalizeHandlesDiacriticsAndCase() {
        assertThat(AttemptHistoryPaging.normalize("Desafío Álgebra")).isEqualTo("desafio algebra");
        assertThat(AttemptHistoryPaging.normalize("PROGRAMACIÓN")).isEqualTo("programacion");
        assertThat(AttemptHistoryPaging.normalize(null)).isEmpty();
    }

    @Test
    @DisplayName("resolveState respects priority: pendingCorrection > passed > failed > inProgress > notStarted")
    void resolveStateFollowsStrictPriority() {
        UUID id = UUID.randomUUID();

        // 1. pendingCorrection takes precedence
        ChallengeGrade pending = grade(id, true, AcademicResultStatus.PASSED, ChallengeProgressStatus.COMPLETED);
        assertThat(AttemptHistoryChallengeState.evaluate(pending)).isEqualTo(AttemptHistoryChallengeState.PENDING_CORRECTION);

        // 2. passed: verdict PASSED or status COMPLETED
        ChallengeGrade passedVerdict = grade(id, false, AcademicResultStatus.PASSED, ChallengeProgressStatus.IN_PROGRESS);
        assertThat(AttemptHistoryChallengeState.evaluate(passedVerdict)).isEqualTo(AttemptHistoryChallengeState.PASSED);

        ChallengeGrade completedStatus = grade(id, false, null, ChallengeProgressStatus.COMPLETED);
        assertThat(AttemptHistoryChallengeState.evaluate(completedStatus)).isEqualTo(AttemptHistoryChallengeState.PASSED);

        // 3. failed: verdict FAILED or status FAILED
        ChallengeGrade failedVerdict = grade(id, false, AcademicResultStatus.FAILED, ChallengeProgressStatus.IN_PROGRESS);
        assertThat(AttemptHistoryChallengeState.evaluate(failedVerdict)).isEqualTo(AttemptHistoryChallengeState.FAILED);

        ChallengeGrade failedStatus = grade(id, false, null, ChallengeProgressStatus.FAILED);
        assertThat(AttemptHistoryChallengeState.evaluate(failedStatus)).isEqualTo(AttemptHistoryChallengeState.FAILED);

        // 4. inProgress: status IN_PROGRESS
        ChallengeGrade inProgress = grade(id, false, null, ChallengeProgressStatus.IN_PROGRESS);
        assertThat(AttemptHistoryChallengeState.evaluate(inProgress)).isEqualTo(AttemptHistoryChallengeState.IN_PROGRESS);

        // 5. notStarted
        ChallengeGrade notStarted = grade(id, false, null, ChallengeProgressStatus.NOT_STARTED);
        assertThat(AttemptHistoryChallengeState.evaluate(notStarted)).isEqualTo(AttemptHistoryChallengeState.NOT_STARTED);
    }

    @Test
    @DisplayName("resolveActivityKey resolves startedAt ?? submittedAt ?? completedAt and max across attempts")
    void resolveActivityKeyPicksNewestAvailableTimestamp() {
        LocalDateTime t1 = LocalDateTime.of(2026, 10, 1, 10, 0);
        LocalDateTime t2 = LocalDateTime.of(2026, 10, 2, 12, 0);
        LocalDateTime t3 = LocalDateTime.of(2026, 10, 3, 15, 0);

        AttemptEntity a1 = AttemptEntity.builder().id(UUID.randomUUID()).startedAt(t1).build();
        AttemptEntity a2 = AttemptEntity.builder().id(UUID.randomUUID()).submittedAt(t3).build();
        AttemptEntity a3 = AttemptEntity.builder().id(UUID.randomUUID()).completedAt(t2).build();

        assertThat(AttemptHistoryPaging.resolveActivityKey(List.of(a1, a2, a3))).isEqualTo(t3);

        AttemptEntity noTimestamp = AttemptEntity.builder().id(UUID.randomUUID()).build();
        assertThat(AttemptHistoryPaging.resolveActivityKey(List.of(noTimestamp))).isNull();
    }

    @Test
    @DisplayName("filterAndSort applies search, state, type and sorts newest first")
    void filterAndSortAppliesAllCriteria() {
        LocalDateTime now = LocalDateTime.now();
        UUID id1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID id2 = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID id3 = UUID.fromString("00000000-0000-0000-0000-000000000003");

        CandidateChallenge c1 = candidate(id1, "Matemática Discreta", ChallengeType.THEORETICAL,
                AttemptHistoryChallengeState.PASSED, now.minusDays(2));
        CandidateChallenge c2 = candidate(id2, "Programación Concurrente", ChallengeType.PRACTICAL,
                AttemptHistoryChallengeState.IN_PROGRESS, now.minusDays(1));
        CandidateChallenge c3 = candidate(id3, "Matemáticas Especiales", ChallengeType.THEORETICAL,
                AttemptHistoryChallengeState.PASSED, now);

        // Search filter matching c1 and c3
        AttemptHistoryQuery querySearch = new AttemptHistoryQuery(0, 10, "matematica", null, null, null);
        List<CandidateChallenge> resultSearch = AttemptHistoryPaging.filterAndSort(List.of(c1, c2, c3), querySearch);
        assertThat(resultSearch).containsExactly(c3, c1); // c3 is newer than c1

        // State filter
        AttemptHistoryQuery queryState = new AttemptHistoryQuery(
                0, 10, null, AttemptHistoryFilterState.IN_PROGRESS, null, null);
        List<CandidateChallenge> resultState = AttemptHistoryPaging.filterAndSort(List.of(c1, c2, c3), queryState);
        assertThat(resultState).containsExactly(c2);

        // Type filter
        AttemptHistoryQuery queryType = new AttemptHistoryQuery(
                0, 10, null, null, ChallengeType.PRACTICAL, null);
        List<CandidateChallenge> resultType = AttemptHistoryPaging.filterAndSort(List.of(c1, c2, c3), queryType);
        assertThat(resultType).containsExactly(c2);
    }

    @Test
    @DisplayName("slice deep links to the target challenge if present, or reports found=false")
    void sliceHandlesDeepLinkAndPaging() {
        LocalDateTime now = LocalDateTime.now();
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        UUID id3 = UUID.randomUUID();

        CandidateChallenge c1 = candidate(id1, "C1", ChallengeType.THEORETICAL, AttemptHistoryChallengeState.PASSED, now);
        CandidateChallenge c2 = candidate(id2, "C2", ChallengeType.THEORETICAL, AttemptHistoryChallengeState.PASSED, now.minusHours(1));
        CandidateChallenge c3 = candidate(id3, "C3", ChallengeType.THEORETICAL, AttemptHistoryChallengeState.PASSED, now.minusHours(2));

        List<CandidateChallenge> items = List.of(c1, c2, c3);

        // Deep link found in page 1 with page size 2 (c3 is at index 2 -> page 1, index 0)
        PagedSelection<CandidateChallenge> selectionFound = AttemptHistoryPaging.slice(items, 0, 2, id3);
        assertThat(selectionFound.focus()).isNotNull();
        assertThat(selectionFound.focus().found()).isTrue();
        assertThat(selectionFound.focus().page()).isEqualTo(1);
        assertThat(selectionFound.focus().index()).isZero();
        assertThat(selectionFound.pagination().page()).isEqualTo(1);
        assertThat(selectionFound.pagination().pageSize()).isEqualTo(2);
        assertThat(selectionFound.pagination().totalItems()).isEqualTo(3);
        assertThat(selectionFound.pagination().totalPages()).isEqualTo(2);
        assertThat(selectionFound.items()).containsExactly(c3);

        // Deep link not found -> falls back to requested page 0
        UUID unknown = UUID.randomUUID();
        PagedSelection<CandidateChallenge> selectionNotFound = AttemptHistoryPaging.slice(items, 0, 2, unknown);
        assertThat(selectionNotFound.focus()).isNotNull();
        assertThat(selectionNotFound.focus().found()).isFalse();
        assertThat(selectionNotFound.focus().page()).isZero();
        assertThat(selectionNotFound.focus().index()).isEqualTo(-1);
        assertThat(selectionNotFound.pagination().page()).isZero();
        assertThat(selectionNotFound.items()).containsExactly(c1, c2);

        // Out-of-range page
        PagedSelection<CandidateChallenge> outOfRange = AttemptHistoryPaging.slice(items, 5, 2, null);
        assertThat(outOfRange.focus()).isNull();
        assertThat(outOfRange.pagination().page()).isEqualTo(5);
        assertThat(outOfRange.pagination().totalItems()).isEqualTo(3);
        assertThat(outOfRange.pagination().totalPages()).isEqualTo(2);
        assertThat(outOfRange.items()).isEmpty();

        // Integer overflow regression test (page = Integer.MAX_VALUE)
        PagedSelection<CandidateChallenge> overflowPage = AttemptHistoryPaging.slice(items, Integer.MAX_VALUE, 50, null);
        assertThat(overflowPage.focus()).isNull();
        assertThat(overflowPage.pagination().page()).isEqualTo(Integer.MAX_VALUE);
        assertThat(overflowPage.pagination().totalItems()).isEqualTo(3);
        assertThat(overflowPage.pagination().totalPages()).isEqualTo(1);
        assertThat(overflowPage.items()).isEmpty();
    }

    @Test
    @DisplayName("Filters are applied BEFORE pagination: 11 candidates, 5 matching, pageSize 2 yields 3 pages")
    void filtersAppliedBeforePagination() {
        LocalDateTime now = LocalDateTime.now();
        List<CandidateChallenge> candidates = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            UUID id = UUID.randomUUID();
            boolean match = i < 5;
            String title = match ? "Algoritmos básicos " + i : "Estructuras de datos " + i;
            AttemptHistoryChallengeState state = match
                    ? AttemptHistoryChallengeState.PASSED : AttemptHistoryChallengeState.FAILED;
            ChallengeType type = match ? ChallengeType.THEORETICAL : ChallengeType.PRACTICAL;
            candidates.add(candidate(id, title, type, state, now.minusHours(i)));
        }

        // Combined filter (search + state + type)
        AttemptHistoryQuery query = new AttemptHistoryQuery(
                0, 2, "algoritmos", AttemptHistoryFilterState.PASSED, ChallengeType.THEORETICAL, null);
        List<CandidateChallenge> filtered = AttemptHistoryPaging.filterAndSort(candidates, query);
        assertThat(filtered).hasSize(5);

        PagedSelection<CandidateChallenge> page0 = AttemptHistoryPaging.slice(filtered, 0, 2, null);
        assertThat(page0.pagination().totalItems()).isEqualTo(5);
        assertThat(page0.pagination().totalPages()).isEqualTo(3);
        assertThat(page0.items()).hasSize(2);

        PagedSelection<CandidateChallenge> page1 = AttemptHistoryPaging.slice(filtered, 1, 2, null);
        assertThat(page1.items()).hasSize(2);

        PagedSelection<CandidateChallenge> page2 = AttemptHistoryPaging.slice(filtered, 2, 2, null);
        assertThat(page2.items()).hasSize(1);
    }

    @Test
    @DisplayName("Stable global order: newest first by max timestamp, nulls last, ties by challengeId ascending, pages concatenate cleanly")
    void stableGlobalOrderWithTiesAndNulls() {
        LocalDateTime t1 = LocalDateTime.of(2026, 10, 10, 12, 0);
        LocalDateTime t2 = LocalDateTime.of(2026, 10, 10, 13, 0);

        UUID id1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID id2 = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID id3 = UUID.fromString("00000000-0000-0000-0000-000000000003");
        UUID id4 = UUID.fromString("00000000-0000-0000-0000-000000000004");

        // Challenge A (id4): startedAt 12:00, completedAt 12:30 -> max is 12:00 (startedAt takes priority in resolveAttemptTime)
        AttemptEntity aA1 = AttemptEntity.builder().id(UUID.randomUUID()).challengeId(id4).startedAt(t1).build();
        AttemptEntity aA2 = AttemptEntity.builder().id(UUID.randomUUID()).challengeId(id4).completedAt(t1.plusMinutes(30)).build();
        CandidateChallenge cA = candidateWithAttempts(id4, "A", ChallengeType.THEORETICAL, List.of(aA1, aA2));

        // Challenge B (id2): startedAt 13:00 -> max 13:00 (newer than A)
        AttemptEntity aB = AttemptEntity.builder().id(UUID.randomUUID()).challengeId(id2).startedAt(t2).build();
        CandidateChallenge cB = candidateWithAttempts(id2, "B", ChallengeType.THEORETICAL, List.of(aB));

        // Challenge C (id1): startedAt 13:00 -> tie with B, id1 < id2 so C sorts before B
        AttemptEntity aC = AttemptEntity.builder().id(UUID.randomUUID()).challengeId(id1).startedAt(t2).build();
        CandidateChallenge cC = candidateWithAttempts(id1, "C", ChallengeType.THEORETICAL, List.of(aC));

        // Challenge D (id3): no timestamp -> sorts last
        AttemptEntity aD = AttemptEntity.builder().id(UUID.randomUUID()).challengeId(id3).build();
        CandidateChallenge cD = candidateWithAttempts(id3, "D", ChallengeType.THEORETICAL, List.of(aD));

        AttemptHistoryQuery query = new AttemptHistoryQuery(0, 1, null, null, null, null);
        List<CandidateChallenge> sorted = AttemptHistoryPaging.filterAndSort(List.of(cA, cB, cC, cD), query);

        // Expected order: cC (13:00, id1) -> cB (13:00, id2) -> cA (12:00, id4) -> cD (null, id3)
        assertThat(sorted).containsExactly(cC, cB, cA, cD);

        // Concatenating pages 0..3 yields exactly the full global order without duplicates or missing items
        List<CandidateChallenge> concatenated = new ArrayList<>();
        for (int p = 0; p < 4; p++) {
            concatenated.addAll(AttemptHistoryPaging.slice(sorted, p, 1, null).items());
        }
        assertThat(concatenated).containsExactlyElementsOf(sorted);
    }

    @Test
    @DisplayName("Search semantics: diacritic and case insensitivity on Algoritmos básicos and blank search")
    void searchSemanticsDiacriticAndCaseInsensitive() {
        UUID id = UUID.randomUUID();
        CandidateChallenge candidate = candidate(
                id, "Algoritmos básicos de ordenamiento", ChallengeType.THEORETICAL,
                AttemptHistoryChallengeState.PASSED, LocalDateTime.now());
        List<CandidateChallenge> list = List.of(candidate);

        // "Algoritmo", "algorítmo", "ALGORITMO", "algoritmo" all match
        for (String search : List.of("Algoritmo", "algorítmo", "ALGORITMO", "algoritmo")) {
            AttemptHistoryQuery q = new AttemptHistoryQuery(0, 10, search, null, null, null);
            assertThat(AttemptHistoryPaging.filterAndSort(list, q)).containsExactly(candidate);
        }

        // "basicos" matches "básicos"
        AttemptHistoryQuery qBasicos = new AttemptHistoryQuery(0, 10, "basicos", null, null, null);
        assertThat(AttemptHistoryPaging.filterAndSort(list, qBasicos)).containsExactly(candidate);

        // blank / whitespace search does not filter
        for (String blank : List.of("", "   ", "\t")) {
            AttemptHistoryQuery qBlank = new AttemptHistoryQuery(0, 10, blank, null, null, null);
            assertThat(AttemptHistoryPaging.filterAndSort(list, qBlank)).containsExactly(candidate);
        }
    }

    private static CandidateChallenge candidateWithAttempts(
            UUID id, String title, ChallengeType type, List<AttemptEntity> attempts) {
        ChallengeEntity challenge = ChallengeEntity.builder().id(id).type(type).build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().challengeId(id).title(title).build();
        ChallengeGrade grade = grade(id, false, null, ChallengeProgressStatus.COMPLETED);
        LocalDateTime activityKey = AttemptHistoryPaging.resolveActivityKey(attempts);
        return new CandidateChallenge(id, grade, challenge, version, attempts, AttemptHistoryChallengeState.PASSED, activityKey);
    }

    private static ChallengeGrade grade(
            UUID challengeId, boolean pendingCorrection, AcademicResultStatus verdict, ChallengeProgressStatus status) {
        return new ChallengeGrade(
                challengeId, true, BigDecimal.valueOf(80), BigDecimal.valueOf(80),
                UUID.randomUUID(), verdict, status, 1, 2, pendingCorrection, false, 100);
    }

    private static CandidateChallenge candidate(
            UUID id, String title, ChallengeType type, AttemptHistoryChallengeState state, LocalDateTime activityKey) {
        ChallengeEntity challenge = ChallengeEntity.builder().id(id).type(type).build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().challengeId(id).title(title).build();
        ChallengeGrade grade = grade(id, false, null, ChallengeProgressStatus.COMPLETED);
        AttemptEntity attempt = AttemptEntity.builder().id(UUID.randomUUID()).challengeId(id).startedAt(activityKey).build();
        return new CandidateChallenge(id, grade, challenge, version, List.of(attempt), state, activityKey);
    }
}
