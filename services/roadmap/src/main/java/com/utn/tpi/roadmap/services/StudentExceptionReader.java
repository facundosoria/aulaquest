package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.repositories.StudentNodeExceptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Excepciones locales de un alumno, sin consultas por cada nodo. */
@Component
@RequiredArgsConstructor
public class StudentExceptionReader {

    /** Filas vivas, limitadas a los nodos autorizados de una cohorte. */
    private final StudentNodeExceptionRepository exceptions;

    /**
     * Lee un lote sin retener la transacción durante llamadas al Motor.
     * @param courseCohortId cohorte de los nodos
     * @param studentId alumno consultado
     * @param nodeIds nodos del recorrido autorizado
     * @return excepciones por nodo, vacías si no hay nodos
     */
    @Transactional(readOnly = true)
    public Map<UUID, StudentNodeExceptionEntity> forNodes(UUID courseCohortId, UUID studentId,
                                                        Collection<UUID> nodeIds) {
        if (nodeIds.isEmpty()) {
            return Map.of();
        }
        return exceptions.findByCourseCohortIdAndStudentIdAndNodeIdIn(
                        courseCohortId, studentId, Set.copyOf(nodeIds)).stream()
                .collect(Collectors.toUnmodifiableMap(StudentNodeExceptionEntity::getNodeId, Function.identity()));
    }
}
