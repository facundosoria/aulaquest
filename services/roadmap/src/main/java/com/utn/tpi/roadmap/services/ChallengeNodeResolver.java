package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.models.Roadmap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Resuelve a qué nodo del roadmap de la cohorte pertenece el resultado de un
 * desafío (D-EVCIERRE-02). El {@code nodeId} que trae el evento de cierre v3
 * resuelve de forma primaria solo si el nodo existe y su {@code challengeId}
 * coincide con el del evento; si no coincide o no existe, se cae al fallback
 * por {@code challengeId}, que también cubre los eventos legacy (v1/v2) sin
 * {@code nodeId}.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ChallengeNodeResolver {

    /** Clave de {@code messages.properties} para un nodo que no existe. */
    private static final String NODE_NOT_FOUND = "node.not-found";

    /** Textos de error para excepciones que no viajan por HTTP (RF-NFR-07). */
    private final MessageSource messages;

    /**
     * Resuelve el nodo del resultado. El {@code nodeId} resuelve solo si el
     * nodo existe y su {@code challengeId} coincide con el del evento; si no,
     * se avisa por WARN y se cae al fallback por {@code challengeId}.
     * @param roadmap roadmap de la cohorte del resultado
     * @param result resultado del motor
     * @return el nodo resuelto
     */
    public Node resolve(Roadmap roadmap, ChallengeResult result) {
        if (result.nodeIdHint() != null) {
            Optional<Node> hinted = findById(roadmap, result.nodeIdHint());
            if (hinted.isPresent()) {
                Node node = hinted.get();
                if (result.challengeId().equals(node.getChallengeId())) {
                    return node;
                }
                log.warn(message("node.id-hint-mismatch", result.nodeIdHint(), node.getChallengeId(),
                        result.challengeId()));
            } else {
                log.warn(message("node.id-hint-unknown", result.nodeIdHint(), result.challengeId(),
                        result.courseCohortId()));
            }
        }
        return resolveByChallengeId(roadmap, result.challengeId(), result.courseCohortId());
    }

    /**
     * Busca un nodo por id en todas las secciones del roadmap.
     * @param roadmap roadmap de la cohorte
     * @param nodeId id buscado
     * @return el nodo, si está en el roadmap
     */
    private Optional<Node> findById(Roadmap roadmap, UUID nodeId) {
        return roadmap.getSections().stream()
                .flatMap(s -> s.getNodes().stream())
                .filter(n -> n.getId().equals(nodeId))
                .findFirst();
    }

    /**
     * Fallback legacy: resuelve por {@code challengeId} exigiendo cardinalidad
     * estricta en una pasada: 0 → NOT_FOUND, 2+ → AMBIGUOUS.
     * @param roadmap roadmap de la cohorte
     * @param challengeId desafío del motor
     * @param courseCohortId cohorte del resultado
     * @return el único nodo que usa ese desafío
     */
    private Node resolveByChallengeId(Roadmap roadmap, UUID challengeId, UUID courseCohortId) {
        List<Node> matchingNodes = roadmap.getSections().stream()
                .flatMap(s -> s.getNodes().stream())
                .filter(n -> challengeId.equals(n.getChallengeId()))
                .toList();
        return matchingNodes.stream()
                .reduce((first, second) -> {
                    throw new NonRetryableEventException(
                            message("node.challenge-ambiguous", challengeId, courseCohortId));
                })
                .orElseThrow(() -> new NonRetryableEventException(message(NODE_NOT_FOUND, challengeId)));
    }

    /**
     * Resuelve un mensaje para excepciones que no viajan por HTTP, como
     * {@link NonRetryableEventException} (RF-NFR-07).
     * @param code clave sin el prefijo {@code error.}
     * @param args argumentos del mensaje
     * @return el texto resuelto
     */
    private String message(String code, Object... args) {
        return messages.getMessage("error." + code, args, Locale.getDefault());
    }
}
