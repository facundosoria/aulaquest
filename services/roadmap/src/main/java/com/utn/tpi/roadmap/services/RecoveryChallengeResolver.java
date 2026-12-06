package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.RecoveryModality;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RecoveryChallengeCandidateRepository;
import com.utn.tpi.roadmap.repositories.RecoveryChallengeUseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Elige el desafío que abre un nodo de recuperación: rota sobre los desafíos
 * que la misma sección vincula, de la misma modalidad, incluidos los aprobados.
 * La primera elección es estable por alumno y nodo; después de cada intento
 * LIVES cerrado avanza al siguiente desafío del pool.
 */
@Component
@RequiredArgsConstructor
public class RecoveryChallengeResolver {

    /** Nodos de la cohorte, para armar el pool de desafíos. */
    private final NodeRepository nodes;

    /** Intentos de recuperación ya cerrados, para rotar el próximo. */
    private final RecoveryChallengeUseRepository uses;

    /** Desafíos generados o manuales publicados en el pool de la sección. */
    private final RecoveryChallengeCandidateRepository candidates;

    /**
     * Desafío que abre el nodo de recuperación para el alumno.
     * @param node nodo evaluado por el gate
     * @param studentId alumno que va a jugar
     * @return desafío elegido, o vacío cuando el nodo no es de recuperación
     */
    public Optional<UUID> challengeFor(NodeEntity node, UUID studentId) {
        if (node == null || node.getLivesPolicy() != LivesPolicy.RECOVERY
                || node.getChallengeId() == null) {
            return Optional.empty();
        }
        UUID courseCohortId = node.getSection().getRoadmap().getCourseCohortId();
        UUID sectionId = node.getSection().getId();
        // El pool queda en la sección del nodo: el alumno recupera con los desafíos que
        // cursa en esa sección, no con los de otra parte del roadmap.
        RecoveryModality modality = RecoveryModality.of(node.getType());
        Stream<UUID> fromNodes = nodes
                .findChallengeNodesByCourseCohortIdAndType(courseCohortId, node.getType())
                .stream()
                .filter(candidate -> sectionId != null && candidate.getSection() != null
                        && sectionId.equals(candidate.getSection().getId()))
                .map(NodeEntity::getChallengeId)
                .filter(Objects::nonNull);
        Stream<UUID> fromCandidates = modality == null
                ? Stream.empty()
                : candidates.findPublishedChallengeIds(sectionId, modality).stream();
        List<UUID> pool = Stream.concat(fromNodes, fromCandidates)
                .distinct()
                .sorted()
                .toList();
        if (pool.isEmpty()) {
            return Optional.of(node.getChallengeId());
        }
        // Otro desafío da variedad; con uno solo se repite el del nodo.
        List<UUID> rotationCandidates = pool.size() > 1
                ? pool.stream()
                        .filter(challengeId -> !challengeId.equals(node.getChallengeId()))
                        .toList()
                : pool;
        Optional<UUID> lastUsed = uses
                .findTopByStudentIdAndNodeIdOrderByUsedAtDescIdDesc(studentId, node.getId())
                .map(use -> use.getChallengeId());
        if (lastUsed.isPresent()) {
            int last = rotationCandidates.indexOf(lastUsed.get());
            if (last >= 0) {
                return Optional.of(rotationCandidates.get((last + 1) % rotationCandidates.size()));
            }
        }
        // Sin uso previo (o con un desafío que ya no está en el pool):
        // la elección estable.
        int index = Math.floorMod(Objects.hash(studentId, node.getId()), rotationCandidates.size());
        return Optional.of(rotationCandidates.get(index));
    }
}
