package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.courses.CourseSection;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphValidation;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.models.SectionSource;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Reconciles Course Sections into roadmap units without replacing graph data.
 * Validation, legacy adoption and updates stay together in one transaction.
 */
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
@Service
@RequiredArgsConstructor
@Slf4j
public class CourseSectionsReconciliationService {

    /** Only one legacy unit, or manual zone, may match a Courses section. */
    private static final int MAX_LEGACY_MATCHES = 1;

    /** Roadmaps, including the lock used to serialize reconciliation per cohort. */
    private final RoadmapRepository roadmaps;

    /** Active roadmap sections. */
    private final SectionRepository sections;

    /** Active nodes, to give them up and back with their unit (HU-17). */
    private final NodeRepository nodes;

    /** Prerequisite edges, to give them up and back with the node (HU-17). */
    private final NodePrerequisiteRepository edges;

    /** Unit prerequisite edges, to give them up and back with the unit. */
    private final SectionPrerequisiteRepository sectionEdges;

    /** Inicio y fin de cada unidad nueva (HU-64, T-64.1). */
    private final BoundaryNodeService boundaryNodes;

    /**
     * Rejects writes to an archived cohort before making a remote Courses call.
     * @param courseCohortId Courses cohort
     */
    @Transactional(readOnly = true)
    public void assertNotArchived(UUID courseCohortId) {
        roadmaps.findByCourseCohortIdAndPrimaryTrue(courseCohortId)
                .filter(RoadmapEntity::isArchived)
                .ifPresent(roadmap -> {
                    throw new ApiException(HttpStatus.CONFLICT, "course.archived", courseCohortId);
                });
    }

    /**
     * Adds missing units and renames linked units for a complete Courses catalog.
     * Units whose section is no longer active in Courses are given up logically
     * (HU-17); units whose section comes back are reactivated, never duplicated.
     * Reconciles every roadmap of the cohort that mirrors Courses sections
     * ({@code section_source = COURSE}, T-19.3) and leaves the roadmaps with their
     * own sections untouched. Remote calls must finish before invoking this
     * transactional method.
     * @param courseCohortId Courses cohort
     * @param courseSections complete active Courses catalog
     * @return reconciliation counts summed over the COURSE roadmaps
     */
    @Transactional
    public ReconciliationResult reconcile(UUID courseCohortId, List<CourseSection> courseSections) {
        // Las raíces son unidades; las subsecciones, zonas dentro de su unidad o de
        // otra zona (HU-58), con posiciones relativas a su padre: van aparte.
        List<CourseSection> units = courseSections == null ? null : courseSections.stream()
                .filter(section -> section == null || !section.isSubsection())
                .toList();
        List<CourseSection> zones = courseSections == null ? List.of() : courseSections.stream()
                .filter(section -> section != null && section.isSubsection())
                .toList();
        Map<UUID, String> requestedNames = normalizedNames(units);
        Map<UUID, Integer> requestedOrder = normalizedOrder(units);
        Map<UUID, Boolean> requestedVisibility = normalizedVisibility(units);
        ReconciliationResult total = ReconciliationResult.empty();
        for (RoadmapEntity roadmap : courseRoadmapsToSync(courseCohortId, units)) {
            total = total.plus(reconcileRoadmap(roadmap, requestedNames, requestedOrder,
                    requestedVisibility, units.isEmpty()));
            // Un catálogo vacío nunca da de baja nada (T-36.7), tampoco zonas
            if (!units.isEmpty()) {
                total = total.plus(reconcileZones(roadmap, zones));
            }
        }
        return total;
    }

    /**
     * Roadmaps de la cohorte que el sync debe tocar: los que espejan las secciones
     * de Courses y no están archivados (T-19.3). Si la cohorte todavía no tiene
     * ningún roadmap, crea el principal (HT-17); si tiene roadmaps pero todos con
     * secciones propias, no hay nada que sincronizar.
     * @param courseCohortId Courses cohort
     * @param courseSections catálogo activo de Courses
     * @return los roadmaps COURSE a reconciliar; vacío si no hay ninguno que tocar
     */
    private List<RoadmapEntity> courseRoadmapsToSync(UUID courseCohortId, List<CourseSection> courseSections) {
        List<RoadmapEntity> course = roadmaps.findAllByCourseCohortIdAndSectionSourceAndArchivedFalseOrderByIdAsc(
                courseCohortId, SectionSource.COURSE);
        if (!course.isEmpty()) {
            return course;
        }
        if (roadmaps.findAllByCourseCohortId(courseCohortId).isEmpty()) {
            if (courseSections.isEmpty()) {
                throw new ApiException(HttpStatus.NOT_FOUND, "roadmap.not-found", courseCohortId);
            }
            return List.of(createRoadmap(courseCohortId));
        }
        return List.of();
    }

    /**
     * Reconcilia un roadmap concreto contra el catálogo de Courses (ver
     * {@link #reconcile}).
     * @param roadmap roadmap COURSE a reconciliar
     * @param requestedNames nombres pedidos por id de sección
     * @param requestedOrder orden pedido por id de sección
     * @param requestedVisibility visibilidad pedida por id de sección
     * @param emptyCatalog true si Courses no devolvió ninguna sección activa
     * @return conteos de la reconciliación del roadmap
     */
    private ReconciliationResult reconcileRoadmap(RoadmapEntity roadmap,
            Map<UUID, String> requestedNames, Map<UUID, Integer> requestedOrder,
            Map<UUID, Boolean> requestedVisibility, boolean emptyCatalog) {
        roadmaps.findByIdForUpdate(roadmap.getId());

        // Las unidades, sin sus zonas: una zona anclada a Courses no está entre las
        // raíces pedidas y no debe darse de baja por eso (la reconcilian aparte).
        List<SectionEntity> current = units(sections.findByRoadmapOrderBySortOrderAsc(roadmap));
        int reactivated = reactivateRequested(roadmap, requestedNames, current);
        if (reactivated > 0) {
            current = units(sections.findByRoadmapOrderBySortOrderAsc(roadmap));
        }
        int legacyLinked = linkLegacySections(requestedNames, requestedOrder, current);
        Map<UUID, SectionEntity> linked = linkedSections(current);
        Set<String> occupiedNames = new HashSet<>();
        // Los nombres de las zonas también cuentan: una unidad nueva no repite el de una zona
        sections.findByRoadmapOrderBySortOrderAsc(roadmap).stream()
                .filter(section -> section.getCourseSectionId() == null
                        || !requestedNames.containsKey(section.getCourseSectionId()))
                .map(SectionEntity::getName)
                .map(name -> name.toLowerCase(Locale.ROOT))
                .forEach(occupiedNames::add);

        int created = 0;
        int renamed = 0;
        int reordered = 0;
        int unchanged = 0;
        for (Map.Entry<UUID, String> item : requestedNames.entrySet()) {
            SectionEntity section = linked.get(item.getKey());
            String name = uniqueName(item.getValue(), occupiedNames);
            occupiedNames.add(name.toLowerCase(Locale.ROOT));
            int sortOrder = requestedOrder.get(item.getKey());
            boolean visible = requestedVisibility.getOrDefault(item.getKey(), true);
            if (section == null) {
                boundaryNodes.addTo(sections.save(newSection(roadmap, item.getKey(), name, sortOrder, visible)));
                created++;
            } else {
                SectionChange change = updateLinkedSection(section, name, sortOrder, visible);
                renamed += change.renamed();
                reordered += change.reordered();
                unchanged += change.unchanged();
            }
        }
        int removed = deactivateMissing(current, requestedNames, emptyCatalog);
        return new ReconciliationResult(created, legacyLinked, renamed, reordered, unchanged, removed, reactivated);
    }

    private static List<SectionEntity> units(List<SectionEntity> sectionsOfRoadmap) {
        return sectionsOfRoadmap.stream().filter(section -> !section.isSubsection()).toList();
    }

    /**
     * Zonas que espejan las subsecciones de Courses (HU-58), de padres a hijos:
     * cada una cuelga de la unidad o zona que espeja a su padre. Reactiva, adopta
     * una zona hecha a mano con el mismo nombre bajo el mismo padre, crea,
     * renombra, reordena, oculta y da de baja las que ya no están. Las zonas
     * propias del roadmap no se tocan.
     * @param roadmap roadmap COURSE con sus unidades ya reconciliadas
     * @param requested subsecciones activas de Courses
     * @return conteos de las zonas
     */
    private ReconciliationResult reconcileZones(RoadmapEntity roadmap, List<CourseSection> requested) {
        Map<UUID, CourseSection> byId = new LinkedHashMap<>();
        for (CourseSection zone : requested) {
            if (zone.id() == null || byId.putIfAbsent(zone.id(), zone) != null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "course.section-duplicate", zone.id());
            }
        }
        List<SectionEntity> all = sections.findByRoadmapOrderBySortOrderAsc(roadmap);
        Map<UUID, SectionEntity> linked = linkedSections(all);
        ZoneCounts counts = new ZoneCounts();
        for (CourseSection zone : parentsFirst(byId)) {
            // Sin su padre en el roadmap (por ejemplo, una raíz que no se pudo traer) no hay dónde colgarla
            SectionEntity parent = linked.get(zone.parentId());
            SectionEntity section = parent == null ? null : linkedZone(roadmap, zone, parent, linked, counts);
            if (section != null) {
                linked.put(zone.id(), section);
            }
        }
        List<SectionEntity> active = new ArrayList<>(all);
        active.addAll(counts.restored);
        counts.removed = deactivateMissingZones(active, byId.keySet());
        return counts.toResult();
    }

    // Las subsecciones pedidas, ordenadas para que cada padre llegue antes que sus hijas
    private static List<CourseSection> parentsFirst(Map<UUID, CourseSection> byId) {
        Map<UUID, Integer> depths = new HashMap<>();
        for (CourseSection zone : byId.values()) {
            int depth = 0;
            for (CourseSection at = zone; at != null && depth <= byId.size(); at = byId.get(at.parentId())) {
                depth++;
            }
            depths.put(zone.id(), depth);
        }
        return byId.values().stream().sorted(Comparator.comparingInt(zone -> depths.get(zone.id()))).toList();
    }

    private SectionEntity linkedZone(RoadmapEntity roadmap, CourseSection zone, SectionEntity parent,
                                     Map<UUID, SectionEntity> linked, ZoneCounts counts) {
        String name = fit(zone.title().trim());
        // El largo no se limita (Courses lo decide): solo se descarta un título vacío.
        if (name.isBlank()) {
            log.warn("Courses subsection {} has a blank title: not synced", zone.id());
            return null;
        }
        int sortOrder = zone.orderIndex() == Integer.MAX_VALUE
                ? parent.getSubsections().size() + 1 : zone.orderIndex() + 1;
        SectionEntity section = linked.get(zone.id());
        if (section == null) {
            section = reactivatedZone(roadmap, zone.id(), parent, linked, counts);
        }
        if (section == null) {
            section = adoptedZone(zone.id(), parent, name, counts);
        }
        if (section == null) {
            return createdZone(roadmap, zone, parent, name, sortOrder, counts);
        }
        if (!isChildOf(section, parent)) {
            // El padre de una zona no cambia después del alta (S7): la que se movió en Courses queda donde está
            log.warn("Courses subsection {} moved to another section: its zone stays where it is", zone.id());
            return section;
        }
        counts.add(updateLinkedSection(section, uniqueAmongSiblings(name, parent, section), sortOrder,
                zone.visible()));
        return section;
    }

    private SectionEntity reactivatedZone(RoadmapEntity roadmap, UUID courseSectionId, SectionEntity parent,
                                          Map<UUID, SectionEntity> linked, ZoneCounts counts) {
        List<SectionEntity> deleted = sections.findDeletedByRoadmapAndCourseSectionId(roadmap.getId(), courseSectionId);
        if (deleted.isEmpty() || !isChildOf(deleted.get(0), parent)) {
            return null;
        }
        SectionEntity zone = deleted.get(0);
        // Sus zonas vuelven con ella: quedan enlazadas, para no crearlas de nuevo cuando les toque
        // (chocarían con la que volvió), y a la vista de la baja, por si Courses ya no las tiene
        List<SectionEntity> restored = restoreSectionTree(zone);
        restored.stream()
                .filter(section -> section.getCourseSectionId() != null)
                .forEach(section -> linked.putIfAbsent(section.getCourseSectionId(), section));
        counts.restored.addAll(restored);
        parent.getSubsections().add(zone);
        counts.reactivated++;
        return zone;
    }

    // Una zona hecha a mano con el mismo nombre bajo el mismo padre pasa a espejar la subsección
    private static SectionEntity adoptedZone(UUID courseSectionId, SectionEntity parent, String name,
                                             ZoneCounts counts) {
        List<SectionEntity> candidates = parent.getSubsections().stream()
                .filter(zone -> zone.getCourseSectionId() == null && zone.getName().trim().equalsIgnoreCase(name))
                .toList();
        if (candidates.size() != MAX_LEGACY_MATCHES) {
            return null;
        }
        candidates.get(0).setCourseSectionId(courseSectionId);
        counts.linked++;
        return candidates.get(0);
    }

    private SectionEntity createdZone(RoadmapEntity roadmap, CourseSection zone, SectionEntity parent, String name,
                                      int sortOrder, ZoneCounts counts) {
        if (parent.depth() >= SubsectionGuard.MAX_DEPTH) {
            log.warn("Courses subsection {} is deeper than a zone can be: not synced", zone.id());
            return null;
        }
        SectionEntity section = newSection(roadmap, zone.id(), uniqueAmongSiblings(name, parent, null), sortOrder,
                zone.visible());
        section.setParentSection(parent);
        SectionEntity saved = sections.save(section);
        parent.getSubsections().add(saved);
        counts.created++;
        return saved;
    }

    // El nombre, distinto del de sus hermanas: dos zonas iguales en un mismo lugar no se distinguen
    private String uniqueAmongSiblings(String name, SectionEntity parent, SectionEntity self) {
        Set<String> occupied = new HashSet<>();
        parent.getSubsections().stream()
                .filter(zone -> !Objects.equals(zone, self))
                .map(zone -> zone.getName().toLowerCase(Locale.ROOT))
                .forEach(occupied::add);
        return uniqueName(name, occupied);
    }

    private static boolean isChildOf(SectionEntity zone, SectionEntity parent) {
        return zone.getParentSection() != null && zone.getParentSection().getId().equals(parent.getId());
    }

    // Da de baja las zonas ancladas a una subsección que Courses ya no tiene, con su árbol
    private int deactivateMissingZones(List<SectionEntity> sectionsOfRoadmap, Set<UUID> requested) {
        int removed = 0;
        for (SectionEntity section : sectionsOfRoadmap) {
            UUID courseSectionId = section.getCourseSectionId();
            if (section.isSubsection() && courseSectionId != null && section.getDeletedAt() == null
                    && !requested.contains(courseSectionId)) {
                deactivateSectionTree(section);
                removed++;
            }
        }
        return removed;
    }

    /**
     * Reflects the Courses activity order in the linked nodes' {@code sort_order}
     * (T-10.1 §3.5): only nodes linked to the activity (same {@code content_id}
     * or {@code challenge_id}) move, and only within the activity's section.
     * Remote calls must finish before invoking this transactional method.
     * @param courseCohortId Courses cohort
     * @param activities active activities returned by Courses, with order and section
     * @return how many nodes changed position
     */
    @Transactional
    public int reorderNodesFromActivities(UUID courseCohortId, List<CourseMaterial> activities) {
        if (activities == null || activities.isEmpty()) {
            return 0;
        }
        int changed = 0;
        for (RoadmapEntity roadmap : roadmaps.findAllByCourseCohortIdAndSectionSourceAndArchivedFalseOrderByIdAsc(
                courseCohortId, SectionSource.COURSE)) {
            changed += reorderRoadmapNodes(roadmap, activities);
        }
        return changed;
    }

    private int reorderRoadmapNodes(RoadmapEntity roadmap, List<CourseMaterial> activities) {
        roadmaps.findByIdForUpdate(roadmap.getId());
        Map<UUID, SectionEntity> byCourseSection = sections.findByRoadmapOrderBySortOrderAsc(roadmap).stream()
                .filter(section -> section.getCourseSectionId() != null)
                .collect(Collectors.toMap(SectionEntity::getCourseSectionId, section -> section, (first, ignored) -> first));
        int changed = 0;
        for (CourseMaterial activity : activities) {
            SectionEntity section = activity == null || activity.courseSectionId() == null
                    ? null : byCourseSection.get(activity.courseSectionId());
            if (section == null || activity.contentId() == null || activity.orderIndex() == null
                    || activity.orderIndex() == Integer.MAX_VALUE) {
                continue;
            }
            changed += applyActivityOrder(section, activity);
        }
        return changed;
    }

    private int applyActivityOrder(SectionEntity section, CourseMaterial activity) {
        int target = activity.orderIndex() + 1;
        int changed = 0;
        for (NodeEntity node : nodes.findBySectionOrderBySortOrderAsc(section)) {
            if (!isLinkedToActivity(node, activity.contentId()) || node.getSortOrder() == target) {
                continue;
            }
            node.setSortOrder(target);
            changed++;
        }
        return changed;
    }

    private static boolean isLinkedToActivity(NodeEntity node, UUID activityId) {
        return activityId.equals(node.getContentId()) || activityId.equals(node.getChallengeId());
    }

    /**
     * Gives a unit and its nodes back to Courses if its section reappears,
     * instead of creating a new one (HU-17). Only a unit that is not already
     * active and was previously given up for the same section is restored.
     * @param roadmap roadmap being reconciled
     * @param requestedNames active sections of Courses by id
     * @param current active units before reactivation
     * @return how many units were reactivated
     */
    private int reactivateRequested(RoadmapEntity roadmap, Map<UUID, String> requestedNames,
                                    List<SectionEntity> current) {
        Set<UUID> linked = current.stream()
                .map(SectionEntity::getCourseSectionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        int reactivated = 0;
        for (UUID courseSectionId : requestedNames.keySet()) {
            if (linked.contains(courseSectionId)) {
                continue;
            }
            List<SectionEntity> deleted =
                    sections.findDeletedByRoadmapAndCourseSectionId(roadmap.getId(), courseSectionId);
            if (!deleted.isEmpty()) {
                restoreSectionTree(deleted.get(0));
                reactivated++;
            }
        }
        return reactivated;
    }

    // Devuelve la sección y las zonas que volvieron con ella, a cualquier profundidad
    private List<SectionEntity> restoreSectionTree(SectionEntity section) {
        List<UUID> nodeIds = new ArrayList<>();
        List<SectionEntity> restored = restoreSectionTree(section, nodeIds);
        // La consulta nativa debe ver la restauración de ambos extremos en la base.
        sections.flush();
        if (!nodeIds.isEmpty()) {
            // Una recuperación no tiene prerrequisitos propios: su arista vieja no vuelve con la unidad.
            // Los dueños se leen de una vez y también dados de baja: pueden estar fuera en otra unidad.
            List<NodePrerequisiteEntity> restorable = edges.findRestorableTouching(nodeIds);
            Set<UUID> owners = restorable.stream().map(NodePrerequisiteEntity::getNodeId)
                    .collect(Collectors.toSet());
            Set<UUID> recoveries = owners.isEmpty() ? Set.of()
                    : nodes.findRecoveryIdsIncludingDeleted(owners).stream()
                            .map(UUID::fromString)
                            .collect(Collectors.toSet());
            restorable.stream()
                    .filter(edge -> !recoveries.contains(edge.getNodeId()))
                    .forEach(NodePrerequisiteEntity::softRestore);
        }
        sectionEdges.findRestorableTouching(restored.stream().map(SectionEntity::getId).toList())
                .forEach(SectionPrerequisiteEntity::softRestore);
        return restored;
    }

    private List<SectionEntity> restoreSectionTree(SectionEntity section, List<UUID> nodeIds) {
        Instant deletedAt = section.getDeletedAt();
        List<SectionEntity> zones = sections.findDeletedSubsectionsSince(section.getId(), deletedAt).stream()
                .filter(zone -> Objects.equals(deletedAt, zone.getDeletedAt())).toList();
        List<NodeEntity> deletedNodes = nodes.findDeletedBySectionId(section.getId()).stream()
                .filter(node -> Objects.equals(deletedAt, node.getDeletedAt())).toList();
        nodeIds.addAll(deletedNodes.stream().map(NodeEntity::getId).toList());
        deletedNodes.forEach(NodeEntity::softRestore);
        section.softRestore();
        List<SectionEntity> restored = new ArrayList<>(List.of(section));
        zones.forEach(zone -> restored.addAll(restoreSectionTree(zone, nodeIds)));
        return restored;
    }

    /**
     * Gives up logically the linked units whose section disappeared or was
     * inactivated in Courses. An empty catalog never mass-deletes (T-36.7):
     * it is ambiguous and would leave the cohort without a roadmap.
     * @param active units currently active after reactivation
     * @param requestedNames sections active in Courses
     * @param emptyCatalog true when Courses returned no active sections at all
     * @return how many units were given up
     */
    private int deactivateMissing(List<SectionEntity> active, Map<UUID, String> requestedNames, boolean emptyCatalog) {
        if (emptyCatalog) {
            if (!active.isEmpty()) {
                log.warn("Courses returned an empty section catalog: no unit is given up for safety");
            }
            return 0;
        }
        int removed = 0;
        for (SectionEntity section : active) {
            UUID courseSectionId = section.getCourseSectionId();
            if (courseSectionId != null && !requestedNames.containsKey(courseSectionId)) {
                deactivateSectionTree(section);
                removed++;
            }
        }
        return removed;
    }

    private void deactivateSectionTree(SectionEntity section) {
        deactivateSectionTree(section, Instant.now().truncatedTo(ChronoUnit.MICROS));
    }

    private void deactivateSectionTree(SectionEntity section, Instant deletedAt) {
        List<NodeEntity> activeNodes = section.getNodes();
        List<UUID> nodeIds = activeNodes.stream().map(NodeEntity::getId).toList();
        if (!nodeIds.isEmpty()) {
            edges.findActiveTouching(nodeIds)
                    .forEach(edge -> edge.softDeleteWithSection(section.getId(), deletedAt));
        }
        sectionEdges.findActiveTouching(List.of(section.getId()))
                .forEach(edge -> edge.softDeleteWithSection(section.getId(), deletedAt));
        activeNodes.forEach(node -> node.softDelete(deletedAt));
        section.softDelete(deletedAt);
        // Las zonas creadas a mano no tienen sección en Courses, pero sin su
        // unidad quedarían colgando (T-58.2): se van con ella, después de ella.
        section.getSubsections().forEach(zone -> deactivateSectionTree(zone, deletedAt));
    }

    /**
     * Da de baja lógica las aristas de prerrequisito que el sync detectó fuera
     * del alcance de visibilidad del nodo que las exige (regla (c), HU-17/HU-36).
     * Conserva el historial (RF-NFR-01) y es idempotente: repetir el sync no
     * vuelve a tocarlas porque ya no están vigentes.
     * @param edgeIds aristas a dar de baja
     * @return cuántas aristas se dieron de baja
     */
    @Transactional
    public int giveUpPrerequisites(Collection<UUID> edgeIds) {
        if (edgeIds == null || edgeIds.isEmpty()) {
            return 0;
        }
        List<NodePrerequisiteEntity> found = edges.findAllById(edgeIds);
        found.forEach(NodePrerequisiteEntity::softDelete);
        return found.size();
    }

    private SectionChange updateLinkedSection(SectionEntity section, String name, int sortOrder, boolean visible) {
        int renamed = 0;
        int reordered = 0;
        int rehidden = 0;
        if (!section.getName().equals(name)) {
            section.setName(name);
            renamed++;
        }
        if (section.getSortOrder() != sortOrder) {
            section.setSortOrder(sortOrder);
            reordered++;
        }
        if (section.isVisible() != visible) {
            section.setVisible(visible);
            rehidden++;
        }
        int unchanged = renamed == 0 && reordered == 0 && rehidden == 0 ? 1 : 0;
        return new SectionChange(renamed, reordered, unchanged);
    }

    private int linkLegacySections(Map<UUID, String> requestedNames, Map<UUID, Integer> requestedOrder,
                                   List<SectionEntity> current) {
        Map<Integer, List<SectionEntity>> unlinkedByOrder = new HashMap<>();
        // Una zona nunca se ancla a una unidad de Courses por nombre y posición: su
        // posición es relativa a sus hermanas. Las zonas se enlazan aparte (HU-58).
        current.stream()
                .filter(section -> section.getCourseSectionId() == null && !section.isSubsection())
                .forEach(section -> unlinkedByOrder.computeIfAbsent(section.getSortOrder(), ignored -> new ArrayList<>())
                        .add(section));
        Set<UUID> alreadyLinked = current.stream()
                .map(SectionEntity::getCourseSectionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<String> occupiedNames = new HashSet<>();
        Map<UUID, SectionEntity> matches = new LinkedHashMap<>();
        for (Map.Entry<UUID, String> item : requestedNames.entrySet()) {
            if (alreadyLinked.contains(item.getKey())) {
                continue;
            }
            String expectedName = uniqueName(item.getValue(), occupiedNames);
            occupiedNames.add(expectedName.toLowerCase(Locale.ROOT));
            List<SectionEntity> candidates = unlinkedByOrder.getOrDefault(
                    requestedOrder.get(item.getKey()), List.of()).stream()
                    .filter(section -> section.getName().trim().equalsIgnoreCase(expectedName))
                    .toList();
            if (candidates.size() > MAX_LEGACY_MATCHES) {
                throw new ApiException(HttpStatus.CONFLICT, "course.sections-legacy-roadmap-ambiguous",
                        requestedOrder.get(item.getKey()), expectedName);
            }
            if (!candidates.isEmpty()) {
                matches.put(item.getKey(), candidates.get(0));
            }
        }
        matches.forEach((courseSectionId, section) -> section.setCourseSectionId(courseSectionId));
        return matches.size();
    }

    private SectionEntity newSection(RoadmapEntity roadmap, UUID courseSectionId, String name, int sortOrder,
                                     boolean visible) {
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setCourseSectionId(courseSectionId);
        section.setName(name);
        section.setSortOrder(sortOrder);
        section.setVisible(visible);
        return section;
    }

    private RoadmapEntity createRoadmap(UUID courseCohortId) {
        // Solo se llama cuando la cohorte no tiene principal: es el primero del curso (HT-17).
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseCohortId);
        roadmap.setPrimary(true);
        roadmap.setName(RoadmapEntity.PRIMARY_NAME);
        return roadmaps.save(roadmap);
    }

    private Map<UUID, SectionEntity> linkedSections(List<SectionEntity> current) {
        Map<UUID, SectionEntity> linked = new HashMap<>();
        for (SectionEntity section : current) {
            UUID courseSectionId = section.getCourseSectionId();
            if (courseSectionId != null && linked.put(courseSectionId, section) != null) {
                throw new ApiException(HttpStatus.CONFLICT, "course.section-link-duplicate", courseSectionId);
            }
        }
        return linked;
    }

    private Map<UUID, String> normalizedNames(List<CourseSection> courseSections) {
        if (courseSections == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "course.sections-required");
        }
        Map<UUID, String> names = new LinkedHashMap<>();
        for (CourseSection section : courseSections) {
            if (section == null || section.id() == null || section.title() == null || section.title().isBlank()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "course.section-invalid");
            }
            if (names.putIfAbsent(section.id(), fit(section.title().trim())) != null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "course.section-duplicate", section.id());
            }
        }
        return names;
    }

    /**
     * Visibilidad pedida por Courses, por id de sección. Una sección ausente se
     * trata como visible: ocultar es una decisión explícita del docente.
     * @param courseSections catálogo activo de Courses
     * @return visibilidad por id de sección
     */
    private Map<UUID, Boolean> normalizedVisibility(List<CourseSection> courseSections) {
        Map<UUID, Boolean> visibility = new HashMap<>();
        for (CourseSection section : courseSections) {
            visibility.put(section.id(), section.visible());
        }
        return visibility;
    }

    private Map<UUID, Integer> normalizedOrder(List<CourseSection> courseSections) {
        Map<UUID, Integer> order = new LinkedHashMap<>();
        Set<Integer> positions = new HashSet<>();
        for (CourseSection section : courseSections) {
            if (section.orderIndex() < 0 || section.orderIndex() == Integer.MAX_VALUE
                    || !positions.add(section.orderIndex())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "course.section-order-invalid",
                        section.title(), section.orderIndex());
            }
            order.put(section.id(), section.orderIndex() + 1);
        }
        return order;
    }

    // El nombre es el de Courses: solo se asegura que no se repita en el roadmap.
    private String uniqueName(String base, Set<String> occupiedNames) {
        String candidate = base;
        for (int copy = 2; occupiedNames.contains(candidate.toLowerCase(Locale.ROOT)); copy++) {
            String suffix = " (" + copy + ")";
            candidate = fit(base, GraphValidation.NAME_MAX_LENGTH - suffix.length()) + suffix;
        }
        return candidate;
    }

    private String fit(String title) {
        return fit(title, GraphValidation.NAME_MAX_LENGTH);
    }

    private String fit(String title, int maxLength) {
        return title.length() <= maxLength ? title : title.substring(0, maxLength).trim();
    }

    /**
     * Counts of creates, legacy links, renames, reorderings, unchanged units,
     * units given up logically and units reactivated from a previous baja.
     * @param created number created
     * @param linked legacy sections linked to Courses
     * @param renamed number renamed
     * @param reordered number reordered
     * @param unchanged number unchanged
     * @param removed number given up when their section disappeared
     * @param reactivated number restored when their section came back
     */
    public record ReconciliationResult(int created, int linked, int renamed, int reordered, int unchanged,
                                       int removed, int reactivated) {

        /** Resultado neutro, para sumar la reconciliación de varios roadmaps (T-19.3).
         * @return un resultado en cero
         */
        public static ReconciliationResult empty() {
            return new ReconciliationResult(0, 0, 0, 0, 0, 0, 0);
        }

        /** Suma los conteos de dos reconciliaciones (T-19.3).
         * @param other otro resultado
         * @return la suma campo a campo
         */
        public ReconciliationResult plus(ReconciliationResult other) {
            return new ReconciliationResult(created + other.created, linked + other.linked, renamed + other.renamed,
                    reordered + other.reordered, unchanged + other.unchanged, removed + other.removed,
                    reactivated + other.reactivated);
        }
    }

    private record SectionChange(int renamed, int reordered, int unchanged) {
    }

    /** Conteos de la reconciliación de zonas (HU-58), que se van sumando a medida que avanza. */
    private static final class ZoneCounts {
        /** Zonas creadas. */
        private int created;
        /** Zonas hechas a mano que pasaron a espejar una subsección. */
        private int linked;
        /** Zonas renombradas. */
        private int renamed;
        /** Zonas reubicadas entre sus hermanas. */
        private int reordered;
        /** Zonas sin cambios. */
        private int unchanged;
        /** Zonas dadas de baja con su subsección. */
        private int removed;
        /** Zonas que volvieron con su subsección. */
        private int reactivated;
        /** Secciones que volvieron con sus padres, para que la baja las vea. */
        private final List<SectionEntity> restored = new ArrayList<>();

        void add(SectionChange change) {
            renamed += change.renamed();
            reordered += change.reordered();
            unchanged += change.unchanged();
        }

        ReconciliationResult toResult() {
            return new ReconciliationResult(created, linked, renamed, reordered, unchanged, removed, reactivated);
        }
    }
}
