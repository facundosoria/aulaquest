package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.challenges.CourseParametersFixtures;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningTransactions.NextAttemptStake;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.NextAttemptStakesRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.NextAttemptStakesResponse;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

/** Stake prediction for Roadmap: read-only, in request order, with the cohort retry ceiling read up front. */
class NextAttemptStakesQueryTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID STUDENT = UUID.randomUUID();

    private final AttemptOpeningTransactions openings = mock(AttemptOpeningTransactions.class);
    private final CourseParametersProvider parameters = mock(CourseParametersProvider.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private NextAttemptStakesQuery query;

    @BeforeEach
    void setUp() {
        query = new NextAttemptStakesQuery(openings, parameters, transactions);
    }

    private static CourseParameters cohortWithCeiling(int maxRetries) {
        return CourseParametersFixtures.global(maxRetries);
    }

    private static NextAttemptStakesRequest.Challenge challenge(UUID id, Integer allowedRetries) {
        return new NextAttemptStakesRequest.Challenge(id, allowedRetries);
    }

    @Test
    void anUnavailableCoursesServiceFailsBeforeAnyChallengeIsRead() {
        when(parameters.forCourse(COURSE, ORG)).thenReturn(null);

        assertThatThrownBy(() -> query.lookup(ORG, COURSE, STUDENT, List.of(challenge(UUID.randomUUID(), null))))
                .isInstanceOf(CourseServiceUnavailableException.class);

        verify(openings, never()).nextNormalAttemptStake(any(), any(), any(), any(), any(), anyInt());
    }

    @Test
    void returnsOneEntryPerChallengeInRequestOrderWithTheStakeFacts() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        when(parameters.forCourse(COURSE, ORG)).thenReturn(cohortWithCeiling(3));
        when(openings.nextNormalAttemptStake(eq(ORG), eq(STUDENT), eq(COURSE), eq(first), any(), eq(3)))
                .thenReturn(Optional.of(new NextAttemptStake(true, 2, 1)));
        when(openings.nextNormalAttemptStake(eq(ORG), eq(STUDENT), eq(COURSE), eq(second), any(), eq(3)))
                .thenReturn(Optional.of(new NextAttemptStake(false, 1, 3)));

        NextAttemptStakesResponse response = query.lookup(ORG, COURSE, STUDENT,
                List.of(challenge(first, null), challenge(second, null)));

        assertThat(response.data().challenges()).containsExactly(
                new NextAttemptStakesResponse.Entry(first, true, 2, 1),
                new NextAttemptStakesResponse.Entry(second, false, 1, 3));
    }

    @Test
    void aChallengeThatCannotBeOpenedIsAnsweredWithNullFactsInsteadOfFailingTheBatch() {
        UUID opened = UUID.randomUUID();
        UUID notOpenable = UUID.randomUUID();
        when(parameters.forCourse(COURSE, ORG)).thenReturn(cohortWithCeiling(3));
        when(openings.nextNormalAttemptStake(any(), any(), any(), eq(opened), any(), anyInt()))
                .thenReturn(Optional.of(new NextAttemptStake(true, 1, 3)));
        when(openings.nextNormalAttemptStake(any(), any(), any(), eq(notOpenable), any(), anyInt()))
                .thenReturn(Optional.empty());

        NextAttemptStakesResponse response = query.lookup(ORG, COURSE, STUDENT,
                List.of(challenge(notOpenable, null), challenge(opened, null)));

        assertThat(response.data().challenges()).containsExactly(
                new NextAttemptStakesResponse.Entry(notOpenable, null, null, null),
                new NextAttemptStakesResponse.Entry(opened, true, 1, 3));
    }

    @Test
    void theNodeRetryOverrideIsForwardedAsTheOnlyNodeParameter() {
        UUID id = UUID.randomUUID();
        when(parameters.forCourse(COURSE, ORG)).thenReturn(cohortWithCeiling(5));
        when(openings.nextNormalAttemptStake(any(), any(), any(), any(), any(), anyInt()))
                .thenReturn(Optional.empty());

        query.lookup(ORG, COURSE, STUDENT, List.of(challenge(id, 2)));

        ArgumentCaptor<NodeCustomParameters> node = ArgumentCaptor.forClass(NodeCustomParameters.class);
        verify(openings).nextNormalAttemptStake(eq(ORG), eq(STUDENT), eq(COURSE), eq(id), node.capture(), eq(5));
        assertThat(node.getValue().allowedRetries()).isEqualTo(2);
        assertThat(node.getValue().timeLimitMinutes()).isNull();
        assertThat(node.getValue().allowedItemTypes()).isNull();
    }

    @Test
    void theCohortCeilingIsReadOnceNotPerChallenge() {
        when(parameters.forCourse(COURSE, ORG)).thenReturn(cohortWithCeiling(4));
        when(openings.nextNormalAttemptStake(any(), any(), any(), any(), any(), anyInt()))
                .thenReturn(Optional.empty());

        query.lookup(ORG, COURSE, STUDENT, List.of(challenge(UUID.randomUUID(), null),
                challenge(UUID.randomUUID(), null), challenge(UUID.randomUUID(), null)));

        verify(parameters).forCourse(COURSE, ORG);
    }
}
