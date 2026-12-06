package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStatusResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeAttemptPageResponse;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/** Query selection, paging and legacy closure-reason adaptation for professor review. */
@ExtendWith(MockitoExtension.class)
class ChallengeAttemptQueriesTest {
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final CurrentUser CALLER = new CurrentUser(UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION);
    private static final Pageable PAGE = PageRequest.of(0, 20);

    @Mock
    private ChallengeAccess challengeAccess;
    @Mock
    private AttemptRepository attempts;
    private ChallengeAttemptQueries queries;

    @BeforeEach
    void setUp() {
        queries = new ChallengeAttemptQueries(challengeAccess, attempts);
    }

    private static Page<AttemptEntity> page(AttemptEntity... rows) {
        return new PageImpl<>(List.of(rows), PAGE, rows.length);
    }

    @Test
    void pageCarriesItsIndexSizeAndTotals() {
        Pageable second = PageRequest.of(1, 2);
        AttemptEntity third = attempt(AttemptStatus.COMPLETED, null, 3);
        AttemptEntity fourth = attempt(AttemptStatus.COMPLETED, null, 2);
        when(attempts.findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(
                CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, second))
                .thenReturn(new PageImpl<>(List.of(third, fourth), second, 5));

        ChallengeAttemptPageResponse response = queries.listByChallenge(CHALLENGE_ID, null, second, CALLER);

        assertThat(response.page()).isEqualTo(1);
        assertThat(response.size()).isEqualTo(2);
        assertThat(response.totalElements()).isEqualTo(5);
        assertThat(response.totalPages()).isEqualTo(3);
        assertThat(response.content()).extracting(AttemptStatusResponse::attemptId)
                .containsExactly(third.getId(), fourth.getId());
    }

    @Test
    void emptyChallengeAnswersAnEmptyPageWithZeroTotals() {
        when(attempts.findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(
                CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, PAGE)).thenReturn(page());

        ChallengeAttemptPageResponse response = queries.listByChallenge(CHALLENGE_ID, null, PAGE, CALLER);

        assertThat(response.content()).isEmpty();
        assertThat(response.totalElements()).isZero();
        assertThat(response.totalPages()).isZero();
        assertThat(response.page()).isZero();
        assertThat(response.size()).isEqualTo(20);
    }

    @Test
    void pageBeyondTheLastKeepsTheTotalsAndAnswersNoRows() {
        Pageable far = PageRequest.of(9, 20);
        when(attempts.findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(
                CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, far))
                .thenReturn(new PageImpl<>(List.of(), far, 3));

        ChallengeAttemptPageResponse response = queries.listByChallenge(CHALLENGE_ID, null, far, CALLER);

        assertThat(response.content()).isEmpty();
        assertThat(response.page()).isEqualTo(9);
        assertThat(response.totalElements()).isEqualTo(3);
        assertThat(response.totalPages()).isEqualTo(1);
    }

    @Test
    void statusFilterPassesThePageToItsOwnQuery() {
        Pageable small = PageRequest.of(0, 1);
        AttemptEntity started = attempt(AttemptStatus.STARTED, null, 4);
        when(attempts.findByChallengeIdAndOrganizationIdAndStatusOrderByStartedAtDescIdDesc(
                CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, AttemptStatus.STARTED, small))
                .thenReturn(new PageImpl<>(List.of(started), small, 2));

        ChallengeAttemptPageResponse response = queries.listByChallenge(
                CHALLENGE_ID, AttemptStatus.STARTED, small, CALLER);

        assertThat(response.content()).singleElement().extracting(AttemptStatusResponse::status)
                .isEqualTo(AttemptStatus.STARTED);
        assertThat(response.totalPages()).isEqualTo(2);
    }

    @Test
    void deniedAccessNeverReadsAnyPage() {
        doThrow(new ChallengeNotFoundException(CHALLENGE_ID)).when(challengeAccess).readable(CHALLENGE_ID, CALLER);

        assertThatThrownBy(() -> queries.listByChallenge(CHALLENGE_ID, null, PAGE, CALLER))
                .isInstanceOf(ChallengeNotFoundException.class);
        verifyNoInteractions(attempts);
    }

    @Test
    void readsOnlyTheCallerOrganization() {
        UUID other = UUID.randomUUID();
        CurrentUser foreign = new CurrentUser(UUID.randomUUID(), false, other);
        when(attempts.findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(CHALLENGE_ID, other, PAGE))
                .thenReturn(page());

        queries.listByChallenge(CHALLENGE_ID, null, PAGE, foreign);

        verify(attempts).findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(CHALLENGE_ID, other, PAGE);
        verify(attempts, never()).findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(
                CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, PAGE);
    }

    @Test
    void unfilteredListingMapsEveryObservableFieldWithoutChangingRepositoryOrder() {
        AttemptEntity newest = attempt(AttemptStatus.COMPLETED, ClosureReason.EXPIRED.name(), 2);
        AttemptEntity oldest = attempt(AttemptStatus.STARTED, null, 1);
        when(attempts.findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, PAGE)).thenReturn(page(newest, oldest));

        List<AttemptStatusResponse> response = queries.listByChallenge(CHALLENGE_ID, null, PAGE, CALLER).content();

        assertThat(response).extracting(AttemptStatusResponse::attemptId)
                .containsExactly(newest.getId(), oldest.getId());
        assertThat(response.getFirst()).isEqualTo(new AttemptStatusResponse(newest.getId(), newest.getStatus(),
                ClosureReason.EXPIRED, newest.getStartedAt(), newest.getSubmittedAt(), newest.getCompletedAt()));
        assertThat(response.get(1).closureReason()).isNull();
        verify(attempts).findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, PAGE);
    }

    @Test
    void filteredListingUsesStatusQueryAndToleratesUnknownHistoricalClosureReason() {
        AttemptEntity legacy = attempt(AttemptStatus.COMPLETED, "OLD_REASON", 1);
        when(attempts.findByChallengeIdAndOrganizationIdAndStatusOrderByStartedAtDescIdDesc(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, AttemptStatus.COMPLETED, PAGE))
                .thenReturn(page(legacy));

        List<AttemptStatusResponse> response = queries.listByChallenge(CHALLENGE_ID, AttemptStatus.COMPLETED, PAGE, CALLER).content();

        assertThat(response).singleElement().satisfies(item -> {
            assertThat(item.attemptId()).isEqualTo(legacy.getId());
            assertThat(item.status()).isEqualTo(AttemptStatus.COMPLETED);
            assertThat(item.closureReason()).isNull();
        });
        verify(attempts).findByChallengeIdAndOrganizationIdAndStatusOrderByStartedAtDescIdDesc(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, AttemptStatus.COMPLETED, PAGE);
    }

    @Test
    void allowsListingWhenAdminCallerQueriesAnyChallenge() {
        CurrentUser admin = new CurrentUser(UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);
        AttemptEntity attempt = attempt(AttemptStatus.STARTED, null, 1);
        when(attempts.findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, PAGE)).thenReturn(page(attempt));

        List<AttemptStatusResponse> response = queries.listByChallenge(CHALLENGE_ID, null, PAGE, admin).content();

        assertThat(response).singleElement().satisfies(item -> {
            assertThat(item.attemptId()).isEqualTo(attempt.getId());
            assertThat(item.status()).isEqualTo(AttemptStatus.STARTED);
            assertThat(item.startedAt()).isEqualTo(attempt.getStartedAt());
            assertThat(item.submittedAt()).isEqualTo(attempt.getSubmittedAt());
            assertThat(item.completedAt()).isEqualTo(attempt.getCompletedAt());
        });
        verify(challengeAccess).readable(CHALLENGE_ID, admin);
    }

    @Test
    void mapsAttemptWithNullTimestampsGracefully() {
        AttemptEntity unsubmitted = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(CHALLENGE_ID)
                .status(AttemptStatus.PROVISIONING)
                .startedAt(null)
                .submittedAt(null)
                .completedAt(null)
                .closureReason(null)
                .build();
        when(attempts.findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION, PAGE)).thenReturn(page(unsubmitted));

        List<AttemptStatusResponse> response = queries.listByChallenge(CHALLENGE_ID, null, PAGE, CALLER).content();

        assertThat(response).singleElement().satisfies(item -> {
            assertThat(item.attemptId()).isEqualTo(unsubmitted.getId());
            assertThat(item.status()).isEqualTo(AttemptStatus.PROVISIONING);
            assertThat(item.startedAt()).isNull();
            assertThat(item.submittedAt()).isNull();
            assertThat(item.completedAt()).isNull();
            assertThat(item.closureReason()).isNull();
        });
    }

    private static AttemptEntity attempt(AttemptStatus status, String reason, int hour) {
        LocalDateTime started = LocalDateTime.of(2030, 1, 1, hour, 0);
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID()).challengeId(CHALLENGE_ID).status(status)
                .closureReason(reason).startedAt(started).submittedAt(started.plusMinutes(5))
                .completedAt(started.plusMinutes(6)).build();
    }
}
