package com.utn.tpi.roadmap.layout;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.security.StudentViewer;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphView;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.view.GraphViewService;
import com.utn.tpi.roadmap.layout.LayoutDocument.Edge;
import com.utn.tpi.roadmap.layout.LayoutDocument.Region;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.TypedRelationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Layout visual, filtrado contra el grafo y versionado para cada representación. */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.CouplingBetweenObjects"})
public class RoadmapLayoutService {
    /** Almacén y revisión interna. */
    private final RoadmapLayoutStore store;
    /** Estructura y árboles de reglas. */
    private final GraphService graph;
    /** Vista filtrada de alumnos. */
    private final GraphViewService views;
    /** Relaciones con tipo y tipos ocultos. */
    private final TypedRelationService relations;
    /** Serializa las ediciones con las de otros editores. */
    private final RoadmapRepository roadmaps;
    /** Forma visual del documento. */
    private final LayoutDocumentValidator validator;
    /** Codificador JSON configurado por la aplicación. */
    private final ObjectMapper json;
    /** Permisos para distinguir la vista del alumno. */
    private final PlatformAccess access;

    /** Representación autorizada y su etiqueta HTTP fuerte.
     * @param document documento filtrado
     * @param etag etiqueta de la representación
     */
    public record View(LayoutDocument document, String etag) { }

    /** Lee la vista del editor o la vista filtrada del alumno.
     * @param ref roadmap resuelto
     * @param auth identidad autenticada
     * @param groupId comisión opcional
     * @return documento y etiqueta
     */
    @Transactional(readOnly = true)
    public View read(RoadmapRef ref, Authentication auth, UUID groupId) {
        RoadmapLayoutStore.Snapshot snapshot = store.read(ref);
        LayoutDocument document = decode(snapshot.document());
        LayoutGraphIndex index = index(ref);
        LayoutDocument current = active(document, index);
        var studentId = StudentViewer.idOf(auth, access);
        if (studentId.isPresent()) {
            current = studentView(ref, studentId.get(), groupId, current);
        }
        return new View(current, tag(snapshot.etag(), current));
    }

    /** Sustituye atómicamente la vista del editor.
     * @param ref roadmap resuelto
     * @param match etiqueta observada
     * @param document documento completo
     * @param auth editor autenticado
     * @return documento y etiqueta nuevos
     */
    @Transactional
    public View replace(RoadmapRef ref, String match, LayoutDocument document, Authentication auth) {
        lock(ref);
        RoadmapLayoutStore.Snapshot stored = store.read(ref);
        LayoutDocument previousStoredDoc = decode(stored.document());
        LayoutGraphIndex index = index(ref);
        LayoutDocument previousActive = active(previousStoredDoc, index);
        requireMatch(match, tag(stored.etag(), previousActive));

        validator.validate(document);
        for (Region region : document.regions()) {
            if (!index.containsRegion(region.regionId())) {
                throw invalid(region.regionId().toString());
            }
        }
        for (Edge edge : document.edges()) {
            if (!index.containsEdge(edge)) {
                throw invalid(edge.key());
            }
        }

        Set<String> incomingKeys = document.edges().stream()
                .map(Edge::key)
                .collect(Collectors.toSet());
        int maxOrphans = Math.max(0, LayoutDocumentValidator.MAX_EDGES - document.edges().size());
        List<Edge> orphanedEdges = previousStoredDoc.edges().stream()
                .filter(e -> !index.containsEdge(e))
                .filter(e -> !incomingKeys.contains(e.key()))
                .filter(e -> index.hasElement(e.sourceType(), e.sourceId())
                        && index.hasElement(e.targetType(), e.targetId()))
                .limit(maxOrphans)
                .toList();

        List<Edge> mergedEdges = new ArrayList<>(document.edges().size() + orphanedEdges.size());
        mergedEdges.addAll(document.edges());
        mergedEdges.addAll(orphanedEdges);

        LayoutDocument persistedDoc = new LayoutDocument(document.regions(), mergedEdges);
        validator.validate(persistedDoc);
        RoadmapLayoutStore.Snapshot newSnapshot = store.replace(ref, stored.etag(),
                encode(persistedDoc), (UUID) auth.getPrincipal());
        return new View(document, tag(newSnapshot.etag(), document));
    }

    /** Restablece el documento manteniendo una revisión monotónica.
     * @param ref roadmap resuelto
     * @param match etiqueta observada
     * @param auth editor autenticado
     */
    @Transactional
    public void reset(RoadmapRef ref, String match, Authentication auth) {
        lock(ref);
        RoadmapLayoutStore.Snapshot stored = store.read(ref);
        LayoutDocument previousStoredDoc = decode(stored.document());
        LayoutGraphIndex index = index(ref);
        LayoutDocument previousActive = active(previousStoredDoc, index);
        requireMatch(match, tag(stored.etag(), previousActive));
        store.reset(ref, stored.etag(), (UUID) auth.getPrincipal());
    }

    private void lock(RoadmapRef ref) {
        roadmaps.findByIdForUpdate(ref.requireRoadmapId()).orElseThrow(ref::notFound);
    }

    private LayoutGraphIndex index(RoadmapRef ref) {
        return LayoutGraphIndex.of(graph.getRoadmap(ref), relations.list(ref.requireRoadmapId()));
    }

    private LayoutDocument active(LayoutDocument document, LayoutGraphIndex index) {
        return new LayoutDocument(document.regions().stream().filter(r -> index.containsRegion(r.regionId())).toList(),
                document.edges().stream().filter(index::containsEdge).toList());
    }

    private LayoutDocument studentView(RoadmapRef ref, UUID studentId, UUID groupId, LayoutDocument document) {
        GraphView visible = views.studentView(ref, studentId, groupId);
        Set<UUID> sections = visible.layout().sections().stream().map(s -> s.id()).collect(Collectors.toSet());
        Set<UUID> nodes = visible.nodes().stream().map(n -> n.id()).collect(Collectors.toSet());
        Set<UUID> relationIds = visible.edges().stream().map(RelationResponse::id).collect(Collectors.toSet());
        boolean requiresVisible = !relations.hiddenTypes(ref.requireRoadmapId()).hiddenTypes()
                .contains(RelationType.REQUIRES);
        List<Region> regions = document.regions().stream().filter(region -> sections.contains(region.regionId()))
                .toList();
        List<Edge> edges = document.edges().stream().filter(edge ->
                contains(edge.sourceType(), edge.sourceId(), nodes, sections)
                && contains(edge.targetType(), edge.targetId(), nodes, sections)
                && ("REQUIRES".equals(edge.kind()) ? requiresVisible : relationIds.contains(edge.relationId())))
                .toList();
        return new LayoutDocument(regions, edges);
    }

    private static boolean contains(String type, UUID id, Set<UUID> nodes, Set<UUID> sections) {
        return ("node".equals(type) ? nodes : sections).contains(id);
    }

    private LayoutDocument decode(String document) {
        return LayoutKeys.decode(json, document);
    }

    private String encode(LayoutDocument document) {
        return LayoutKeys.encode(json, document);
    }

    /**
     * Calcula la etiqueta HTTP ETag de una representación.
     * @param revision revisión interna del layout
     * @param document documento visual
     * @return ETag entrecomillado
     */
    String tag(String revision, LayoutDocument document) {
        try {
            byte[] input = (revision + "\n" + encode(document)).getBytes(StandardCharsets.UTF_8);
            return "\"" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input)) + "\"";
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 no disponible", ex);
        }
    }

    private static void requireMatch(String match, String expected) {
        LayoutPreconditions.requireMatch(match, expected);
    }

    private static ApiException invalid(String key) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "layout.invalid", key,
                "la región o relación no está vigente en el roadmap");
    }
}
