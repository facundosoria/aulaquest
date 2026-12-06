package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.motor.MotorAttemptStakesClient;
import com.utn.tpi.roadmap.clients.motor.MotorAttemptStakesClient.StakeQuery;
import com.utn.tpi.roadmap.clients.motor.MotorAttemptStakesUnavailableException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Si un nodo común se abre sin vidas libres porque su próximo intento no
 * arriesga una vida (#438). Solo el Motor lo sabe. Nunca abre de más: si el
 * Motor cae, el gate informa un origen caído y el mapa deja {@code no_lives}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FreeAttemptResolver {

    /** Cliente del Motor; ausente en modo stub. */
    private final ObjectProvider<MotorAttemptStakesClient> stakes;

    /** Tope PAR-13 de la cohorte, para acotar el override del nodo como el gate. */
    private final EffectiveCourseParameterService courseParameters;

    /** La regla de {@code allowed_retries} del gate, para mandarle al Motor lo mismo. */
    private final ChallengeParameterResolver parameterResolver;

    /** Excepciones del alumno que reemplazan los intentos del nodo. */
    private final StudentExceptionReader exceptions;

    /**
     * Si el próximo intento no arriesga una vida; 503 si el Motor no responde.
     * @param courseCohortId cohorte del nodo
     * @param studentId alumno
     * @param node nodo evaluado
     * @param allowedRetries reintentos que el gate manda al Motor
     * @return true solo si el Motor responde que no arriesga una vida
     */
    public boolean nextAttemptIsFree(UUID courseCohortId, UUID studentId, NodeEntity node,
                                     Integer allowedRetries) {
        MotorAttemptStakesClient client = stakes.getIfAvailable();
        if (client == null || !asksTheMotor(node)) {
            return false;
        }
        List<Boolean> answer = client.lifeAtStake(courseCohortId, studentId,
                List.of(new StakeQuery(node.getChallengeId(), allowedRetries)));
        return !answer.isEmpty() && Boolean.FALSE.equals(answer.get(0));
    }

    /**
     * Nodos cuyo próximo intento no arriesga una vida, por lote (mapa).
     * @param courseCohortId cohorte de los nodos
     * @param studentId alumno
     * @param nodes nodos bloqueados solo por vidas
     * @return ids de los nodos que se pueden abrir sin vidas libres
     */
    public Set<UUID> freeNodes(UUID courseCohortId, UUID studentId, Collection<NodeEntity> nodes) {
        List<NodeEntity> candidates = nodes.stream().filter(FreeAttemptResolver::asksTheMotor).toList();
        if (candidates.isEmpty()) {
            return Set.of();
        }
        MotorAttemptStakesClient client = stakes.getIfAvailable();
        if (client == null) {
            return Set.of();
        }
        Integer ceiling = courseParameters.maxRetriesOrNull(courseCohortId);
        Map<UUID, StudentNodeExceptionEntity> overrides = exceptions.forNodes(courseCohortId, studentId,
                candidates.stream().map(NodeEntity::getId).toList());
        // Nodos con el mismo desafío y los mismos reintentos comparten la pregunta.
        Map<StakeQuery, List<UUID>> nodesByQuery = new LinkedHashMap<>();
        candidates.forEach(node -> nodesByQuery.computeIfAbsent(new StakeQuery(node.getChallengeId(),
                        effectiveRetries(node, ceiling, overrides.get(node.getId()))), query -> new ArrayList<>())
                .add(node.getId()));
        List<StakeQuery> queries = List.copyOf(nodesByQuery.keySet());
        Set<UUID> free = new HashSet<>();
        for (int from = 0; from < queries.size(); from += MotorAttemptStakesClient.MAX_CHALLENGES) {
            int to = Math.min(queries.size(), from + MotorAttemptStakesClient.MAX_CHALLENGES);
            List<Boolean> answers = askInBatch(client, courseCohortId, studentId, queries.subList(from, to));
            for (int i = 0; i < answers.size(); i++) {
                if (Boolean.FALSE.equals(answers.get(i))) {
                    free.addAll(nodesByQuery.get(queries.get(from + i)));
                }
            }
        }
        return free;
    }

    private Integer effectiveRetries(NodeEntity node, Integer ceiling, StudentNodeExceptionEntity exception) {
        return exception != null && exception.getAllowedRetries() != null ? exception.getAllowedRetries()
                : parameterResolver.allowedRetries(node, ceiling);
    }

    // Solo un nodo común con desafío puede quedar bloqueado por vidas: el examen nunca
    // las pide, y la recuperación y el LLM no las arriesgan (GateEvaluator).
    private static boolean asksTheMotor(NodeEntity node) {
        return node.getType() != null && node.getType().isChallenge()
                && node.getChallengeId() != null
                && node.getLivesPolicy() == LivesPolicy.STANDARD;
    }

    private List<Boolean> askInBatch(MotorAttemptStakesClient client, UUID courseCohortId, UUID studentId,
                                     List<StakeQuery> queries) {
        try {
            return client.lifeAtStakeInBatch(courseCohortId, studentId, queries);
        } catch (MotorAttemptStakesUnavailableException unavailable) {
            // El mapa falla cerrado: sin la respuesta del Motor el nodo sigue en no_lives.
            // Otro error (configuración, programación) no se absorbe: tiene que verse.
            log.warn("Sin respuesta del Motor sobre el próximo intento de {} en {}",
                    studentId, courseCohortId, unavailable);
            return List.of();
        }
    }
}
