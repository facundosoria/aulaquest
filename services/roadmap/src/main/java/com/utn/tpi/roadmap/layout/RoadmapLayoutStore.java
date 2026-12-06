package com.utn.tpi.roadmap.layout;

import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.RoadmapRef;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/** Persistencia y concurrencia del layout, sin autorización ni validación. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RoadmapLayoutStore {
    /** Documento inicial y resultado de restablecer. */
    public static final String EMPTY_DOCUMENT = "{\"regions\":[],\"edges\":[]}";

    /** Bloqueo por roadmap, inclusive cuando no hay documento. */
    private final RoadmapRepository roadmaps;
    /** Documentos persistidos. */
    private final RoadmapLayoutRepository layouts;

    /** Documento y etiqueta de revisión.
     * @param document documento persistido
     * @param etag etiqueta de la revisión persistida
     */
    public record Snapshot(String document, String etag) { }

    /** Lee la revisión actual sin crear una fila.
     * @param ref roadmap ya resuelto
     * @return documento y etiqueta
     */
    @Transactional(readOnly = true)
    public Snapshot read(RoadmapRef ref) {
        UUID id = ref.requireRoadmapId();
        return layouts.findById(id)
                .map(layout -> new Snapshot(layout.getDocument(), etag(id, layout.getVersion())))
                .orElseGet(() -> new Snapshot(EMPTY_DOCUMENT, etag(id, 0)));
    }

    /**
     * Reemplaza el documento bajo el lock del roadmap, también en el alta.
     * El llamador debe autorizar y validar antes de guardar.
     * @param ref roadmap ya resuelto
     * @param ifMatch precondición del editor
     * @param document documento validado
     * @param actor editor
     * @return documento y nueva etiqueta
     */
    @Transactional
    public Snapshot replace(RoadmapRef ref, String ifMatch, String document, UUID actor) {
        UUID id = ref.requireRoadmapId();
        roadmaps.findByIdForUpdate(id).orElseThrow(ref::notFound);
        RoadmapLayoutEntity layout = layouts.findById(id).orElseGet(() -> newLayout(id));
        requireMatch(ifMatch, etag(id, layout.getVersion()));
        layout.setVersion(Math.addExact(layout.getVersion(), 1));
        layout.setDocument(document);
        layout.setUpdatedBy(actor);
        layout.setUpdatedAt(Instant.now());
        layouts.save(layout);
        return new Snapshot(document, etag(id, layout.getVersion()));
    }

    /** Restablece sin borrar la revisión para evitar ABA.
     * @param ref roadmap ya resuelto
     * @param ifMatch precondición del editor
     * @param actor editor
     */
    @Transactional
    public void reset(RoadmapRef ref, String ifMatch, UUID actor) {
        replace(ref, ifMatch, EMPTY_DOCUMENT, actor);
    }

    private static RoadmapLayoutEntity newLayout(UUID id) {
        RoadmapLayoutEntity layout = new RoadmapLayoutEntity();
        layout.setRoadmapId(id);
        return layout;
    }

    private static String etag(UUID id, long version) {
        return "\"layout-" + id + "-" + version + "\"";
    }

    private static void requireMatch(String supplied, String expected) {
        LayoutPreconditions.requireMatch(supplied, expected);
    }
}
