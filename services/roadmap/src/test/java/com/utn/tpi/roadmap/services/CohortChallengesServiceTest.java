package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorChallenge;
import com.utn.tpi.roadmap.dtos.CohortChallengesDtos.CohortChallengeItem;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Desafíos publicados de la cohorte con su título: filtra por publicados
 * cuando el Motor responde y degrada a título nulo cuando no.
 */
class CohortChallengesServiceTest {

    private final NodeRepository nodes = mock(NodeRepository.class);

    private final MotorCatalogClient motor = mock(MotorCatalogClient.class);

    private final CohortChallengesService service = new CohortChallengesService(nodes, motor);

    private final UUID cohort = UUID.randomUUID();

    private final UUID first = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final UUID second = UUID.fromString("00000000-0000-0000-0000-000000000002");

    private final UUID third = UUID.fromString("00000000-0000-0000-0000-000000000003");

    private final UUID fourth = UUID.fromString("00000000-0000-0000-0000-000000000004");

    @Test
    void returnsPublishedChallengesWithTheirTitle() {
        when(nodes.findDistinctChallengeIdsByCohort(cohort)).thenReturn(List.of(first, second));
        when(motor.lookupChallenges(List.of(first, second))).thenReturn(List.of(published(first, "Bucles"),
                published(second, "Tipos")));

        assertThat(service.list(cohort, true)).containsExactly(
                new CohortChallengeItem(first, "Bucles"), new CohortChallengeItem(second, "Tipos"));
        verify(motor).lookupChallenges(List.of(first, second));
    }

    @Test
    void dropsChallengesAbsentFromThePublishedList() {
        when(nodes.findDistinctChallengeIdsByCohort(cohort)).thenReturn(List.of(first, second));
        when(motor.lookupChallenges(List.of(first, second))).thenReturn(List.of(published(second, "Tipos")));

        assertThat(service.list(cohort, true)).containsExactly(new CohortChallengeItem(second, "Tipos"));
        verify(motor).lookupChallenges(List.of(first, second));
    }

    @Test
    void staffGetsTheIdsWithNullTitleWhenTheMotorIsDown() {
        when(nodes.findDistinctChallengeIdsByCohort(cohort)).thenReturn(List.of(first, second));
        when(motor.lookupChallenges(List.of(first, second)))
                .thenThrow(new MotorCatalogUnavailableException(new IllegalStateException("Motor caído")));

        assertThat(service.list(cohort, true)).containsExactly(
                new CohortChallengeItem(first, null), new CohortChallengeItem(second, null));
        verify(motor).lookupChallenges(List.of(first, second));
    }

    @Test
    void studentGetsUnavailableWhenTheMotorIsDown() {
        when(nodes.findDistinctChallengeIdsByCohort(cohort)).thenReturn(List.of(first, second));
        when(motor.lookupChallenges(List.of(first, second)))
                .thenThrow(new MotorCatalogUnavailableException(new IllegalStateException("Motor caído")));

        assertThatExceptionOfType(MotorCatalogUnavailableException.class)
                .isThrownBy(() -> service.list(cohort, false));
        verify(motor).lookupChallenges(List.of(first, second));
    }

    @Test
    void returnsNothingForACohortWithoutChallenges() {
        when(nodes.findDistinctChallengeIdsByCohort(cohort)).thenReturn(List.of());

        assertThat(service.list(cohort, true)).isEmpty();
        verifyNoInteractions(motor);
    }

    @Test
    void ordersByTitleIgnoringCaseWithNullsLastAndIdAsTiebreaker() {
        when(nodes.findDistinctChallengeIdsByCohort(cohort)).thenReturn(List.of(first, second, third, fourth));
        when(motor.lookupChallenges(List.of(first, second, third, fourth))).thenReturn(List.of(published(first, "b"),
                published(second, "A"), published(third, null), published(fourth, "b")));

        assertThat(service.list(cohort, true)).containsExactly(new CohortChallengeItem(second, "A"),
                new CohortChallengeItem(first, "b"), new CohortChallengeItem(fourth, "b"),
                new CohortChallengeItem(third, null));
        verify(motor).lookupChallenges(List.of(first, second, third, fourth));
    }

    @Test
    void ordersByIdWhenTheMotorIsDown() {
        when(nodes.findDistinctChallengeIdsByCohort(cohort)).thenReturn(List.of(second, first));
        when(motor.lookupChallenges(List.of(second, first)))
                .thenThrow(new MotorCatalogUnavailableException(new IllegalStateException("Motor caído")));

        assertThat(service.list(cohort, true)).containsExactly(
                new CohortChallengeItem(first, null), new CohortChallengeItem(second, null));
        verify(motor).lookupChallenges(List.of(second, first));
    }

    private static MotorChallenge published(UUID id, String title) {
        return new MotorChallenge(id, NodeType.PRACTICAL_CHALLENGE, title, "EASY", UUID.randomUUID());
    }
}
