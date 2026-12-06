package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.models.NodeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Nodos superados.
 */
public interface CompletedNodeRepository extends JpaRepository<CompletedNodeEntity, UUID> {

    /** Constante para el parÃ¡metro studentId en consultas. */
    String STUDENT_ID = "studentId";

    /** Constante para el parÃ¡metro con los nodos consultados. */
    String NODE_IDS = "nodeIds";

    /**
     * Indica si el estudiante ya superÃ³ el nodo.
     * @param studentId estudiante
     * @param nodeId nodo
     * @return true si ya estÃ¡ completado
     */
    boolean existsByStudentIdAndNodeId(UUID studentId, UUID nodeId);

    /** Revives a completion a downgrade reopened, keeping its original date.
     * @param studentId student
     * @param nodeId node
     * @param crossUnitException cross-unit entry flag
     * @return rows revived, zero when it was never reopened
     */
    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE completed_node SET deleted_at = NULL, "
            + "entered_via_cross_unit_exception = :crossUnit "
            + "WHERE student_id = :studentId AND node_id = :nodeId AND deleted_at IS NOT NULL", nativeQuery = true)
    int restoreDeleted(@Param(STUDENT_ID) UUID studentId, @Param("nodeId") UUID nodeId,
                       @Param("crossUnit") boolean crossUnitException);

    /**
     * Returns the first completion row for temporal badge criteria.
     * @param studentId student
     * @param nodeId node
     * @return completion when present
     */
    Optional<CompletedNodeEntity> findByStudentIdAndNodeId(UUID studentId, UUID nodeId);

    /** Drops the approval of the nodes that are leaving the roadmap. The XP and
     * the badges are rewards and stay. Rows already deleted are untouched.
     * @param nodeIds removed nodes
     * @return rows soft-deleted
     */
    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE completed_node SET deleted_at = CURRENT_TIMESTAMP "
            + "WHERE node_id IN (:nodeIds) AND deleted_at IS NULL", nativeQuery = true)
    int softDeleteByNodeIds(@Param(NODE_IDS) Collection<UUID> nodeIds);

    /**
     * Nodos que el estudiante ya superÃ³.
     * @param studentId estudiante
     * @return los identificadores de los nodos completados
     */
    default List<UUID> findNodeIdsByStudentId(UUID studentId) {
        return findByStudentId(studentId).stream()
                .map(NodeIdView::getNodeId)
                .toList();
    }

    /**
     * ProyecciÃ³n mÃ­nima para no cargar la fila completa.
     * @param studentId estudiante
     * @return los ids de los nodos completados
     */
    List<NodeIdView> findByStudentId(UUID studentId);

    /**
     * Identificadores de los nodos que superÃ³ el estudiante entre los dados.
     * @param studentId estudiante
     * @param nodeIds nodos consultados
     * @return los ids de los nodos completados
     */
    @Query("SELECT c.nodeId FROM CompletedNodeEntity c WHERE c.studentId = :studentId AND c.nodeId IN :nodeIds")
    List<UUID> findNodeIdsByStudentIdAndNodeIdIn(@Param(STUDENT_ID) UUID studentId,
                                                @Param(NODE_IDS) Collection<UUID> nodeIds);

    /**
     * Vista de solo el id del nodo.
     */
    interface NodeIdView {

        /**
         * Id del nodo completado.
         * @return el id
         */
        UUID getNodeId();
    }

    /**
     * Estudiantes que ya superaron el nodo.
     * @param nodeId nodo
     * @return los identificadores de los estudiantes
     */
    @Query("SELECT c.studentId FROM CompletedNodeEntity c WHERE c.nodeId = :nodeId")
    List<UUID> findStudentIdsByNodeId(@Param("nodeId") UUID nodeId);

    /**
     * Nodos, entre los dados, que algún estudiante ya superó.
     * @param nodeIds nodos consultados
     * @return identificadores de nodo, sin repetir
     */
    @Query("SELECT DISTINCT c.nodeId FROM CompletedNodeEntity c WHERE c.nodeId IN :nodeIds")
    List<UUID> findNodeIdsByNodeIdIn(@Param("nodeIds") Collection<UUID> nodeIds);

    /**
     * Nodos que superÃ³ el estudiante entre los dados, con su fecha (T-21.3).
     * @param studentId estudiante
     * @param nodeIds nodos consultados
     * @return los nodos superados
     */
    List<CompletedNodeEntity> findByStudentIdAndNodeIdIn(UUID studentId, Collection<UUID> nodeIds);

    /**
     * Si el estudiante ya superÃ³ algÃºn nodo de la unidad (HU-58): quien ya
     * trabaja en ella no queda afuera al endurecerse su regla.
     * @param studentId estudiante
     * @param sectionId unidad
     * @return true si superÃ³ al menos un nodo de la unidad
     */
    @Query("SELECT COUNT(c) > 0 FROM CompletedNodeEntity c, NodeEntity n WHERE n.id = c.nodeId "
            + "AND c.studentId = :studentId AND n.section.id = :sectionId")
    boolean existsByStudentIdAndSectionId(@Param(STUDENT_ID) UUID studentId, @Param("sectionId") UUID sectionId);

    /**
     * Checks whether a normal completion exists in a section.
     * @param studentId student
     * @param sectionId section
     * @return true when a completion did not use the cross-unit exception
     */
    @Query("SELECT COUNT(c) > 0 FROM CompletedNodeEntity c, NodeEntity n WHERE n.id = c.nodeId "
            + "AND c.studentId = :studentId AND n.section.id = :sectionId "
            + "AND c.enteredViaCrossUnitException = false")
    boolean existsByStudentIdAndSectionIdAndEnteredViaCrossUnitExceptionFalse(@Param(STUDENT_ID) UUID studentId,
            @Param("sectionId") UUID sectionId);

    /**
     * Nodos de la cohorte que superÃ³ antes que nadie, o empatado (T-21.3).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante
     * @return cantidad de nodos en los que fue primero
     */
    @Query("SELECT COUNT(c) FROM CompletedNodeEntity c, NodeEntity n WHERE n.id = c.nodeId "
            + "AND c.studentId = :studentId AND n.section.roadmap.courseCohortId = :courseCohortId "
            + "AND NOT EXISTS (SELECT o FROM CompletedNodeEntity o "
            + "WHERE o.nodeId = c.nodeId AND o.completedAt < c.completedAt)")
    long countFirstCompleted(@Param("courseCohortId") UUID courseCohortId, @Param(STUDENT_ID) UUID studentId);

    /**
     * Nodos vigentes de la cohorte que superÃ³ el estudiante (T-21.1).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante
     * @param mandatory true para contar obligatorios, false para opcionales
     * @return cantidad de nodos superados
     */
    @Query("SELECT COUNT(c) FROM CompletedNodeEntity c, NodeEntity n WHERE n.id = c.nodeId "
            + "AND c.studentId = :studentId AND n.mandatory = :mandatory "
            + "AND n.section.roadmap.courseCohortId = :courseCohortId")
    long countCompleted(@Param("courseCohortId") UUID courseCohortId, @Param(STUDENT_ID) UUID studentId,
                        @Param("mandatory") boolean mandatory);
    /**
     * Ejercicios superados por cada estudiante en los roadmaps del Ã¡mbito del
     * ranking, para su desempate (T-25.3, T-17.3). Cuenta tambiÃ©n los de nodos
     * dados de baja: el completado se conserva (G10-E1), igual que su XP.
     * @param roadmapIds roadmaps del Ã¡mbito; no vacÃ­o
     * @param organizationId organization owning the rows
     * @return filas {@code [student_id como texto, cantidad]}; sin fila = ninguno
     */
    @Query(value = "SELECT CAST(cn.student_id AS VARCHAR), COUNT(*) FROM completed_node cn "
            + "JOIN node n ON n.id = cn.node_id JOIN section s ON s.id = n.section_id "
            + "WHERE cn.organization_id = :organizationId AND s.roadmap_id IN (:roadmapIds) "
            + "AND cn.deleted_at IS NULL "
            + "GROUP BY cn.student_id", nativeQuery = true)
    List<Object[]> countCompletedByStudentForOrganization(@Param("roadmapIds") Collection<UUID> roadmapIds,
                                                           @Param("organizationId") UUID organizationId);

    /**
     * Counts active completions for the current organization and roadmaps.
     * @param roadmapIds ranking scope roadmap identifiers
     * @return rows containing student id and completion count
     */
    default List<Object[]> countCompletedByStudent(Collection<UUID> roadmapIds) {
        return countCompletedByStudentForOrganization(roadmapIds, OrganizationContext.requireCurrent());
    }
    /**
     * DesafÃ­os obligatorios disponibles que superÃ³ cada estudiante en los
     * roadmaps del Ã¡mbito, con el mismo filtro que
     * {@code NodeRepository.countMandatoryChallenges} (T-25.5, T-17.3).
     * @param roadmapIds roadmaps del Ã¡mbito; no vacÃ­o
     * @param types tipos de nodo que cuentan como desafÃ­o
     * @return filas {@code [studentId, cantidad]}; sin fila = ninguno
     */
    @Query("SELECT c.studentId, COUNT(c) FROM CompletedNodeEntity c, NodeEntity n WHERE n.id = c.nodeId "
            + "AND n.mandatory = true AND n.available = true and n.challengePublished = true AND n.type IN :types "
            + "AND n.section.roadmap.id IN :roadmapIds GROUP BY c.studentId")
    List<Object[]> countMandatoryCompletedByStudent(@Param("roadmapIds") Collection<UUID> roadmapIds,
                                                    @Param("types") Collection<NodeType> types);
    /**
     * Nodos disponibles que superÃ³ cada estudiante en cada unidad de la
     * cohorte (T-45.2). Mismo filtro que el total de nodos por unidad, salvo
     * los CONTENT: esos completan por lectura y se suman aparte, asÃ­ un nodo
     * con completado y lectura no se cuenta dos veces.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return filas {@code [studentId, sectionId, cantidad]}; sin fila = ninguno
     */
    @Query("SELECT c.studentId, n.section.id, COUNT(c) FROM CompletedNodeEntity c, NodeEntity n "
            + "WHERE n.id = c.nodeId AND n.available = true and n.challengePublished = true "
            + "AND n.type <> com.utn.tpi.roadmap.models.NodeType.CONTENT "
            + "AND n.section.roadmap.courseCohortId = :cohortId GROUP BY c.studentId, n.section.id")
    List<Object[]> countCompletedByStudentAndSection(@Param("cohortId") UUID courseCohortId);

    /** Completados por alumno y nodo para nodos no CONTENT del alcance.
     * @param nodeIds identificadores de nodo
     * @param studentIds identificadores de alumnos
     * @return filas de alumno y nodo completado
     */
    @Query("SELECT c.studentId, c.nodeId FROM CompletedNodeEntity c WHERE c.nodeId IN :nodeIds "
            + "AND c.studentId IN :studentIds")
    List<Object[]> findDashboardCompletions(@Param(NODE_IDS) Collection<UUID> nodeIds,
                                            @Param("studentIds") Collection<UUID> studentIds);

    /** Completados del alcance dentro de un rango, para el resumen con perÃ­odo (#355).
     * @param nodeIds identificadores de nodo
     * @param studentIds identificadores de alumnos
     * @param from instante inicial inclusivo
     * @param to instante final exclusivo
     * @return filas de alumno y nodo completado
     */
    @Query("SELECT c.studentId, c.nodeId FROM CompletedNodeEntity c WHERE c.nodeId IN :nodeIds "
            + "AND c.studentId IN :studentIds AND c.completedAt >= :from AND c.completedAt < :to")
    List<Object[]> findDashboardCompletionsBetween(@Param(NODE_IDS) Collection<UUID> nodeIds,
            @Param("studentIds") Collection<UUID> studentIds, @Param("from") Instant from, @Param("to") Instant to);
}
