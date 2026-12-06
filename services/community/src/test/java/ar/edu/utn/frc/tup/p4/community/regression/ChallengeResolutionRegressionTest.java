package ar.edu.utn.frc.tup.p4.community.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseService;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostVisibilityService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Regression test for the HTTP contract of challenge resolution errors and D18 visibility
 * invariants across cohort release and archival states.
 */
class ChallengeResolutionRegressionTest {

    @Test
    @DisplayName("ChallengeException factories use RFC 9457 HTTP statuses required by HU-C7.1-T2")
    void exceptionStatusContractsRegression() {
        final CommunityException notFound = CommunityException.challengeNotFound("not found");
        assertThat(notFound.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(notFound.getType()).isEqualTo(ErrorTypes.CHALLENGE_NOT_FOUND);

        final CommunityException notPublished = CommunityException.challengeNotPublished("not published");
        assertThat(notPublished.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(notPublished.getType()).isEqualTo(ErrorTypes.CHALLENGE_NOT_PUBLISHED);

        final CommunityException notAllowedYet = CommunityException.resolutionNotAllowedYet("not allowed yet");
        assertThat(notAllowedYet.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(notAllowedYet.getType()).isEqualTo(ErrorTypes.RESOLUTION_NOT_ALLOWED_YET);
    }

    @Test
    @DisplayName("D18 Regression: Liberacion y archivado son independientes por cohorte y desafio")
    void releaseAndArchivalVisibilityAreScopedPerCohortAndChallenge() {
        final ChallengeReleaseService releaseService = mock(ChallengeReleaseService.class);
        final CohortCommunityJpaRepository cohortRepository = mock(CohortCommunityJpaRepository.class);
        final PostVisibilityService visibilityService = new PostVisibilityService(releaseService, cohortRepository);

        final UUID cohortA = UUID.randomUUID();
        final UUID cohortB = UUID.randomUUID();
        final UUID challenge1 = UUID.randomUUID();
        final UUID challenge2 = UUID.randomUUID();
        final UUID authorId = UUID.randomUUID();
        final UUID viewerId = UUID.randomUUID();

        final PostEntity resCohortAChallenge1 = PostTestFactory.create(
                UUID.randomUUID(), cohortA, authorId, "CHALLENGE_RESOLUTION", challenge1, false);
        final PostEntity resCohortAChallenge2 = PostTestFactory.create(
                UUID.randomUUID(), cohortA, authorId, "CHALLENGE_RESOLUTION", challenge2, false);
        final PostEntity resCohortBChallenge1 = PostTestFactory.create(
                UUID.randomUUID(), cohortB, authorId, "CHALLENGE_RESOLUTION", challenge1, false);

        when(cohortRepository.findByCohortId(cohortA)).thenReturn(Optional.of(
                new CohortCommunityEntity(UUID.randomUUID(), cohortA, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort A", "ACTIVE")));
        when(cohortRepository.findByCohortId(cohortB)).thenReturn(Optional.of(
                new CohortCommunityEntity(UUID.randomUUID(), cohortB, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort B", "ACTIVE")));

        // Release only (cohortA, challenge1)
        when(releaseService.isReleased(cohortA, challenge1)).thenReturn(true);
        when(releaseService.isReleased(cohortA, challenge2)).thenReturn(false);
        when(releaseService.isReleased(cohortB, challenge1)).thenReturn(false);

        final UserIdentity student = new UserIdentity(viewerId, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        assertThat(visibilityService.canViewPost(resCohortAChallenge1, student)).isTrue();
        assertThat(visibilityService.canViewPost(resCohortAChallenge2, student)).isFalse();
        assertThat(visibilityService.canViewPost(resCohortBChallenge1, student)).isFalse();

        // Archive cohortB -> all challenges in cohortB unlock, while cohortA challenge2 stays locked
        when(cohortRepository.findByCohortId(cohortB)).thenReturn(Optional.of(
                new CohortCommunityEntity(UUID.randomUUID(), cohortB, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort B", "READ_ONLY")));
        assertThat(visibilityService.canViewPost(resCohortBChallenge1, student)).isTrue();
        assertThat(visibilityService.canViewPost(resCohortAChallenge2, student)).isFalse();
    }
}
