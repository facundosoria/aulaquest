package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.challenges.repositories.ChallengeClosureJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeClientPort;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeSummary;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

/**
 * Unit tests for {@link ChallengeResolutionValidator}.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class ChallengeResolutionValidatorTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();

    @Mock
    private ChallengeClientPort challengeClientPort;

    @Mock
    private ChallengeClosureJpaRepository closureRepository;

    private ChallengeResolutionValidator validator;

    @BeforeEach
    void setUp() {
        validator = new ChallengeResolutionValidator(challengeClientPort, closureRepository);
    }

    @Test
    @DisplayName("Throws 422 validation-failed when challenge_id is null")
    void throws422ValidationFailedWhenChallengeIdIsNull() {
        assertThatThrownBy(() -> validator.validateResolutionPublication(null, COHORT_ID, USER_ID, TestOrganizations.ORGANIZATION_ID, CommunityRole.STUDENT))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    final CommunityException ce = (CommunityException) ex;
                    org.assertj.core.api.Assertions.assertThat(ce.getStatus())
                            .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
                    org.assertj.core.api.Assertions.assertThat(ce.getType())
                            .isEqualTo(ErrorTypes.VALIDATION_FAILED);
                });
        verifyNoInteractions(challengeClientPort, closureRepository);
    }


    @Test
    @DisplayName("Rejects a request without organization_id as not found")
    void rejectsRequestWithoutOrganization() {
        assertThatThrownBy(() -> validator.validateResolutionPublication(
                CHALLENGE_ID, COHORT_ID, USER_ID, null, CommunityRole.STUDENT))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    final CommunityException ce = (CommunityException) ex;
                    org.assertj.core.api.Assertions.assertThat(ce.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                });
        verifyNoInteractions(challengeClientPort, closureRepository);
    }

    @Test
    @DisplayName("Throws 422 challenge-not-found when catalog returns 404 (empty)")
    void throws422ChallengeNotFoundWhenCatalogReturnsEmpty() {
        when(challengeClientPort.findChallengeById(CHALLENGE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> validator.validateResolutionPublication(CHALLENGE_ID, COHORT_ID, USER_ID, TestOrganizations.ORGANIZATION_ID, CommunityRole.STUDENT))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    final CommunityException ce = (CommunityException) ex;
                    org.assertj.core.api.Assertions.assertThat(ce.getStatus())
                            .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
                    org.assertj.core.api.Assertions.assertThat(ce.getType())
                            .isEqualTo(ErrorTypes.CHALLENGE_NOT_FOUND);
                });
        verifyNoInteractions(closureRepository);
    }

    @ParameterizedTest
    @EnumSource(value = ChallengeStatus.class, names = {"DRAFT", "ARCHIVED"})
    @DisplayName("Throws 422 challenge-not-published when status is not PUBLISHED")
    void throws422ChallengeNotPublishedWhenStatusIsNotPublished(final ChallengeStatus status) {
        final ChallengeSummary summary = new ChallengeSummary(CHALLENGE_ID, status, 1, "PRACTICAL");
        when(challengeClientPort.findChallengeById(CHALLENGE_ID)).thenReturn(Optional.of(summary));

        assertThatThrownBy(() -> validator.validateResolutionPublication(CHALLENGE_ID, COHORT_ID, USER_ID, TestOrganizations.ORGANIZATION_ID, CommunityRole.PROFESSOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    final CommunityException ce = (CommunityException) ex;
                    org.assertj.core.api.Assertions.assertThat(ce.getStatus())
                            .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
                    org.assertj.core.api.Assertions.assertThat(ce.getType())
                            .isEqualTo(ErrorTypes.CHALLENGE_NOT_PUBLISHED);
                });
        verifyNoInteractions(closureRepository);
    }

    @ParameterizedTest
    @EnumSource(value = CommunityRole.class, names = {"ADMIN", "GESTOR", "PROFESSOR", "PROFESSOR_READ_ONLY"})
    @DisplayName("Staff and teachers can always publish for PUBLISHED challenges")
    void staffAndTeachersCanAlwaysPublish(final CommunityRole role) {
        final ChallengeSummary summary = new ChallengeSummary(CHALLENGE_ID, ChallengeStatus.PUBLISHED,
                1, "PRACTICAL");
        when(challengeClientPort.findChallengeById(CHALLENGE_ID)).thenReturn(Optional.of(summary));

        assertThatCode(() -> validator.validateResolutionPublication(CHALLENGE_ID, COHORT_ID, USER_ID, TestOrganizations.ORGANIZATION_ID, role))
                .doesNotThrowAnyException();
        verifyNoInteractions(closureRepository);
    }

    @Test
    @DisplayName("Student with a CHALLENGE_COMPLETED closure can publish; only that event type counts (D18)")
    void studentWithCompletedClosureCanPublish() {
        final ChallengeSummary summary = new ChallengeSummary(CHALLENGE_ID, ChallengeStatus.PUBLISHED,
                1, "PRACTICAL");
        when(challengeClientPort.findChallengeById(CHALLENGE_ID)).thenReturn(Optional.of(summary));
        when(closureRepository.existsByUserIdAndChallengeIdAndCohortIdAndOrganizationIdAndSourceEventTypeIn(
                eq(USER_ID), eq(CHALLENGE_ID), eq(COHORT_ID), eq(TestOrganizations.ORGANIZATION_ID), any()))
                .thenReturn(true);

        assertThatCode(() -> validator.validateResolutionPublication(CHALLENGE_ID, COHORT_ID, USER_ID, TestOrganizations.ORGANIZATION_ID, CommunityRole.STUDENT))
                .doesNotThrowAnyException();
        verify(closureRepository).existsByUserIdAndChallengeIdAndCohortIdAndOrganizationIdAndSourceEventTypeIn(
                USER_ID, CHALLENGE_ID, COHORT_ID, TestOrganizations.ORGANIZATION_ID, List.of("CHALLENGE_COMPLETED"));
    }

    @Test
    @DisplayName("Student closure lookup stays within the caller organization")
    void studentWithCompletedClosureInOrganizationCanPublish() {
        final UUID organizationId = UUID.randomUUID();
        final ChallengeSummary summary = new ChallengeSummary(CHALLENGE_ID, ChallengeStatus.PUBLISHED,
                1, "PRACTICAL");
        when(challengeClientPort.findChallengeById(CHALLENGE_ID)).thenReturn(Optional.of(summary));
        when(closureRepository.existsByUserIdAndChallengeIdAndCohortIdAndOrganizationIdAndSourceEventTypeIn(
                eq(USER_ID), eq(CHALLENGE_ID), eq(COHORT_ID), eq(organizationId), any()))
                .thenReturn(true);

        assertThatCode(() -> validator.validateResolutionPublication(
                CHALLENGE_ID, COHORT_ID, USER_ID, organizationId, CommunityRole.STUDENT))
                .doesNotThrowAnyException();
        verify(closureRepository).existsByUserIdAndChallengeIdAndCohortIdAndOrganizationIdAndSourceEventTypeIn(
                USER_ID, CHALLENGE_ID, COHORT_ID, organizationId, List.of("CHALLENGE_COMPLETED"));
    }

    @ParameterizedTest
    @EnumSource(value = CommunityRole.class, names = {"STUDENT", "STUDENT_MODERATOR"})
    @DisplayName("Student without a completed attempt throws 403 resolution-not-allowed-yet")
    void studentWithoutCompletedClosureThrows403(final CommunityRole role) {
        final ChallengeSummary summary = new ChallengeSummary(CHALLENGE_ID, ChallengeStatus.PUBLISHED,
                1, "PRACTICAL");
        when(challengeClientPort.findChallengeById(CHALLENGE_ID)).thenReturn(Optional.of(summary));
        when(closureRepository.existsByUserIdAndChallengeIdAndCohortIdAndOrganizationIdAndSourceEventTypeIn(
                eq(USER_ID), eq(CHALLENGE_ID), eq(COHORT_ID), eq(TestOrganizations.ORGANIZATION_ID), any()))
                .thenReturn(false);

        assertThatThrownBy(() -> validator.validateResolutionPublication(CHALLENGE_ID, COHORT_ID, USER_ID,
                TestOrganizations.ORGANIZATION_ID, role))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    final CommunityException ce = (CommunityException) ex;
                    org.assertj.core.api.Assertions.assertThat(ce.getStatus())
                            .isEqualTo(HttpStatus.FORBIDDEN);
                    org.assertj.core.api.Assertions.assertThat(ce.getType())
                            .isEqualTo(ErrorTypes.RESOLUTION_NOT_ALLOWED_YET);
                });
    }

    @Test
    @DisplayName("Propagates 503 service-unavailable when catalog service fails")
    void propagates503WhenCatalogFails() {
        when(challengeClientPort.findChallengeById(CHALLENGE_ID))
                .thenThrow(CommunityException.serviceUnavailable("Service down", 30));

        assertThatThrownBy(() -> validator.validateResolutionPublication(CHALLENGE_ID, COHORT_ID, USER_ID, TestOrganizations.ORGANIZATION_ID, CommunityRole.STUDENT))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    final CommunityException ce = (CommunityException) ex;
                    org.assertj.core.api.Assertions.assertThat(ce.getStatus())
                            .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    org.assertj.core.api.Assertions.assertThat(ce.getRetryAfterSeconds()).isEqualTo(30);
                });
    }
}
