package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.dtos.ChallengeCourseDto;
import com.utn.tpi.roadmap.dtos.ChallengeWorldDto;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Nodos vigentes.
 */
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
public interface NodeRepository extends JpaRepository<NodeEntity, UUID> {

    /**
     * Finds a node only when its parent roadmap belongs to the current tenant.
     * @param id node identifier
     * @return the node and its owning organization path when visible
     */
    @Override
    @Query("select n from NodeEntity n join fetch n.section s join fetch s.roadmap r where n.id = :id")
    Optional<NodeEntity> findById(@Param("id") UUID id);

    /**
     * Cuenta los nodos de recuperación que la baja se lleva, mire o no la
     * disponibilidad: la baja de la unidad decide igual que la del nodo.
     * @param roadmapId roadmap
     * @param ids nodos que se están borrando
     * @return nodos de recuperación entre ellos
     */
    @Query("select count(n) from NodeEntity n where n.section.roadmap.id = :roadmapId "
            + "and n.livesPolicy = com.utn.tpi.roadmap.models.LivesPolicy.RECOVERY "
            + "and n.id in :ids")
    long countRecoveryNodesIn(@Param("roadmapId") UUID roadmapId, @Param("ids") Collection<UUID> ids);

    /**
     * Cuenta los nodos de recuperación iniciable del roadmap sin el indicado.
     * Consulta a la base. Un nodo apagado no cuenta.
     * @param roadmapId roadmap
     * @param ignoredIds nodos que se están borrando o editando
     * @return nodos de recuperación que quedan
     */
    @Query("select count(n) from NodeEntity n where n.section.roadmap.id = :roadmapId "
            + "and n.livesPolicy = com.utn.tpi.roadmap.models.LivesPolicy.RECOVERY "
            + "and n.available = true and n.challengePublished = true and n.id not in :ignoredIds")
    long countRecoveryNodesExcludingIds(@Param("roadmapId") UUID roadmapId,
            @Param("ignoredIds") Collection<UUID> ignoredIds);

    /**
     * Lee la política de vidas vigente del nodo, desde la base.
     * La entidad cargada antes del lock puede estar desactualizada.
     * @param id nodo
     * @return política actual, o {@code null} si el nodo ya no está vigente
     */
    @Query("select n.livesPolicy from NodeEntity n where n.id = :id")
    @QueryHints(@QueryHint(name = "org.hibernate.flushMode", value = "COMMIT"))
    LivesPolicy livesPolicyOf(@Param("id") UUID id);

    /**
     * Indica si la sección ya tiene un nodo activo con ese nombre (T-01.1).
     * @param section sección
     * @param name nombre a comparar, sin importar mayúsculas
     * @return true si ya existe
     */
    boolean existsBySectionAndNameIgnoreCase(SectionEntity section, String name);

    /**
     * Igual que {@link #existsBySectionAndNameIgnoreCase}, sin contar el indicado.
     * @param section sección
     * @param name nombre a comparar, sin importar mayúsculas
     * @param id nodo a ignorar
     * @return true si otro ya existe
     */
    boolean existsBySectionAndNameIgnoreCaseAndIdNot(SectionEntity section, String name, UUID id);

    /**
     * Nodos vigentes de un desafío que todavía no están marcados como dado de baja
     * (T-32.1). Los ya marcados no vuelven: el evento repetido no cambia nada.
     * @param challengeId desafío del Motor
     * @return los nodos por marcar, de cualquier curso
     */
    default List<NodeEntity> findByChallengeIdAndChallengeUnavailableFalse(UUID challengeId) {
        return findByChallengeIdAndChallengeUnavailableFalseForOrganization(
                challengeId, OrganizationContext.requireCurrent());
    }

    /**
     * Loads challenge nodes only from the organization that owns their roadmap.
     * @param challengeId challenge identifier
     * @param organizationId owning organization identifier
     * @return matching nodes
     */
    @Query("select n from NodeEntity n join fetch n.section s join fetch s.roadmap r "
            + "where n.challengeId = :challengeId and n.challengeUnavailable = false "
            + "and r.organizationId = :organizationId")
    List<NodeEntity> findByChallengeIdAndChallengeUnavailableFalseForOrganization(
            @Param("challengeId") UUID challengeId, @Param("organizationId") UUID organizationId);

    /**
     * Nodos de un desafío en una cohorte, en orden estable: primero el roadmap
     * principal y después por posición de unidad y de nodo.
     * @param courseCohortId cohorte consultada
     * @param challengeId desafío del Motor
     * @return nodos encontrados
     */
    default List<NodeEntity> findByCourseCohortIdAndChallengeId(UUID courseCohortId, UUID challengeId) {
        return findByCourseCohortIdAndChallengeIdForOrganization(
                courseCohortId, challengeId, OrganizationContext.requireCurrent());
    }

    /**
     * Loads cohort challenge nodes from the requested organization.
     * @param courseCohortId cohort identifier
     * @param challengeId challenge identifier
     * @param organizationId owning organization identifier
     * @return matching nodes ordered by primary roadmap
     */
    @Query("select n from NodeEntity n join fetch n.section s join fetch s.roadmap r "
            + "where r.courseCohortId = :courseCohortId and n.challengeId = :challengeId "
            + "and r.organizationId = :organizationId order by r.primary desc, s.sortOrder asc, n.sortOrder asc")
    List<NodeEntity> findByCourseCohortIdAndChallengeIdForOrganization(
            @Param("courseCohortId") UUID courseCohortId, @Param("challengeId") UUID challengeId,
            @Param("organizationId") UUID organizationId);

    /**
     * Nodos con desafío de una cohorte y de un tipo, en orden estable.
     * Es el pool del que sale el desafío de un nodo de recuperación, que
     * puede abrir uno vinculado a otro nodo.
     * @param courseCohortId cohorte consultada
     * @param type tipo de nodo (práctico o teórico)
     * @return nodos con desafío disponible
     */
    default List<NodeEntity> findChallengeNodesByCourseCohortIdAndType(UUID courseCohortId, NodeType type) {
        return findChallengeNodesByCourseCohortIdAndTypeForOrganization(
                courseCohortId, type, OrganizationContext.requireCurrent());
    }

    /**
     * Loads the cohort challenge nodes of a type from the requested organization.
     * @param courseCohortId cohort identifier
     * @param type node type
     * @param organizationId owning organization identifier
     * @return matching nodes ordered by primary roadmap
     */
    @Query("select n from NodeEntity n join fetch n.section s join fetch s.roadmap r "
            + "where r.courseCohortId = :courseCohortId and n.type = :type "
            + "and n.challengeId is not null and n.available = true "
            + "and n.challengePublished = true and n.challengeUnavailable = false "
            + "and r.organizationId = :organizationId "
            + "order by r.primary desc, s.sortOrder asc, n.sortOrder asc")
    List<NodeEntity> findChallengeNodesByCourseCohortIdAndTypeForOrganization(
            @Param("courseCohortId") UUID courseCohortId, @Param("type") NodeType type,
            @Param("organizationId") UUID organizationId);

    /**
     * Nodos vigentes de la sección en orden, para reposicionar (T-01.2).
     * @param section sección
     * @return los nodos en orden de posición
     */
    List<NodeEntity> findBySectionOrderBySortOrderAsc(SectionEntity section);

    /**
     * Nodos de contenido con material vinculado de un roadmap, con su
     * sección, en una sola consulta (HU-46, T-17.2).
     * @param roadmapId roadmap
     * @return los nodos con content_id, por unidad y posición
     */
    @Query("select n from NodeEntity n join fetch n.section s "
            + "where s.roadmap.id = :roadmapId "
            + "and n.type = com.utn.tpi.roadmap.models.NodeType.CONTENT and n.contentId is not null "
            + "order by s.sortOrder, n.sortOrder")
    List<NodeEntity> findLinkedContentByRoadmap(@Param("roadmapId") UUID roadmapId);
    /**
     * Cantidad de desafíos obligatorios disponibles en los roadmaps del ámbito
     * del ranking (T-25.5, T-17.3). Un nodo no disponible no se puede hacer.
     * @param roadmapIds roadmaps del ámbito; no vacío
     * @param types tipos de nodo que cuentan como desafío
     * @return total de desafíos obligatorios
     */
    @Query("select count(n) from NodeEntity n where n.mandatory = true and n.available = true "
            + "and n.challengePublished = true and n.type in :types "
            + "and n.section.roadmap.id in :roadmapIds")
    long countMandatoryChallenges(@Param("roadmapIds") Collection<UUID> roadmapIds,
                                  @Param("types") Collection<NodeType> types);
    /**
     * Desafíos del ámbito del ranking, para pedir las notas al Motor; mismo
     * filtro que {@link #countMandatoryChallenges}, una fila por nodo.
     * @param roadmapIds roadmaps del ámbito; no vacío
     * @param types tipos de nodo que cuentan como desafío
     * @return filas {@code [challengeId, mandatory]}
     */
    @Query("select n.challengeId, n.mandatory from NodeEntity n where n.available = true "
            + "and n.challengePublished = true and n.type in :types "
            + "and n.challengeId is not null and n.section.roadmap.id in :roadmapIds")
    List<Object[]> findChallengeScope(@Param("roadmapIds") Collection<UUID> roadmapIds,
                                      @Param("types") Collection<NodeType> types);
    /**
     * Nodos disponibles de cada unidad de la cohorte (T-45.2). Un nodo no
     * disponible no se puede hacer: no cuenta en el avance. El inicio y el fin
     * de la unidad (HU-64) nunca se completan, así que tampoco cuentan en el
     * total, o ningún alumno llegaría al 100 %.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return filas {@code [sectionId, cantidad]}; sin fila = ninguno
     */
    @Query("select n.section.id, count(n) from NodeEntity n where n.available = true and n.challengePublished = true "
            + "and n.type not in (com.utn.tpi.roadmap.models.NodeType.START, "
            + "com.utn.tpi.roadmap.models.NodeType.END) "
            + "and n.section.roadmap.courseCohortId = :courseCohortId group by n.section.id")
    List<Object[]> countAvailableBySection(@Param("courseCohortId") UUID courseCohortId);

    /**
     * Como {@link #countAvailableBySection(UUID)}, limitado a los roadmaps
     * indicados (T-45.2, HU-61). Lo usa el avance por comisión para no mezclar
     * los roadmaps que la comisión no ve ni los de otro ámbito de XP.
     * @param roadmapIds roadmaps del alcance; no vacío
     * @return filas {@code [sectionId, cantidad]}; sin fila = ninguno
     */
    @Query("select n.section.id, count(n) from NodeEntity n where n.available = true and n.challengePublished = true "
            + "and n.type not in (com.utn.tpi.roadmap.models.NodeType.START, "
            + "com.utn.tpi.roadmap.models.NodeType.END) "
            + "and n.section.roadmap.id in :roadmapIds group by n.section.id")
    List<Object[]> countAvailableBySectionInRoadmaps(@Param("roadmapIds") Collection<UUID> roadmapIds);

    /** Nodos no boundary disponibles del alcance, ordenados como el grafo.
     * @param roadmapIds identificadores de roadmaps
     * @return nodos disponibles del alcance
     */
    @Query("SELECT n FROM NodeEntity n JOIN FETCH n.section s WHERE n.available = true "
            + "and n.challengePublished = true "
            + "AND n.type NOT IN (com.utn.tpi.roadmap.models.NodeType.START, com.utn.tpi.roadmap.models.NodeType.END) "
            + "AND s.roadmap.id IN :roadmapIds ORDER BY s.sortOrder, n.sortOrder")
    List<NodeEntity> findDashboardNodes(@Param("roadmapIds") Collection<UUID> roadmapIds);

    /**
     * Nodos dados de baja lógica de una sección (HU-17). {@code @SQLRestriction}
     * los esconde de las consultas normales; esta consulta nativa sí los ve,
     * para reactivarlos junto con su unidad si Courses vuelve a publicarla.
     * @param sectionId sección dueña
     * @return los nodos dados de baja
     */
    @Query(value = "SELECT * FROM node WHERE section_id = :sectionId AND deleted_at IS NOT NULL", nativeQuery = true)
    List<NodeEntity> findDeletedBySectionId(@Param("sectionId") UUID sectionId);

    /**
     * Nodos de recuperación de vida entre los pedidos, vigentes o dados de baja: al
     * restaurar una unidad, el dueño de una arista puede estar de baja en otra. Devuelve
     * solo los ids: cargar la entidad arrastraría su sección, que también puede estar de baja.
     * @param ids nodos a revisar
     * @return ids, como texto, de los que son de recuperación
     */
    @Query(value = "SELECT CAST(id AS VARCHAR(36)) FROM node WHERE id IN (:ids) AND lives_policy = 'RECOVERY'",
            nativeQuery = true)
    List<String> findRecoveryIdsIncludingDeleted(@Param("ids") Collection<UUID> ids);

    /**
     * Nodos vigentes de una cohorte, con su sección, para la re-validación del
     * alcance de prerrequisitos en el sync (regla (c), HU-17/HU-36).
     * @param cohortId cohorte (Courses, courseCohortId)
     * @return los nodos vigentes de todas las unidades de la cohorte
     */
    @Query("select n from NodeEntity n join fetch n.section s where s.roadmap.courseCohortId = :cohortId")
    List<NodeEntity> findActiveByCohort(@Param("cohortId") UUID cohortId);

    /**
     * Cursos y nodos que tienen asignado un desafío (#216).
     * @param challengeId identificador del desafío
     * @return pares curso-nodo asociados
     */
    default List<ChallengeCourseDto> findCoursesByChallengeId(UUID challengeId) {
        return findCoursesByChallengeIdForOrganization(challengeId, OrganizationContext.requireCurrent());
    }

    /**
     * Lists challenge assignments in one organization.
     * @param challengeId challenge identifier
     * @param organizationId owning organization identifier
     * @return cohort and node pairs
     */
    @Query("select distinct new com.utn.tpi.roadmap.dtos.ChallengeCourseDto(s.roadmap.courseCohortId, n.id) "
            + "from NodeEntity n join n.section s where n.challengeId = :challengeId "
            + "and s.roadmap.organizationId = :organizationId")
    List<ChallengeCourseDto> findCoursesByChallengeIdForOrganization(
            @Param("challengeId") UUID challengeId, @Param("organizationId") UUID organizationId);

    /**
     * Mundos/biomas asociados a un desafío en el roadmap (HU-74 Modo Arcade).
     * @param challengeId identificador del desafío
     * @param courseId curso o cohorte opcional
     * @return pares desafío-sección-curso-bioma asociados
     */
    default List<ChallengeWorldDto> findWorldsByChallengeId(UUID challengeId, UUID courseId) {
        return findWorldsByChallengeIdForOrganization(challengeId, courseId, OrganizationContext.requireCurrent());
    }

    /**
     * Lists challenge worlds only in the current organization.
     * @param challengeId challenge identifier
     * @param courseId optional cohort identifier
     * @param organizationId owning organization identifier
     * @return challenge, section, cohort, and biome tuples
     */
    @Query("select distinct new com.utn.tpi.roadmap.dtos.ChallengeWorldDto("
            + "n.challengeId, s.id, s.roadmap.courseCohortId, coalesce(s.biome, com.utn.tpi.roadmap.models.Biome.MEADOW)) "
            + "from NodeEntity n join n.section s "
            + "where n.challengeId = :challengeId "
            + "and s.roadmap.organizationId = :organizationId "
            + "and (:courseId is null or s.roadmap.courseCohortId = :courseId) "
            + "and s.roadmap.archived = false "
            + "order by s.roadmap.courseCohortId asc, s.id asc")
    List<ChallengeWorldDto> findWorldsByChallengeIdForOrganization(
            @Param("challengeId") UUID challengeId,
            @Param("courseId") UUID courseId,
            @Param("organizationId") UUID organizationId);

    /**
     * Desafíos distintos asignados a nodos vigentes de una cohorte de la
     * organización actual, sin importar si el nodo está disponible.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return ids de desafío del Motor, sin repetidos y en orden ascendente
     */
    default List<UUID> findDistinctChallengeIdsByCohort(UUID courseCohortId) {
        return findDistinctChallengeIdsByCohortForOrganization(courseCohortId, OrganizationContext.requireCurrent());
    }

    /**
     * Lists distinct cohort challenge ids only in the requested organization.
     * @param courseCohortId cohort identifier
     * @param organizationId owning organization identifier
     * @return challenge ids in ascending order
     */
    @Query("select distinct n.challengeId from NodeEntity n where n.challengeId is not null "
            + "and n.section.roadmap.courseCohortId = :courseCohortId "
            + "and n.section.roadmap.organizationId = :organizationId "
            + "and n.section.roadmap.archived = false "
            + "order by n.challengeId")
    List<UUID> findDistinctChallengeIdsByCohortForOrganization(
            @Param("courseCohortId") UUID courseCohortId, @Param("organizationId") UUID organizationId);

    /**
     * Nodos con desafío que un alumno puede abrir en la cohorte, con su unidad
     * y roadmap: base del calendario docente (#452).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return nodos disponibles de roadmaps no archivados, en orden estable
     */
    default List<NodeEntity> findCalendarChallengeNodesByCohort(UUID courseCohortId) {
        return findCalendarChallengeNodesByCohortForOrganization(courseCohortId, OrganizationContext.requireCurrent());
    }

    /**
     * Loads the openable challenge nodes of a cohort in the requested organization.
     * @param courseCohortId cohort identifier
     * @param organizationId owning organization identifier
     * @return nodes with section and roadmap, primary roadmap first
     */
    @Query("select n from NodeEntity n join fetch n.section s join fetch s.roadmap r "
            + "where r.courseCohortId = :courseCohortId and r.organizationId = :organizationId "
            + "and r.archived = false and n.challengeId is not null "
            + "and n.available = true and n.challengePublished = true and n.challengeUnavailable = false "
            + "order by r.primary desc, s.sortOrder asc, n.sortOrder asc")
    List<NodeEntity> findCalendarChallengeNodesByCohortForOrganization(
            @Param("courseCohortId") UUID courseCohortId, @Param("organizationId") UUID organizationId);

    /**
     * Cuenta los nodos de recuperación de una sección.
     * @param sectionId sección
     * @return cantidad vigente
     */
    @Query("select count(n) from NodeEntity n where n.section.id = :sectionId "
            + "and n.livesPolicy = com.utn.tpi.roadmap.models.LivesPolicy.RECOVERY")
    long countRecoveryNodesInSection(@Param("sectionId") UUID sectionId);

    /**
     * Cuenta los nodos de recuperación dados de baja de una sección: si hubo uno,
     * el alta automática no lo vuelve a crear.
     * @param sectionId sección
     * @return cantidad de bajas
     */
    @Query(value = "SELECT COUNT(*) FROM node WHERE section_id = :sectionId AND deleted_at IS NOT NULL "
            + "AND lives_policy = 'RECOVERY'", nativeQuery = true)
    long countDeletedRecoveryNodesInSection(@Param("sectionId") UUID sectionId);

    /**
     * Nodos de recuperación de una sección, en orden.
     * @param sectionId sección
     * @return nodos de recuperación
     */
    @Query("select n from NodeEntity n where n.section.id = :sectionId "
            + "and n.livesPolicy = com.utn.tpi.roadmap.models.LivesPolicy.RECOVERY order by n.sortOrder asc")
    List<NodeEntity> findRecoveryNodesBySectionId(@Param("sectionId") UUID sectionId);

    /**
     * Nodos con desafío de una sección, para el pool de recuperación.
     * @param sectionId sección
     * @return nodos teóricos y prácticos con desafío, en orden
     */
    @Query("select n from NodeEntity n where n.section.id = :sectionId "
            + "and n.type in (com.utn.tpi.roadmap.models.NodeType.THEORETICAL_CHALLENGE, "
            + "com.utn.tpi.roadmap.models.NodeType.PRACTICAL_CHALLENGE) "
            + "and n.challengeId is not null order by n.sortOrder asc")
    List<NodeEntity> findChallengeNodesBySectionId(@Param("sectionId") UUID sectionId);

    /**
     * Última posición editable de la sección.
     * @param sectionId sección
     * @return la posición máxima, o 0 si no hay nodos editables
     */
    @Query("select coalesce(max(n.sortOrder), 0) from NodeEntity n where n.section.id = :sectionId "
            + "and n.type not in (com.utn.tpi.roadmap.models.NodeType.START, "
            + "com.utn.tpi.roadmap.models.NodeType.END)")
    int maxSortOrderInSection(@Param("sectionId") UUID sectionId);

    /**
     * Locks a node whose challenge is still marked unpublished, only when it still points
     * at the observed challenge and its live roadmap belongs to the organization. This is the
     * compare-and-set that every {@code challenge_published} flip goes through, so a flip never
     * marks a challenge the teacher just swapped. The flip is done on the entity so the graph
     * sync listener marks {@code graph_sync_pending} in the same transaction.
     * @param nodeId node identifier
     * @param challengeId challenge observed in the Motor
     * @param organizationId owning organization identifier
     * @return the locked node, or empty when something changed since the observation
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select n from NodeEntity n where n.id = :nodeId and n.challengeId = :challengeId "
            + "and n.challengePublished = false and n.challengeUnavailable = false "
            + "and n.section.id in (select s.id from SectionEntity s "
            + "where s.roadmap.organizationId = :organizationId and s.roadmap.archived = false)")
    Optional<NodeEntity> lockUnpublishedForOrganization(@Param("nodeId") UUID nodeId,
                                                        @Param("challengeId") UUID challengeId,
                                                        @Param("organizationId") UUID organizationId);

    /**
     * Ids of the nodes of a challenge still marked unpublished in live roadmaps of an organization.
     * @param challengeId challenge identifier
     * @param organizationId owning organization identifier
     * @return node ids to flip
     */
    @Query("select n.id from NodeEntity n where n.challengeId = :challengeId "
            + "and n.challengePublished = false and n.challengeUnavailable = false "
            + "and n.section.id in (select s.id from SectionEntity s "
            + "where s.roadmap.organizationId = :organizationId and s.roadmap.archived = false)")
    List<UUID> findUnpublishedIdsByChallengeForOrganization(@Param("challengeId") UUID challengeId,
                                                            @Param("organizationId") UUID organizationId);

    /**
     * The next batch of unpublished nodes for the sweep, least recently checked first so a
     * permanent draft cannot hog the first rows.
     * @param organizationId owning organization identifier
     * @param page batch size
     * @return rows {@code [nodeId, challengeId]}
     */
    @Query("select n.id, n.challengeId from NodeEntity n where n.challengeId is not null "
            + "and n.challengePublished = false and n.challengeUnavailable = false "
            + "and n.section.id in (select s.id from SectionEntity s "
            + "where s.roadmap.organizationId = :organizationId and s.roadmap.archived = false) "
            + "order by n.challengePublishedCheckedAt asc nulls first, n.id asc")
    List<Object[]> findUnpublishedForSweep(@Param("organizationId") UUID organizationId, Pageable page);

    /**
     * Stamps the sweep check time. It is not part of the graph projection, so it needs no sync mark.
     * @param ids nodes just checked against the Motor
     * @param checkedAt check time
     * @return nodes stamped
     */
    @Modifying
    @Query("update NodeEntity n set n.challengePublishedCheckedAt = :checkedAt where n.id in :ids")
    int markPublicationChecked(@Param("ids") Collection<UUID> ids, @Param("checkedAt") Instant checkedAt);
}
