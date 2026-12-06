package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/**
 * Excepciones por alumno de un nodo; las consultas ven solo las filas vivas.
 */
public interface StudentNodeExceptionRepository extends JpaRepository<StudentNodeExceptionEntity, UUID> {

    /**
     * Excepción viva del alumno en el nodo.
     * @param nodeId nodo
     * @param studentId alumno
     * @return la excepción viva, si existe
     */
    Optional<StudentNodeExceptionEntity> findByNodeIdAndStudentId(UUID nodeId, UUID studentId);

    /**
     * Excepciones vivas del alumno en el lote y cohorte solicitados.
     * @param courseCohortId cohorte del recorrido
     * @param studentId alumno consultado
     * @param nodeIds nodos autorizados del recorrido
     * @return excepciones vigentes; no incluye bajas lógicas
     */
    List<StudentNodeExceptionEntity> findByCourseCohortIdAndStudentIdAndNodeIdIn(
            UUID courseCohortId, UUID studentId, Collection<UUID> nodeIds);

    /**
     * Excepciones vivas del nodo.
     * @param nodeId nodo
     * @return las excepciones vivas, en orden de alta
     */
    List<StudentNodeExceptionEntity> findByNodeIdOrderByCreatedAtAsc(UUID nodeId);

    /**
     * Restaura la fila dada de baja del alumno en el nodo, si la hay. La restricción
     * única incluye las bajas: guardar de nuevo la revive en vez de insertar.
     * @param nodeId nodo
     * @param studentId alumno
     * @return filas restauradas (0 o 1)
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE student_node_exception SET deleted_at = NULL "
            + "WHERE node_id = :nodeId AND student_id = :studentId AND deleted_at IS NOT NULL", nativeQuery = true)
    int restoreDeleted(@Param("nodeId") UUID nodeId, @Param("studentId") UUID studentId);
}
