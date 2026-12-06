package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeValidationException;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestCandidate;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RetestCandidateQueryTest {

    private static final Instant T0 = Instant.parse("2026-10-30T12:00:00Z");

    private static RetestCandidate candidate(String attempt, String student, Instant at, boolean outdated) {
        return new RetestCandidate(attempt, student, 1, at, RetestGradingKind.ENGINE, "cohort-1", "c".repeat(40),
                "a".repeat(40), new BigDecimal("70.00"), 1, outdated, true, null, false);
    }

    private static List<RetestCandidate> many(int count) {
        List<RetestCandidate> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(candidate("attempt-%02d".formatted(i), "student-%02d".formatted(i % 3), T0.plusSeconds(i),
                    i % 2 == 0));
        }
        return list;
    }

    @Test
    void asksForNothingByDefaultSoTheListStaysTheWholeOneInItsOrder() {
        RetestCandidateQuery query = RetestCandidateQuery.of(null, null, null, null, null);

        assertThat(query.restricts()).isFalse();
        assertThat(query.paged()).isFalse();
    }

    @Test
    void pagesWithTheTotalsAndKeepsTheNaturalOrder() {
        List<RetestCandidate> all = many(25);

        RetestCandidatePage second = RetestCandidateQuery.of(1, 10, null, null, null).pageOf(all);

        assertThat(second.page()).isEqualTo(1);
        assertThat(second.size()).isEqualTo(10);
        assertThat(second.totalElements()).isEqualTo(25);
        assertThat(second.totalPages()).isEqualTo(3);
        assertThat(second.content()).containsExactlyElementsOf(all.subList(10, 20));
        assertThat(RetestCandidateQuery.of(2, 10, null, null, null).pageOf(all).content()).hasSize(5);
    }

    @Test
    void aPageBeyondTheEndIsEmptyButKeepsTheTotals() {
        RetestCandidatePage page = RetestCandidateQuery.of(9, 10, null, null, null).pageOf(many(25));

        assertThat(page.content()).isEmpty();
        assertThat(page.totalElements()).isEqualTo(25);
        assertThat(page.totalPages()).isEqualTo(3);
    }

    @Test
    void onlyThePageOrOnlyTheSizeFillsTheOtherWithItsDefault() {
        assertThat(RetestCandidateQuery.of(null, 5, null, null, null).page()).isZero();
        assertThat(RetestCandidateQuery.of(2, null, null, null, null).size())
                .isEqualTo(RetestCandidateQuery.DEFAULT_SIZE);
    }

    @Test
    void filtersByOutdatedAndTheTotalsCountOnlyWhatMatches() {
        RetestCandidatePage page = RetestCandidateQuery.of(0, 100, null, true, null).pageOf(many(10));

        assertThat(page.totalElements()).isEqualTo(5);
        assertThat(page.content()).allMatch(RetestCandidate::outdated);
        assertThat(RetestCandidateQuery.of(0, 100, null, false, null).pageOf(many(10)).content())
                .noneMatch(RetestCandidate::outdated);
    }

    @Test
    void searchesTheStudentAndTheAttemptIgnoringCaseAndSurroundingSpaces() {
        List<RetestCandidate> all = List.of(candidate("a-1", "Student-Alpha", T0, true),
                candidate("ZZ-9", "student-beta", T0, true), candidate("a-3", null, T0, true));

        assertThat(RetestCandidateQuery.of(null, null, null, null, "  ALPHA ").pageOf(all).content())
                .extracting(RetestCandidate::attemptId).containsExactly("a-1");
        assertThat(RetestCandidateQuery.of(null, null, null, null, "zz-9").pageOf(all).content())
                .extracting(RetestCandidate::attemptId).containsExactly("ZZ-9");
        assertThat(RetestCandidateQuery.of(null, null, null, null, "   ").restricts()).isFalse();
    }

    @Test
    void ordersBySubmissionOrStudentWithTheRowsWithoutAValueLastAndAStableTie() {
        List<RetestCandidate> all = List.of(candidate("a-2", "s-2", T0.plusSeconds(5), true),
                candidate("a-1", "s-1", T0, true), candidate("a-0", null, null, true),
                candidate("a-3", "s-1", T0, true));

        assertThat(ids(RetestCandidateQuery.of(null, null, "submitted_at_asc", null, null), all))
                .containsExactly("a-1", "a-3", "a-2", "a-0");
        assertThat(ids(RetestCandidateQuery.of(null, null, "submitted_at_desc", null, null), all))
                .containsExactly("a-2", "a-1", "a-3", "a-0");
        assertThat(ids(RetestCandidateQuery.of(null, null, "student_id_asc", null, null), all))
                .containsExactly("a-1", "a-3", "a-2", "a-0");
        assertThat(ids(RetestCandidateQuery.of(null, null, "student_id_desc", null, null), all))
                .containsExactly("a-2", "a-1", "a-3", "a-0");
    }

    @Test
    void anOrderedPageNeverRepeatsNorSkipsARow() {
        List<RetestCandidate> all = many(25);
        List<String> seen = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            seen.addAll(ids(RetestCandidateQuery.of(page, 10, "student_id_desc", null, null), all));
        }

        assertThat(seen).hasSize(25).doesNotHaveDuplicates();
    }

    @Test
    void rejectsEveryInvalidParameterTogether() {
        assertThatThrownBy(() -> RetestCandidateQuery.of(-1, 0, "bogus", null, "x".repeat(101)))
                .isInstanceOfSatisfying(RegradeValidationException.class, exception ->
                        assertThat(exception.issues()).extracting(issue -> issue.field())
                                .containsExactlyInAnyOrder("page", "size", "sort", "search"));
        assertThatThrownBy(() -> RetestCandidateQuery.of(0, RetestCandidateQuery.MAX_SIZE + 1, null, null, null))
                .isInstanceOf(RegradeValidationException.class);
    }

    private static List<String> ids(RetestCandidateQuery query, List<RetestCandidate> all) {
        return query.pageOf(all).content().stream().map(RetestCandidate::attemptId).toList();
    }
}
