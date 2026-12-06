package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.entities.ContentReadingEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Nodos de contenido leídos.
 */
public interface ContentReadingRepository extends JpaRepository<ContentReadingEntity, UUID> {

    /** Named parameter for the student id in native queries. */
    String STUDENT_ID_PARAMETER = "studentId";

    /** Predicate shared by student-scoped reading queries. */
    String STUDENT_ID_FILTER = "AND reading.student_id = :studentId ";

    /** Named parameter for the node ids of dashboard queries. */
    String NODE_IDS_PARAMETER = "nodeIds";

    /** Lecturas de los nodos indicados por estudiantes de la muestra.
     * @param nodeIds identificadores de nodo
     * @param studentIds identificadores de alumnos
     * @return filas de alumno y nodo leído
     */
    @Query("SELECT c.studentId, c.nodeId FROM ContentReadingEntity c WHERE c.nodeId IN :nodeIds "
            + "AND c.studentId IN :studentIds")
    List<Object[]> findDashboardReadings(@Param(NODE_IDS_PARAMETER) Collection<UUID> nodeIds,
                                                    @Param("studentIds") Collection<UUID> studentIds);

    /** Lecturas del alcance dentro de un rango, para el resumen con período (#355).
     * @param nodeIds identificadores de nodo
     * @param studentIds identificadores de alumnos
     * @param from instante inicial inclusivo
     * @param to instante final exclusivo
     * @return filas de alumno y nodo leído
     */
    @Query("SELECT c.studentId, c.nodeId FROM ContentReadingEntity c WHERE c.nodeId IN :nodeIds "
            + "AND c.studentId IN :studentIds AND c.readAt >= :from AND c.readAt < :to")
    List<Object[]> findDashboardReadingsBetween(@Param(NODE_IDS_PARAMETER) Collection<UUID> nodeIds,
            @Param("studentIds") Collection<UUID> studentIds, @Param("from") Instant from, @Param("to") Instant to);

    /**
     * Lectura de un nodo por un estudiante, si ya se marcó.
     * @param studentId estudiante
     * @param nodeId nodo
     * @param organizationId organization owning the reading
     * @return la lectura, si existe
     */
    @Query(value = "SELECT reading.* FROM content_reading reading "
            + "JOIN node ON node.id = reading.node_id JOIN section ON section.id = node.section_id "
            + "JOIN roadmap ON roadmap.id = section.roadmap_id "
            + "WHERE roadmap.organization_id = :organizationId AND reading.organization_id = :organizationId "
            + STUDENT_ID_FILTER
            + "AND reading.node_id = :nodeId", nativeQuery = true)
    Optional<ContentReadingEntity> findVisibleByStudentAndNode(@Param(STUDENT_ID_PARAMETER) UUID studentId,
                                                               @Param("nodeId") UUID nodeId,
                                                               @Param("organizationId") UUID organizationId);

    /**
     * Reads history through its roadmap, including deactivated sections.
     * @param studentId student identifier
     * @param nodeId node identifier
     * @return the matching reading, if present
     */
    default Optional<ContentReadingEntity> findByStudentIdAndNodeId(UUID studentId, UUID nodeId) {
        return findVisibleByStudentAndNode(studentId, nodeId, OrganizationContext.requireCurrent());
    }

    /**
     * Alumnos que leyeron el nodo de contenido.
     * @param nodeId nodo de contenido
     * @return alumnos con una lectura registrada
     */
    @Query("SELECT r.studentId FROM ContentReadingEntity r WHERE r.nodeId = :nodeId")
    List<UUID> findStudentIdsByNodeId(@Param("nodeId") UUID nodeId);

    /**
     * Cuántos de los nodos dados ya leyó el estudiante (T-06.3).
     * @param studentId estudiante
     * @param nodeIds nodos consultados
     * @param organizationId organization owning the readings
     * @return cantidad de lecturas registradas entre esos nodos
     */
    @Query(value = "SELECT COUNT(*) FROM content_reading reading "
            + "JOIN node ON node.id = reading.node_id JOIN section ON section.id = node.section_id "
            + "JOIN roadmap ON roadmap.id = section.roadmap_id "
            + "WHERE roadmap.organization_id = :organizationId AND reading.organization_id = :organizationId "
            + STUDENT_ID_FILTER
            + "AND reading.node_id IN (:nodeIds)", nativeQuery = true)
    long countVisibleByStudentAndNodes(@Param(STUDENT_ID_PARAMETER) UUID studentId,
                                       @Param("nodeIds") Collection<UUID> nodeIds,
                                       @Param("organizationId") UUID organizationId);

    /**
     * Counts history through its roadmap, including deactivated sections.
     * @param studentId student identifier
     * @param nodeIds node identifiers
     * @return the number of matching readings
     */
    default long countByStudentIdAndNodeIdIn(UUID studentId, Collection<UUID> nodeIds) {
        if (nodeIds == null || nodeIds.isEmpty()) {
            return 0;
        }
        return countVisibleByStudentAndNodes(studentId, nodeIds, OrganizationContext.requireCurrent());
    }

    /**
     * Cuántas veces quedó registrada la lectura de un nodo por un estudiante
     * (T-06.5): nunca más de una, ni bajo pedidos concurrentes.
     * @param studentId estudiante
     * @param nodeId nodo
     * @param organizationId organization owning the readings
     * @return cantidad de filas registradas
     */
    @Query(value = "SELECT COUNT(*) FROM content_reading reading "
            + "JOIN node ON node.id = reading.node_id JOIN section ON section.id = node.section_id "
            + "JOIN roadmap ON roadmap.id = section.roadmap_id "
            + "WHERE roadmap.organization_id = :organizationId AND reading.organization_id = :organizationId "
            + STUDENT_ID_FILTER
            + "AND reading.node_id = :nodeId", nativeQuery = true)
    long countVisibleByStudentAndNode(@Param(STUDENT_ID_PARAMETER) UUID studentId, @Param("nodeId") UUID nodeId,
                                      @Param("organizationId") UUID organizationId);

    /**
     * Counts history through its roadmap, including deactivated sections.
     * @param studentId student identifier
     * @param nodeId node identifier
     * @return the number of matching readings
     */
    default long countByStudentIdAndNodeId(UUID studentId, UUID nodeId) {
        return countVisibleByStudentAndNode(studentId, nodeId, OrganizationContext.requireCurrent());
    }

    /**
     * Nodos de contenido que el estudiante ya leyó entre los consultados.
     * @param studentId estudiante
     * @param nodeIds nodos consultados
     * @return los identificadores de los nodos leídos
     */
    @Query("SELECT c.nodeId FROM ContentReadingEntity c WHERE c.studentId = :studentId AND c.nodeId IN :nodeIds")
    List<UUID> findNodeIdsByStudentIdAndNodeIdIn(@Param("studentId") UUID studentId,
                                                @Param("nodeIds") Collection<UUID> nodeIds);

    /**
     * Contenidos disponibles leídos por cada estudiante en cada unidad de la
     * cohorte (T-45.2). Cuenta solo nodos CONTENT: los desafíos se superan por
     * {@code completed_node} y así un nodo con ambas marcas no se duplica.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return filas {@code [studentId, sectionId, cantidad]}; sin fila = ninguno
     */
    @Query("SELECT r.studentId, n.section.id, COUNT(DISTINCT r.nodeId) FROM ContentReadingEntity r, NodeEntity n "
            + "WHERE n.id = r.nodeId AND n.available = true and n.challengePublished = true "
            + "AND n.type = com.utn.tpi.roadmap.models.NodeType.CONTENT "
            + "AND n.section.roadmap.courseCohortId = :cohortId GROUP BY r.studentId, n.section.id")
    List<Object[]> countReadByStudentAndSection(@Param("cohortId") UUID courseCohortId);
}
