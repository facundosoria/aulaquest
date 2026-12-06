package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.CourseSettingsResponse;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.RoadmapPatch;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.RoadmapSummary;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.entities.CourseSettingsEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.SectionSource;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.repositories.CourseSettingsRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.services.groups.RoadmapVisibilityService;
import com.utn.tpi.roadmap.services.recovery.CourseEventSink;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Gestión de los roadmaps de un curso (HU-57, DEC-017): el ajuste que habilita
 * varios, la lista, el alta, la edición y el archivado. Cada escritura bloquea
 * primero el principal del curso, así las gestiones de un curso no se pisan.
 * La autorización la hace el controller.
 */
@Service
@RequiredArgsConstructor
public class RoadmapManagementService {

    /** Principal primero; después por antigüedad y nombre. */
    private static final Comparator<RoadmapEntity> LIST_ORDER = Comparator
            .comparing(RoadmapEntity::isPrimary).reversed()
            .thenComparing(RoadmapEntity::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(RoadmapEntity::getName);

    /** Roadmaps vigentes. */
    private final RoadmapRepository roadmaps;

    /** Ajustes por curso. */
    private final CourseSettingsRepository settings;

    /** Unidades del roadmap que se archiva. */
    private final SectionRepository sections;

    /** Comisiones de la cohorte en Courses, para validar la asignación (T-61.1). */
    private final CourseGroupsClient courseGroups;

    /** Roadmaps que ve cada alumno según sus comisiones (T-61.2). */
    private final RoadmapVisibilityService visibility;

    /** Insignias de nodo, que se retiran con el roadmap archivado. */
    private final BadgeRepository badges;

    /** Transacción de la escritura de comisiones, separada de la consulta a Courses. */
    private final TransactionTemplate transactions;

    /** Aviso por SSE al staff del curso (#508); ausente en tests que no lo ejercitan. */
    @Autowired(required = false)
    private CourseEventSink events = CourseEventSink.NONE;

    /**
     * Ajustes vigentes del curso (T-57.1). Sin fila guardada, varios roadmaps
     * queda apagado, igual que al crear.
     * @param courseCohortId cohorte
     * @return los ajustes vigentes
     */
    @Transactional(readOnly = true)
    public CourseSettingsResponse settingsOf(UUID courseCohortId) {
        return new CourseSettingsResponse(courseCohortId, multipleRoadmapsAllowed(courseCohortId));
    }

    /**
     * Guarda el ajuste de varios roadmaps (T-57.1). Apagarlo no toca los
     * roadmaps ya creados: solo frena crear nuevos.
     * @param courseCohortId cohorte
     * @param multipleRoadmapsAllowed valor nuevo
     * @return los ajustes vigentes
     */
    @Transactional
    public CourseSettingsResponse updateSettings(UUID courseCohortId, boolean multipleRoadmapsAllowed) {
        requireCourseNotArchived(courseCohortId, roadmaps.findAllByCourseCohortId(courseCohortId));
        CourseSettingsEntity current = settings.findById(courseCohortId)
                .orElseGet(() -> new CourseSettingsEntity(courseCohortId));
        current.setMultipleRoadmapsAllowed(multipleRoadmapsAllowed);
        CourseSettingsEntity saved = settings.save(current);
        events.roadmapsChanged(courseCohortId, CourseEventSink.SETTINGS, null);
        return CourseSettingsResponse.from(saved);
    }

    /**
     * Roadmaps vigentes del curso, el principal primero. Los archivados (baja
     * lógica) no aparecen.
     * @param courseCohortId cohorte
     * @return los roadmaps; vacío si el curso no tiene
     */
    @Transactional(readOnly = true)
    public List<RoadmapSummary> list(UUID courseCohortId) {
        return roadmaps.findAllByCourseCohortId(courseCohortId).stream()
                .sorted(LIST_ORDER)
                .map(RoadmapSummary::from)
                .toList();
    }

    /**
     * Roadmaps vigentes que ve el alumno, en el orden de {@link #list}
     * (T-61.2). Sin transacción: puede consultar Courses.
     * @param courseCohortId cohorte
     * @param studentId alumno matriculado
     * @return los roadmaps visibles; vacío si no ve ninguno
     */
    public List<RoadmapSummary> visibleTo(UUID courseCohortId, UUID studentId) {
        return visibility.visibleTo(courseCohortId, studentId).stream()
                .sorted(LIST_ORDER)
                .map(RoadmapSummary::from)
                .toList();
    }

    /**
     * Crea un roadmap en el curso. El primero del curso queda principal; los
     * siguientes, solo con el ajuste de varios roadmaps encendido.
     * @param courseCohortId cohorte
     * @param name nombre pedido
     * @param sectionSource origen de las unidades; null elige COURSE
     * @return el roadmap creado
     */
    @Transactional
    public RoadmapSummary create(UUID courseCohortId, String name, SectionSource sectionSource) {
        RoadmapEntity created = open(courseCohortId, name);
        created.setSectionSource(sectionSource == null ? SectionSource.COURSE : sectionSource);
        return RoadmapSummary.from(roadmaps.saveAndFlush(created));
    }

    /**
     * Alta con las reglas de {@link #create}, devolviendo la entidad: el
     * clonado (T-71.1) le cuelga la copia en la misma transacción.
     * @param courseCohortId cohorte
     * @param name nombre pedido
     * @return el roadmap creado
     */
    @Transactional
    public RoadmapEntity open(UUID courseCohortId, String name) {
        roadmaps.findPrimaryForUpdate(courseCohortId);
        List<RoadmapEntity> current = roadmaps.findAllByCourseCohortId(courseCohortId);
        requireCourseNotArchived(courseCohortId, current);
        if (!current.isEmpty() && !multipleRoadmapsAllowed(courseCohortId)) {
            throw new ApiException(HttpStatus.CONFLICT, "roadmap.multiple-not-allowed", courseCohortId);
        }
        RoadmapEntity created = new RoadmapEntity();
        created.setCourseCohortId(courseCohortId);
        created.setName(requireFreeName(courseCohortId, name, null));
        created.setPrimary(current.isEmpty());
        RoadmapEntity saved = saveChecked(created);
        events.roadmapsChanged(courseCohortId, CourseEventSink.CREATED, saved.getId());
        return saved;
    }

    /**
     * Renombra, cambia el modo de XP o hace principal a un roadmap (T-57.2).
     * Pasar el principal es una sola transacción: el anterior deja de serlo y
     * se vuelca antes de marcar el nuevo, así el índice único de V27 no choca.
     * @param ref roadmap de la ruta, con su curso
     * @param patch cambios; lo que viene null no cambia
     * @return el roadmap editado
     */
    @Transactional
    public RoadmapSummary update(RoadmapRef ref, RoadmapPatch patch) {
        if (Boolean.FALSE.equals(patch.primary())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "roadmap.primary-unset");
        }
        Optional<RoadmapEntity> previousPrimary = roadmaps.findPrimaryForUpdate(ref.courseCohortId());
        RoadmapEntity roadmap = editable(ref);
        RoadmapPrimaryPolicy.requireCompatibleSource(roadmap, patch);
        boolean willBeHidden = patch.hidden() != null ? patch.hidden() : roadmap.isHidden();
        boolean willBePrimary = Boolean.TRUE.equals(patch.primary()) || roadmap.isPrimary();
        if (willBeHidden && willBePrimary) {
            throw new ApiException(HttpStatus.CONFLICT, "roadmap.primary-hidden", roadmap.getId());
        }
        if (patch.hidden() != null) {
            roadmap.setHidden(patch.hidden());
        }
        if (patch.name() != null) {
            roadmap.setName(requireFreeName(roadmap.getCourseCohortId(), patch.name(), roadmap.getId()));
        }
        if (patch.progressScope() != null) {
            roadmap.setProgressScope(patch.progressScope());
        }
        if (patch.rankingOrder() != null) {
            roadmap.setRankingOrder(patch.rankingOrder());
        }
        if (patch.sectionSource() != null) {
            roadmap.setSectionSource(patch.sectionSource());
        }
        if (Boolean.TRUE.equals(patch.primary()) && !roadmap.isPrimary()) {
            previousPrimary.ifPresent(previous -> {
                previous.setPrimary(false);
                saveChecked(previous);
            });
            roadmap.setPrimary(true);
        }
        RoadmapEntity saved = saveChecked(roadmap);
        events.roadmapsChanged(ref.courseCohortId(), CourseEventSink.UPDATED, saved.getId());
        return RoadmapSummary.from(saved);
    }

    /**
     * Archiva un roadmap (T-57.2): baja lógica del roadmap, sus unidades y sus
     * nodos, que dejan de verse. El progreso de los alumnos (XP, completados,
     * lecturas, desbloqueos, matrícula) no se toca (DEC-005). No se desarchiva.
     * Courses se consulta antes de abrir la transacción de escritura.
     * @param ref roadmap de la ruta, con su curso
     */
    public void archive(RoadmapRef ref) {
        List<CourseGroup> groups = courseGroups.groupsOf(ref.courseCohortId());
        transactions.executeWithoutResult(status -> archiveLocked(ref, groups));
    }

    /**
     * Archiva con bloqueo y valida la cobertura en una transacción.
     * @param ref roadmap de la ruta
     * @param groups comisiones vigentes consultadas antes de abrir la transacción
     */
    private void archiveLocked(RoadmapRef ref, List<CourseGroup> groups) {
        roadmaps.findPrimaryForUpdate(ref.courseCohortId());
        RoadmapEntity roadmap = editable(ref);
        if (roadmap.isPrimary()) {
            throw new ApiException(HttpStatus.CONFLICT, "roadmap.primary-archive", roadmap.getId());
        }
        Set<UUID> previouslyUncovered = uncoveredGroups(ref.courseCohortId(), groups, null);
        requireNoNewUncovered(ref.courseCohortId(), groups, roadmap.getId(), previouslyUncovered);
        for (SectionEntity section : sections.findByRoadmapOrderBySortOrderAsc(roadmap)) {
            List<UUID> nodeIds = section.getNodes().stream().map(NodeEntity::getId).toList();
            section.getNodes().forEach(NodeEntity::softDelete);
            // Sin desarchivar: sus insignias de nodo ya no se pueden ganar.
            if (!nodeIds.isEmpty()) {
                badges.findByNodeIdIn(nodeIds).forEach(BadgeEntity::softDelete);
            }
            section.softDelete();
        }
        roadmap.softDelete();
        events.roadmapsChanged(ref.courseCohortId(), CourseEventSink.ARCHIVED, roadmap.getId());
        events.badgesChanged(ref.courseCohortId(), CourseEventSink.CATALOG, null, null);
    }

    /**
     * Comisiones que ven un roadmap, o todos (T-61.1): reemplaza la asignación
     * entera. Courses se consulta sin transacción: si tarda, no retiene la base.
     * @param ref roadmap de la ruta, con su curso
     * @param all true: lo ven todos; descarta las comisiones guardadas
     * @param groupIds comisiones del curso en Courses; null = ninguna
     * @return el roadmap con su asignación nueva
     */
    public RoadmapSummary assignGroups(RoadmapRef ref, boolean all, List<UUID> groupIds) {
        Set<UUID> requested = groupIds == null ? Set.of() : new LinkedHashSet<>(groupIds);
        if (!all && requested.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "roadmap.groups-required");
        }
        List<CourseGroup> groups = courseGroups.groupsOf(ref.courseCohortId());
        if (!all) {
            requireGroupsOfCourse(groups, requested);
        }
        return transactions.execute(status -> saveGroups(ref, all, requested, groups));
    }

    /**
     * Guarda la asignación ya validada, con los bloqueos de toda gestión.
     * @param ref roadmap de la ruta, con su curso
     * @param all true: lo ven todos
     * @param requested comisiones validadas contra Courses
     * @param groups comisiones vigentes recibidas de Courses
     * @return el roadmap con su asignación nueva
     */
    private RoadmapSummary saveGroups(RoadmapRef ref, boolean all, Set<UUID> requested, List<CourseGroup> groups) {
        roadmaps.findPrimaryForUpdate(ref.courseCohortId());
        RoadmapEntity roadmap = editable(ref);
        Set<UUID> previouslyUncovered = uncoveredGroups(ref.courseCohortId(), groups, null);
        roadmap.setVisibleToAll(all);
        roadmap.getGroupIds().clear();
        if (!all) {
            roadmap.getGroupIds().addAll(requested);
        }
        requireNoNewUncovered(ref.courseCohortId(), groups, null, previouslyUncovered);
        RoadmapEntity saved = saveChecked(roadmap);
        events.roadmapsChanged(ref.courseCohortId(), CourseEventSink.VISIBILITY, saved.getId());
        return RoadmapSummary.from(saved);
    }

    /**
     * Exige que cada comisión pedida exista en el curso según Courses.
     * @param groups comisiones activas del curso informadas por Courses
     * @param requested comisiones pedidas
     */
    private void requireGroupsOfCourse(List<CourseGroup> groups, Set<UUID> requested) {
        Set<UUID> known = groups.stream()
                .map(CourseGroup::id)
                .collect(Collectors.toSet());
        requested.stream()
                .filter(groupId -> !known.contains(groupId))
                .findFirst()
                .ifPresent(unknown -> {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "roadmap.group-unknown", unknown);
                });
    }

    /**
     * Rechaza solo las comisiones que pierden su último roadmap visible; las que
     * ya estaban descubiertas no impiden corregir otras asignaciones.
     * @param courseCohortId cohorte
     * @param groups comisiones activas informadas por Courses
     * @param excludedRoadmapId roadmap a archivar; null al validar una asignación
     * @param previouslyUncovered comisiones descubiertas antes del cambio
     */
    private void requireNoNewUncovered(UUID courseCohortId, List<CourseGroup> groups,
                                       UUID excludedRoadmapId, Set<UUID> previouslyUncovered) {
        Set<UUID> newlyUncovered = uncoveredGroups(courseCohortId, groups, excludedRoadmapId);
        newlyUncovered.removeAll(previouslyUncovered);
        if (!newlyUncovered.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "roadmap.group-uncovered", newlyUncovered);
        }
    }

    private Set<UUID> uncoveredGroups(UUID courseCohortId, List<CourseGroup> groups, UUID excludedRoadmapId) {
        if (groups.isEmpty()) {
            return new LinkedHashSet<>();
        }
        Set<UUID> uncovered = groups.stream().map(CourseGroup::id)
                .sorted(Comparator.comparing(UUID::toString))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        roadmaps.findWithGroupsByCourseCohortId(courseCohortId).stream()
                .filter(roadmap -> !roadmap.isArchived())
                .filter(roadmap -> excludedRoadmapId == null || !excludedRoadmapId.equals(roadmap.getId()))
                .filter(roadmap -> roadmap.isVisibleToAll() || !java.util.Collections.disjoint(
                        roadmap.getGroupIds(), uncovered))
                .forEach(roadmap -> {
                    if (roadmap.isVisibleToAll()) {
                        uncovered.clear();
                    } else {
                        uncovered.removeAll(roadmap.getGroupIds());
                    }
                });
        return uncovered;
    }

    /**
     * Roadmap vigente, con bloqueo, de un curso que no está archivado.
     * @param ref roadmap de la ruta
     * @return el roadmap
     */
    private RoadmapEntity editable(RoadmapRef ref) {
        RoadmapEntity roadmap = roadmaps.findByIdForUpdate(ref.requireRoadmapId()).orElseThrow(ref::notFound);
        requireCourseNotArchived(roadmap.getCourseCohortId(), List.of(roadmap));
        return roadmap;
    }

    /**
     * Nombre sin espacios de más, exigiendo que esté libre en el curso.
     * @param courseCohortId cohorte
     * @param name nombre pedido
     * @param excludedId roadmap que se renombra; null al crear
     * @return el nombre a guardar
     */
    private String requireFreeName(UUID courseCohortId, String name, UUID excludedId) {
        String cleanName = name == null ? "" : name.strip();
        if (cleanName.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "roadmap.name-required");
        }
        if (roadmaps.existsNameInCourse(courseCohortId, cleanName, excludedId)) {
            throw new ApiException(HttpStatus.CONFLICT, "roadmap.name-taken", cleanName);
        }
        return cleanName;
    }

    /**
     * Guarda y vuelca ya: si un pedido simultáneo dejó el mismo nombre u otro
     * principal, los índices únicos de V27/V45 lo frenan con 409.
     * @param roadmap roadmap a guardar
     * @return el roadmap guardado
     */
    private RoadmapEntity saveChecked(RoadmapEntity roadmap) {
        try {
            return roadmaps.saveAndFlush(roadmap);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, e, "roadmap.conflict", roadmap.getCourseCohortId());
        }
    }

    /**
     * Curso archivado en Courses: todos sus roadmaps quedan de solo lectura.
     * @param courseCohortId cohorte
     * @param current roadmaps vigentes del curso
     */
    static void requireCourseNotArchived(UUID courseCohortId, List<RoadmapEntity> current) {
        if (current.stream().anyMatch(RoadmapEntity::isArchived)) {
            throw new ApiException(HttpStatus.CONFLICT, "course.archived", courseCohortId);
        }
    }

    private boolean multipleRoadmapsAllowed(UUID courseCohortId) {
        return settings.findById(courseCohortId).map(CourseSettingsEntity::isMultipleRoadmapsAllowed).orElse(false);
    }
}
