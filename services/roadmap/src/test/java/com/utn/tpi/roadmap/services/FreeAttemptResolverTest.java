package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.motor.MotorAttemptStakesClient;
import com.utn.tpi.roadmap.clients.motor.MotorAttemptStakesClient.StakeQuery;
import com.utn.tpi.roadmap.clients.motor.MotorAttemptStakesUnavailableException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** #438: solo el Motor sabe si el próximo intento arriesga una vida; ante la duda, el nodo sigue bloqueado. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FreeAttemptResolverTest {

    @Mock
    private MotorAttemptStakesClient client;

    @Mock
    private ObjectProvider<MotorAttemptStakesClient> clients;

    @Mock
    private EffectiveCourseParameterService courseParameters;

    private final StudentExceptionReader exceptions = org.mockito.Mockito.mock(StudentExceptionReader.class);

    private final UUID cohort = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(clients.getIfAvailable()).thenReturn(client);
    }

    @Test
    @DisplayName("un intento que el Motor no ve en riesgo deja el nodo habilitado; con riesgo o sin respuesta, no")
    void nextAttemptIsFree_should_followTheMotorAnswer() {
        FreeAttemptResolver resolver = resolver();
        NodeEntity node = node(NodeType.THEORETICAL_CHALLENGE, LivesPolicy.STANDARD, UUID.randomUUID(), null);

        when(client.lifeAtStake(eq(cohort), eq(student), anyList())).thenReturn(List.of(false));
        assertThat(resolver.nextAttemptIsFree(cohort, student, node, 2)).isTrue();
        verify(client).lifeAtStake(cohort, student, List.of(new StakeQuery(node.getChallengeId(), 2)));

        when(client.lifeAtStake(eq(cohort), eq(student), anyList())).thenReturn(List.of(true));
        assertThat(resolver.nextAttemptIsFree(cohort, student, node, 2)).isFalse();

        when(client.lifeAtStake(eq(cohort), eq(student), anyList())).thenReturn(Collections.singletonList(null));
        assertThat(resolver.nextAttemptIsFree(cohort, student, node, 2)).isFalse();
    }

    @Test
    @DisplayName("si el Motor falla, el gate lo informa como origen caído y el mapa deja el nodo bloqueado")
    void motorFailure_should_beAnOutageInTheGate_andNoLivesInTheMap() {
        FreeAttemptResolver resolver = resolver();
        NodeEntity node = node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, UUID.randomUUID(), null);
        when(client.lifeAtStake(any(), any(), anyList()))
                .thenThrow(new MotorAttemptStakesUnavailableException("caído"));
        when(client.lifeAtStakeInBatch(any(), any(), anyList()))
                .thenThrow(new MotorAttemptStakesUnavailableException("caído"));

        assertThatThrownBy(() -> resolver.nextAttemptIsFree(cohort, student, node, null))
                .isInstanceOf(MotorAttemptStakesUnavailableException.class);
        assertThat(resolver.freeNodes(cohort, student, List.of(node))).isEmpty();
    }

    @Test
    @DisplayName("un error que no es del Motor no se absorbe en el lote: tiene que verse")
    void freeNodes_should_notSwallow_anUnexpectedError() {
        FreeAttemptResolver resolver = resolver();
        NodeEntity node = node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, UUID.randomUUID(), null);
        when(client.lifeAtStakeInBatch(any(), any(), anyList())).thenThrow(new IllegalArgumentException("path"));

        assertThatThrownBy(() -> resolver.freeNodes(cohort, student, List.of(node)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("sin cliente del Motor (modo stub) el nodo sigue bloqueado")
    void nextAttemptIsFree_should_failClosed_when_thereIsNoClient() {
        when(clients.getIfAvailable()).thenReturn(null);
        FreeAttemptResolver resolver = resolver();

        assertThat(resolver.nextAttemptIsFree(cohort, student,
                node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, UUID.randomUUID(), null), null)).isFalse();
    }

    @Test
    @DisplayName("sin cliente del Motor no consulta los parámetros de la cohorte")
    void freeNodes_should_notFetchParameters_when_theMotorClientIsUnavailable() {
        when(clients.getIfAvailable()).thenReturn(null);
        FreeAttemptResolver resolver = resolver();
        NodeEntity node = node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, UUID.randomUUID(), null);

        assertThat(resolver.freeNodes(cohort, student, List.of(node))).isEmpty();

        verifyNoInteractions(courseParameters);
    }

    @Test
    @DisplayName("solo pregunta por nodos de desafío STANDARD")
    void freeNodes_should_askOnlyForStandardChallengeNodes() {
        FreeAttemptResolver resolver = resolver();
        NodeEntity standard = node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, UUID.randomUUID(), null);
        List<NodeEntity> others = List.of(
                node(NodeType.EXAM, LivesPolicy.STANDARD, UUID.randomUUID(), null),
                node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.RECOVERY, UUID.randomUUID(), null),
                node(NodeType.THEORETICAL_CHALLENGE, LivesPolicy.LLM, UUID.randomUUID(), null),
                node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, null, null),
                node(NodeType.CONTENT, LivesPolicy.STANDARD, null, null),
                node(NodeType.UNIT, LivesPolicy.STANDARD, UUID.randomUUID(), null));
        List<NodeEntity> all = new ArrayList<>(others);
        all.add(standard);
        when(client.lifeAtStakeInBatch(eq(cohort), eq(student), anyList())).thenReturn(List.of(false));

        Set<UUID> free = resolver.freeNodes(cohort, student, all);

        assertThat(free).containsExactly(standard.getId());
        verify(client).lifeAtStakeInBatch(cohort, student, List.of(new StakeQuery(standard.getChallengeId(), null)));
        others.forEach(node -> assertThat(resolver.nextAttemptIsFree(cohort, student, node, null)).isFalse());
        verify(client, times(1)).lifeAtStakeInBatch(any(), any(), anyList());
        verify(client, never()).lifeAtStake(any(), any(), anyList());
    }

    @Test
    @DisplayName("el override del nodo viaja acotado por PAR-13, como en el gate")
    void freeNodes_should_capTheNodeOverride_withTheCohortCeiling() {
        FreeAttemptResolver resolver = resolver();
        when(courseParameters.maxRetriesOrNull(cohort)).thenReturn(3);
        NodeEntity generous = node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, UUID.randomUUID(), 5);
        NodeEntity inherited = node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, UUID.randomUUID(), null);
        when(client.lifeAtStakeInBatch(eq(cohort), eq(student), anyList())).thenReturn(List.of(false, true));

        Set<UUID> free = resolver.freeNodes(cohort, student, List.of(generous, inherited));

        assertThat(free).containsExactly(generous.getId());
        verify(client).lifeAtStakeInBatch(cohort, student, List.of(new StakeQuery(generous.getChallengeId(), 3),
                new StakeQuery(inherited.getChallengeId(), null)));
    }

    @Test
    @DisplayName("sin PAR-13 el override del nodo viaja sin acotar, como en el gate")
    void freeNodes_should_sendTheRawOverride_when_theCeilingIsUnavailable() {
        FreeAttemptResolver resolver = resolver();
        when(courseParameters.maxRetriesOrNull(cohort)).thenReturn(null);
        NodeEntity node = node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, UUID.randomUUID(), 5);
        when(client.lifeAtStakeInBatch(eq(cohort), eq(student), anyList())).thenReturn(List.of(false));

        assertThat(resolver.freeNodes(cohort, student, List.of(node))).containsExactly(node.getId());
        verify(client).lifeAtStakeInBatch(cohort, student, List.of(new StakeQuery(node.getChallengeId(), 5)));
    }

    @Test
    @DisplayName("más de 100 nodos se consultan en lotes de 100")
    void freeNodes_should_askInBatchesOfOneHundred() {
        FreeAttemptResolver resolver = resolver();
        List<NodeEntity> nodes = IntStream.range(0, 150)
                .mapToObj(i -> node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, UUID.randomUUID(), null))
                .toList();
        when(client.lifeAtStakeInBatch(eq(cohort), eq(student), anyList())).thenAnswer(call -> {
            List<StakeQuery> asked = call.getArgument(2);
            return asked.stream().map(query -> false).toList();
        });

        Set<UUID> free = resolver.freeNodes(cohort, student, nodes);

        assertThat(free).hasSize(150);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<StakeQuery>> batches = ArgumentCaptor.forClass(List.class);
        verify(client, times(2)).lifeAtStakeInBatch(eq(cohort), eq(student), batches.capture());
        assertThat(batches.getAllValues()).extracting(List::size).containsExactly(100, 50);
    }

    @Test
    @DisplayName("nodos con el mismo desafío y reintentos se preguntan una vez y comparten la respuesta")
    void freeNodes_should_askOnce_forNodesSharingTheQuestion() {
        FreeAttemptResolver resolver = resolver();
        when(courseParameters.maxRetriesOrNull(cohort)).thenReturn(null);
        UUID shared = UUID.randomUUID();
        NodeEntity first = node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, shared, null);
        NodeEntity second = node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, shared, null);
        NodeEntity otherRetries = node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, shared, 1);
        when(client.lifeAtStakeInBatch(eq(cohort), eq(student), anyList())).thenReturn(List.of(false, true));

        Set<UUID> free = resolver.freeNodes(cohort, student, List.of(first, second, otherRetries));

        assertThat(free).containsExactlyInAnyOrder(first.getId(), second.getId());
        verify(client).lifeAtStakeInBatch(cohort, student, List.of(new StakeQuery(shared, null), new StakeQuery(shared, 1)));
    }

    @Test
    void individualRetriesReplaceNodeAndCohortValuesWithoutMergingOtherNodes() {
        UUID challenge = UUID.randomUUID();
        NodeEntity extended = node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, challenge, 1);
        NodeEntity regular = node(NodeType.PRACTICAL_CHALLENGE, LivesPolicy.STANDARD, challenge, 1);
        when(courseParameters.maxRetriesOrNull(cohort)).thenReturn(2);
        StudentNodeExceptionEntity exception = StudentNodeExceptionEntity.builder()
                .nodeId(extended.getId()).allowedRetries(7).build();
        when(exceptions.forNodes(cohort, student, List.of(extended.getId(), regular.getId())))
                .thenReturn(Map.of(extended.getId(), exception));
        when(client.lifeAtStakeInBatch(eq(cohort), eq(student), anyList())).thenReturn(List.of(false, true));

        assertThat(resolver().freeNodes(cohort, student, List.of(extended, regular)))
                .containsExactly(extended.getId());
        verify(client).lifeAtStakeInBatch(cohort, student,
                List.of(new StakeQuery(challenge, 7), new StakeQuery(challenge, 1)));
    }

    private FreeAttemptResolver resolver() {
        return new FreeAttemptResolver(clients, courseParameters, new ChallengeParameterResolver(), exceptions);
    }

    private static NodeEntity node(NodeType type, LivesPolicy livesPolicy, UUID challengeId, Integer allowedRetries) {
        NodeEntity node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", UUID.randomUUID());
        node.setType(type);
        node.setLivesPolicy(livesPolicy);
        node.setChallengeId(challengeId);
        node.setAllowedRetries(allowedRetries);
        return node;
    }
}
