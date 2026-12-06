package ar.edu.utn.frc.tup.p4.progress.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.StudentAttemptPageResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Verifies own-history query assembly, sanitization, sorting, and metadata enrichment. */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class OwnAttemptQueriesTest {

    @Mock private AttemptRepository attemptRepository;
    @Mock private ChallengeRepository challengeRepository;
    @Mock private ChallengeVersionRepository challengeVersionRepository;
    @Mock private ProgressQueries progressQueries;

    @Captor private ArgumentCaptor<Pageable> pageableCaptor;
    @Captor private ArgumentCaptor<Predicate<AttemptEntity>> practicalPredicateCaptor;

    private OwnAttemptQueries queries;

    private final UUID requesterId = UUID.randomUUID();
    private final UUID studentId = requesterId;
    private final List<String> roles = List.of("ROLE_STUDENT");

    @BeforeEach
    void setUp() {
        queries = new OwnAttemptQueries(
                attemptRepository,
                challengeRepository,
                challengeVersionRepository,
                progressQueries);
    }

    @Test
    @DisplayName("Null search parameter defaults to empty string without raising NullPointerException")
    void nullSearchDefaultsToEmptyAndDoesNotThrowNpe() {
        when(attemptRepository.findOwnHistory(eq(studentId), any(), eq(AttemptStatus.COMPLETED),
                eq(ChallengeType.PRACTICAL), eq(""), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        StudentAttemptPageResponse response = queries.getOwnAttempts(
                requesterId, roles, TestOrganizations.TEST_ORGANIZATION, AttemptStatus.COMPLETED, ChallengeType.PRACTICAL,
                null, PageRequest.of(0, 10));

        assertThat(response).isNotNull();
        assertThat(response.content()).isEmpty();
        verify(attemptRepository).findOwnHistory(eq(studentId), any(), eq(AttemptStatus.COMPLETED),
                eq(ChallengeType.PRACTICAL), eq(""), any(Pageable.class));
    }

    @Test
    @DisplayName("Search term is trimmed, lowercased, and escapes SQL LIKE special characters")
    void sanitizesSearchSqlWildcardsAndTrims() {
        when(attemptRepository.findOwnHistory(eq(studentId), any(), eq(null), eq(null),
                eq("prog!%!_100!!test"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        queries.getOwnAttempts(requesterId, roles, TestOrganizations.TEST_ORGANIZATION, null, null, "  Prog%_100!Test  ", PageRequest.of(0, 5));

        verify(attemptRepository).findOwnHistory(eq(studentId), any(), eq(null), eq(null),
                eq("prog!%!_100!!test"), any(Pageable.class));
    }

    @Test
    @DisplayName("Enforces deterministic ordering by createdAt and id descending regardless of input sort")
    void enforcesDeterministicSorting() {
        when(attemptRepository.findOwnHistory(eq(studentId), any(), any(), any(), any(), pageableCaptor.capture()))
                .thenReturn(new PageImpl<>(List.of()));

        queries.getOwnAttempts(requesterId, roles, TestOrganizations.TEST_ORGANIZATION, null, null, "",
                PageRequest.of(2, 15, Sort.by("arbitraryField").ascending()));

        Pageable captured = pageableCaptor.getValue();
        assertThat(captured.getPageNumber()).isEqualTo(2);
        assertThat(captured.getPageSize()).isEqualTo(15);
        assertThat(captured.getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "createdAt", "id"));
    }

    @Test
    @DisplayName("Enriches attempts with pinned version titles, challenge types, and progress details")
    void mapsPagingAndVersionTitlesAndChallengeTypes() {
        UUID challenge1Id = UUID.randomUUID();
        UUID challenge2Id = UUID.randomUUID();
        UUID version1Id = UUID.randomUUID();
        UUID version2Id = UUID.randomUUID();
        UUID attempt1Id = UUID.randomUUID();
        UUID attempt2Id = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        AttemptEntity attempt1 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attempt1Id)
                .challengeId(challenge1Id)
                .challengeVersionId(version1Id)
                .courseId(courseId)
                .status(AttemptStatus.COMPLETED)
                .build();
        AttemptEntity attempt2 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attempt2Id)
                .challengeId(challenge2Id)
                .challengeVersionId(version2Id)
                .courseId(courseId)
                .status(AttemptStatus.STARTED)
                .build();

        ChallengeEntity challenge1 = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challenge1Id).type(ChallengeType.PRACTICAL).build();
        ChallengeEntity challenge2 = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challenge2Id).type(ChallengeType.THEORETICAL).build();

        ChallengeVersionEntity version1 = ChallengeVersionEntity.builder().id(version1Id).title("Practical Lab").build();
        ChallengeVersionEntity version2 = ChallengeVersionEntity.builder().id(version2Id).title("Theory Quiz").build();

        AttemptDetailResponse detail1 = new AttemptDetailResponse(
                attempt1Id, 1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, null, null, null, 25L,
                null, null, null, null, null, false, null, null, null, null, null, null, null, null);
        AttemptDetailResponse detail2 = new AttemptDetailResponse(
                attempt2Id, 2, ChallengeCategory.NORMAL, AttemptStatus.STARTED, null, null, null, null,
                null, null, null, null, null, false, null, null, null, null, null, null, null, null);

        when(attemptRepository.findOwnHistory(eq(studentId), any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(attempt1, attempt2), PageRequest.of(0, 10), 2));
        when(challengeRepository.findAllById(List.of(challenge1Id, challenge2Id)))
                .thenReturn(List.of(challenge1, challenge2));
        when(challengeVersionRepository.findAllById(List.of(version1Id, version2Id)))
                .thenReturn(List.of(version1, version2));
        when(progressQueries.historyDetails(eq(List.of(attempt1, attempt2)), eq(roles), practicalPredicateCaptor.capture()))
                .thenReturn(List.of(detail1, detail2));

        StudentAttemptPageResponse response = queries.getOwnAttempts(
                requesterId, roles, TestOrganizations.TEST_ORGANIZATION, null, null, "", PageRequest.of(0, 10));

        assertThat(response.totalElements()).isEqualTo(2);
        assertThat(response.totalPages()).isEqualTo(1);
        assertThat(response.content()).hasSize(2);

        var first = response.content().get(0);
        assertThat(first.challengeId()).isEqualTo(challenge1Id);
        assertThat(first.courseId()).isEqualTo(courseId);
        assertThat(first.title()).isEqualTo("Practical Lab");
        assertThat(first.type()).isEqualTo(ChallengeType.PRACTICAL);
        assertThat(first.detail()).isEqualTo(detail1);

        var second = response.content().get(1);
        assertThat(second.challengeId()).isEqualTo(challenge2Id);
        assertThat(second.title()).isEqualTo("Theory Quiz");
        assertThat(second.type()).isEqualTo(ChallengeType.THEORETICAL);
        assertThat(second.detail()).isEqualTo(detail2);

        Predicate<AttemptEntity> predicate = practicalPredicateCaptor.getValue();
        assertThat(predicate.test(attempt1)).isTrue();
        assertThat(predicate.test(attempt2)).isFalse();
    }

    @Test
    @DisplayName("Handles attempts with missing versions or unknown challenges gracefully")
    void handlesNullOrMissingVersionAndChallengeGracefully() {
        UUID unknownChallengeId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        AttemptEntity orphanAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(unknownChallengeId)
                .challengeVersionId(null)
                .courseId(null)
                .build();

        when(attemptRepository.findOwnHistory(eq(studentId), any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(orphanAttempt)));
        when(challengeRepository.findAllById(List.of(unknownChallengeId))).thenReturn(List.of());
        when(challengeVersionRepository.findAllById(List.of())).thenReturn(List.of());
        when(progressQueries.historyDetails(eq(List.of(orphanAttempt)), eq(roles), practicalPredicateCaptor.capture()))
                .thenReturn(List.of());

        StudentAttemptPageResponse response = queries.getOwnAttempts(
                requesterId, roles, TestOrganizations.TEST_ORGANIZATION, null, null, "", PageRequest.of(0, 5));

        assertThat(response.content()).hasSize(1);
        var item = response.content().get(0);
        assertThat(item.title()).isNull();
        assertThat(item.type()).isNull();
        assertThat(item.detail()).isNull();

        Predicate<AttemptEntity> predicate = practicalPredicateCaptor.getValue();
        assertThat(predicate.test(orphanAttempt)).isFalse();
    }

    @Test
    @DisplayName("Returns empty response without querying challenges or versions when no attempts exist")
    void returnsEmptyPageWhenRepositoryReturnsEmpty() {
        when(attemptRepository.findOwnHistory(eq(studentId), any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 10), 0));
        when(challengeRepository.findAllById(List.of())).thenReturn(List.of());
        when(challengeVersionRepository.findAllById(List.of())).thenReturn(List.of());
        when(progressQueries.historyDetails(eq(List.of()), eq(roles), any()))
                .thenReturn(List.of());

        StudentAttemptPageResponse response = queries.getOwnAttempts(
                requesterId, roles, TestOrganizations.TEST_ORGANIZATION, null, null, "", PageRequest.of(0, 10));

        assertThat(response.content()).isEmpty();
        assertThat(response.totalElements()).isZero();
        assertThat(response.totalPages()).isZero();
    }
}
