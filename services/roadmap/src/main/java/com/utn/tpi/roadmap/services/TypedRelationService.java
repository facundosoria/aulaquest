package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RelationDtos.HiddenTypesResponse;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationPatch;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationRequest;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.entities.BaseEntity;
import com.utn.tpi.roadmap.entities.HiddenRelationTypeEntity;
import com.utn.tpi.roadmap.entities.NodeRelationEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionRelationEntity;
import com.utn.tpi.roadmap.entities.TypedRelationEntity;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.read.GraphReadSwitch;
import com.utn.tpi.roadmap.graph.read.Neo4jRelationReader;
import com.utn.tpi.roadmap.repositories.HiddenRelationTypeRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRelationRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionRelationRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Relaciones con tipo de un roadmap (HU-65, T-65.5): alta, baja y listado de
 * las cuatro informativas, y los tipos que el profesor oculta en el mapa.
 */
// Los records privados del final documentan cada componente con @param, como
// pide Checkstyle, y eso no entra en las 6 líneas de CommentSize de PMD.
// GodClass: las operaciones del contrato de relaciones viven juntas; partirlas
// por tabla dejaría el listado y la baja repartidos en dos clases.
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class TypedRelationService {

    // REQUIRES no se escribe acá: su condición (AND/OR, XP mínimo, árbol) la
    // arman los editores de reglas de HU-58 y HU-59 (HU-65 CA5), que ya cuidan
    // ciclos y desbloqueos alcanzados. Este servicio solo lo lee, para que el
    // listado tenga los cinco tipos.

    /** Roadmaps, para validar y serializar las ediciones por roadmap. */
    private final RoadmapRepository roadmaps;

    /** Nodos vigentes. */
    private final NodeRepository nodes;

    /** Secciones vigentes. */
    private final SectionRepository sections;

    /** Relaciones informativas entre nodos. */
    private final NodeRelationRepository nodeRelations;

    /** Relaciones informativas entre secciones. */
    private final SectionRelationRepository sectionRelations;

    /** Tipos ocultos por roadmap. */
    private final HiddenRelationTypeRepository hiddenTypeRows;

    /** Prerrequisitos entre nodos: los {@code requires} de nodo. */
    private final NodePrerequisiteRepository nodePrerequisites;

    /** Requisitos entre secciones: los {@code requires} de sección. */
    private final SectionPrerequisiteRepository sectionPrerequisites;

    /** Si el roadmap se puede leer de Neo4j en este pedido (T-18.6). */
    private final GraphReadSwitch graphRead;

    /** Relaciones y tipos ocultos leídos de Neo4j (T-18.6). */
    private final Neo4jRelationReader neo4jRelations;

    /**
     * Todas las relaciones vigentes del roadmap: primero los {@code requires}.
     *
     * @param roadmapId roadmap
     * @return las relaciones entre piezas vigentes del roadmap
     * @throws ApiException 404 si el roadmap no existe
     */
    @Transactional(readOnly = true)
    public List<RelationResponse> list(UUID roadmapId) {
        Optional<List<RelationResponse>> fromNeo4j = graphRead.fromNeo4j(roadmapId,
                () -> neo4jRelations.list(roadmapId));
        if (fromNeo4j.isPresent()) {
            return fromNeo4j.get();
        }
        RoadmapEntity roadmap = roadmap(roadmapId);
        Set<UUID> nodeIds = activeNodeIds(roadmap);
        Set<UUID> sectionIds = activeSectionIds(roadmap);
        List<RelationResponse> relations = new ArrayList<>();
        nodePrerequisites.findByNodeIdIn(nodeIds).stream()
                .filter(edge -> nodeIds.contains(edge.getPrerequisiteNodeId()))
                .map(RelationResponse::requires)
                .forEach(relations::add);
        sectionPrerequisites.findBySectionIdIn(sectionIds).stream()
                .filter(edge -> sectionIds.contains(edge.getPrerequisiteSectionId()))
                .map(RelationResponse::requires)
                .forEach(relations::add);
        informative(nodeRelations.findByRoadmapIdOrderByCreatedAtAsc(roadmapId), nodeIds, RelationElement.NODE)
                .forEach(relations::add);
        informative(sectionRelations.findByRoadmapIdOrderByCreatedAtAsc(roadmapId), sectionIds,
                RelationElement.SECTION).forEach(relations::add);
        return relations;
    }

    /**
     * Alta de una relación informativa entre dos nodos o dos secciones.
     *
     * @param roadmapId roadmap de las dos piezas
     * @param request origen, destino, tipo, nombre y visibilidad
     * @return la relación creada, o restaurada si se había borrado
     * @throws ApiException 400 por tipo, piezas o requires; 409 si ya existe
     */
    @Transactional
    public RelationResponse create(UUID roadmapId, RelationRequest request) {
        RelationType type = parseType(request.relationType());
        if (type.affectsUnlock()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "relation.requires-uses-rules");
        }
        RoadmapEntity roadmap = editableRoadmap(roadmapId);
        UUID sourceId = request.sourceId();
        UUID targetId = request.targetId();
        if (sourceId.equals(targetId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "relation.self", sourceId);
        }
        RelationElement element = elementOf(roadmap.getId(), sourceId, targetId);
        String label = normalizedLabel(request.label());
        boolean visible = request.visible() == null || request.visible();
        RelationDraft draft = new RelationDraft(roadmap.getId(), sourceId, targetId, type, label, visible);
        return element == RelationElement.NODE
                ? save(nodeStore(), draft)
                : save(sectionStore(), draft);
    }

    /**
     * Edición parcial de una relación informativa: null no toca el campo. El
     * tipo tiene que ser del catálogo y no puede ser {@code requires}, que se
     * edita con las reglas del nodo o de la unidad.
     *
     * @param roadmapId roadmap de la relación
     * @param relationId relación informativa del roadmap
     * @param request tipo, nombre y visibilidad; null no toca el campo
     * @return la relación actualizada
     * @throws ApiException 400 por tipo o requires; 404 si no existe; 409 si el tipo ya está usado
     */
    @Transactional
    public RelationResponse update(UUID roadmapId, UUID relationId, RelationPatch request) {
        RelationType requested = request.relationType() == null ? null : parseType(request.relationType());
        if (requested != null && requested.affectsUnlock()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "relation.requires-uses-rules");
        }
        editableRoadmap(roadmapId);
        Optional<NodeRelationEntity> nodeRelation = nodeRelations.findById(relationId)
                .filter(found -> roadmapId.equals(found.getRoadmapId()));
        if (nodeRelation.isPresent()) {
            return applyUpdate(nodeStore(), nodeRelation.get(), requested, request);
        }
        SectionRelationEntity sectionRelation = sectionRelations.findById(relationId)
                .filter(found -> roadmapId.equals(found.getRoadmapId()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "relation.not-found", relationId));
        return applyUpdate(sectionStore(), sectionRelation, requested, request);
    }

    /**
     * Baja lógica de una relación informativa del roadmap.
     *
     * @param roadmapId roadmap de la relación
     * @param relationId relación a borrar
     * @throws ApiException 404 si no es una relación informativa del roadmap
     */
    @Transactional
    public void delete(UUID roadmapId, UUID relationId) {
        editableRoadmap(roadmapId);
        Optional<? extends TypedRelationEntity> relation = nodeRelations.findById(relationId)
                .filter(found -> roadmapId.equals(found.getRoadmapId()));
        if (relation.isEmpty()) {
            relation = sectionRelations.findById(relationId)
                    .filter(found -> roadmapId.equals(found.getRoadmapId()));
        }
        relation.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "relation.not-found", relationId))
                .softDelete();
    }

    /**
     * Tipos ocultos vigentes del roadmap.
     *
     * @param roadmapId roadmap
     * @return los tipos ocultos, en el orden del catálogo
     * @throws ApiException 404 si el roadmap no existe
     */
    @Transactional(readOnly = true)
    public HiddenTypesResponse hiddenTypes(UUID roadmapId) {
        Optional<HiddenTypesResponse> fromNeo4j = graphRead.fromNeo4j(roadmapId,
                () -> neo4jRelations.hiddenTypes(roadmapId));
        if (fromNeo4j.isPresent()) {
            return fromNeo4j.get();
        }
        roadmap(roadmapId);
        List<RelationType> hidden = hiddenTypeRows.findByRoadmapId(roadmapId).stream()
                .map(HiddenRelationTypeEntity::getRelationType)
                .sorted(Comparator.naturalOrder())
                .toList();
        return new HiddenTypesResponse(roadmapId, hidden);
    }

    /**
     * Deja ocultos solo los tipos pedidos: los demás se vuelven a mostrar.
     *
     * @param roadmapId roadmap
     * @param requested tipos a ocultar, en su valor de la API
     * @return los tipos ocultos que quedaron
     * @throws ApiException 400 si un tipo no está en el catálogo
     */
    @Transactional
    public HiddenTypesResponse replaceHiddenTypes(UUID roadmapId, List<String> requested) {
        Set<RelationType> wanted = new LinkedHashSet<>();
        requested.forEach(value -> wanted.add(parseType(value)));
        editableRoadmap(roadmapId);
        Map<RelationType, HiddenRelationTypeEntity> stored = hiddenTypeRows.findAllIncludingDeleted(roadmapId)
                .stream()
                .collect(Collectors.toMap(HiddenRelationTypeEntity::getRelationType, Function.identity()));
        stored.forEach((type, row) -> {
            boolean active = row.getDeletedAt() == null;
            if (wanted.contains(type) && !active) {
                row.softRestore();
                hiddenTypeRows.save(row);
            } else if (!wanted.contains(type) && active) {
                row.softDelete();
                hiddenTypeRows.save(row);
            }
        });
        wanted.stream()
                .filter(type -> !stored.containsKey(type))
                .forEach(type -> hiddenTypeRows.save(newHiddenType(roadmapId, type)));
        hiddenTypeRows.flush();
        return hiddenTypes(roadmapId);
    }

    /**
     * Tipo del catálogo para un valor de la API.
     *
     * @param value valor recibido, por ejemplo {@code part_of}
     * @return el tipo
     * @throws ApiException 400 {@code relation.type-unknown} fuera del catálogo
     */
    static RelationType parseType(String value) {
        try {
            return RelationType.fromValue(value);
        } catch (IllegalArgumentException unknown) {
            throw new ApiException(HttpStatus.BAD_REQUEST, unknown, "relation.type-unknown", value);
        }
    }

    private RoadmapEntity roadmap(UUID roadmapId) {
        return roadmaps.findById(roadmapId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "roadmap.not-found-by-id", roadmapId));
    }

    // Toma el lock del roadmap, igual que el editor de prerrequisitos: dos
    // altas iguales a la vez no pasan las dos el control de duplicado.
    private RoadmapEntity editableRoadmap(UUID roadmapId) {
        RoadmapEntity roadmap = roadmaps.findByIdForUpdate(roadmapId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "roadmap.not-found-by-id", roadmapId));
        if (roadmap.isArchived()) {
            throw new ApiException(HttpStatus.CONFLICT, "course.archived", roadmap.getCourseCohortId());
        }
        return roadmap;
    }

    private Set<UUID> activeNodeIds(RoadmapEntity roadmap) {
        return nodes.findActiveByCohort(roadmap.getCourseCohortId()).stream()
                .filter(node -> roadmap.getId().equals(node.getSection().getRoadmap().getId()))
                .map(BaseEntity::getId)
                .collect(Collectors.toSet());
    }

    private Set<UUID> activeSectionIds(RoadmapEntity roadmap) {
        return sections.findByRoadmapOrderBySortOrderAsc(roadmap).stream()
                .map(BaseEntity::getId)
                .collect(Collectors.toSet());
    }

    // Una relación cuyo nodo o sección se dio de baja no se lista: el alumno no
    // ve esa pieza, y si vuelve (HU-17) la relación aparece otra vez.
    private static List<RelationResponse> informative(List<? extends TypedRelationEntity> stored,
                                                      Set<UUID> activeIds, RelationElement element) {
        return stored.stream()
                .filter(relation -> activeIds.contains(relation.getSourceId())
                        && activeIds.contains(relation.getTargetId()))
                .map(relation -> RelationResponse.from(relation, element))
                .toList();
    }

    private RelationElement elementOf(UUID roadmapId, UUID sourceId, UUID targetId) {
        if (isNodeOf(roadmapId, sourceId) && isNodeOf(roadmapId, targetId)) {
            return RelationElement.NODE;
        }
        if (isSectionOf(roadmapId, sourceId) && isSectionOf(roadmapId, targetId)) {
            return RelationElement.SECTION;
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "relation.endpoints-invalid", sourceId, targetId);
    }

    private boolean isNodeOf(UUID roadmapId, UUID nodeId) {
        return nodes.findById(nodeId)
                .map(node -> roadmapId.equals(node.getSection().getRoadmap().getId()))
                .orElse(false);
    }

    private boolean isSectionOf(UUID roadmapId, UUID sectionId) {
        return sections.findById(sectionId)
                .map(section -> roadmapId.equals(section.getRoadmap().getId()))
                .orElse(false);
    }

    private static String normalizedLabel(String label) {
        return label == null || label.isBlank() ? null : label.strip();
    }

    private <E extends TypedRelationEntity> RelationResponse save(RelationStore<E> store, RelationDraft draft) {
        Optional<E> existing = store.findIncludingDeleted().find(draft.sourceId(), draft.targetId(),
                draft.type().name());
        if (existing.isPresent() && existing.get().getDeletedAt() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "relation.duplicate",
                    draft.sourceId(), draft.targetId(), draft.type().value());
        }
        // Restaura por la entidad y no con un UPDATE nativo: así Hibernate
        // avisa del cambio y la copia a Neo4j se entera (T-18.3).
        E relation = existing.orElseGet(() -> newRelation(store, draft));
        relation.setLabel(draft.label());
        relation.setVisible(draft.visible());
        relation.softRestore();
        return RelationResponse.from(store.repository().saveAndFlush(relation), store.element());
    }

    private static <E extends TypedRelationEntity> E newRelation(RelationStore<E> store, RelationDraft draft) {
        E relation = store.factory().get();
        relation.setRoadmapId(draft.roadmapId());
        relation.setSourceId(draft.sourceId());
        relation.setTargetId(draft.targetId());
        relation.setRelationType(draft.type());
        return relation;
    }

    private static <E extends TypedRelationEntity> RelationResponse applyUpdate(RelationStore<E> store, E relation,
                                                                                RelationType requested,
                                                                                RelationPatch patch) {
        if (requested != null && requested != relation.getRelationType()) {
            requireFreeType(store, relation, requested);
            relation.setRelationType(requested);
        }
        if (patch.label() != null) {
            relation.setLabel(normalizedLabel(patch.label()));
        }
        if (patch.visible() != null) {
            relation.setVisible(patch.visible());
        }
        return RelationResponse.from(store.repository().saveAndFlush(relation), store.element());
    }

    // La restricción única de V38 incluye las filas dadas de baja, así que
    // cambiar el tipo a uno ya usado por el mismo par choca con la columna.
    private static <E extends TypedRelationEntity> void requireFreeType(RelationStore<E> store, E relation,
                                                                        RelationType type) {
        store.findIncludingDeleted().find(relation.getSourceId(), relation.getTargetId(), type.name())
                .filter(found -> !found.getId().equals(relation.getId()))
                .ifPresent(ignored -> {
                    throw new ApiException(HttpStatus.CONFLICT, "relation.duplicate",
                            relation.getSourceId(), relation.getTargetId(), type.value());
                });
    }

    private RelationStore<NodeRelationEntity> nodeStore() {
        return new RelationStore<>(nodeRelations, nodeRelations::findIncludingDeleted,
                NodeRelationEntity::new, RelationElement.NODE);
    }

    private RelationStore<SectionRelationEntity> sectionStore() {
        return new RelationStore<>(sectionRelations, sectionRelations::findIncludingDeleted,
                SectionRelationEntity::new, RelationElement.SECTION);
    }

    private static HiddenRelationTypeEntity newHiddenType(UUID roadmapId, RelationType type) {
        HiddenRelationTypeEntity row = new HiddenRelationTypeEntity();
        row.setRoadmapId(roadmapId);
        row.setRelationType(type);
        return row;
    }

    /**
     * Datos ya validados de una relación a guardar.
     * @param roadmapId roadmap de las dos piezas
     * @param sourceId origen
     * @param targetId destino
     * @param type tipo informativo
     * @param label nombre propio o null
     * @param visible si el alumno ve la arista
     */
    private record RelationDraft(UUID roadmapId, UUID sourceId, UUID targetId, RelationType type,
                                 String label, boolean visible) {
    }

    /**
     * Búsqueda de una fila por par y tipo, también dada de baja.
     * @param <E> entidad de la tabla
     */
    @FunctionalInterface
    private interface Finder<E> {

        /**
         * Fila del par y el tipo.
         * @param sourceId origen
         * @param targetId destino
         * @param relationType nombre del tipo
         * @return la fila, vigente o dada de baja
         */
        Optional<E> find(UUID sourceId, UUID targetId, String relationType);
    }

    /**
     * Tabla donde se guarda la relación según su nivel.
     * @param repository repositorio de la tabla
     * @param findIncludingDeleted búsqueda por par y tipo
     * @param factory entidad vacía de la tabla
     * @param element nivel que guarda la tabla
     * @param <E> entidad de la tabla
     */
    private record RelationStore<E extends TypedRelationEntity>(JpaRepository<E, UUID> repository,
                                                                Finder<E> findIncludingDeleted,
                                                                Supplier<E> factory,
                                                                RelationElement element) {
    }
}
