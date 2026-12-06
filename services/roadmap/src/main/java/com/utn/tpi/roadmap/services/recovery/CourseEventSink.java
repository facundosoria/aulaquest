package com.utn.tpi.roadmap.services.recovery;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Salida de avisos por SSE hacia el staff de un curso (#508). Los avisos solo invalidan: dicen qué cambió y en
 * qué curso, y el front vuelve a pedir el recurso por REST. No llevan datos del recurso.
 */
@SuppressWarnings("PMD.CommentSize")
@FunctionalInterface
public interface CourseEventSink {

    /** Cambió algo de los roadmaps del curso: alta, edición, archivo, visibilidad o ajustes. */
    String ROADMAPS_CHANGED = "roadmaps_changed";

    /** Cambió el catálogo de insignias del curso o se otorgó una a un alumno. */
    String BADGES_CHANGED = "badges_changed";

    /** XP o vidas de un alumno cambiaron: invalida la serie semanal y el ranking. Lo emiten los listeners. */
    String PROGRESS_CHANGED = "progress_changed";

    /** Solo a los alumnos (#508): el ranking del curso cambió. Sin datos. */
    String RANKING_CHANGED = "ranking_changed";

    /** Cambio de roadmaps_changed: se creó un roadmap. */
    String CREATED = "created";

    /** Cambio de roadmaps_changed: se editó un roadmap (nombre, modo de XP, principal u origen). */
    String UPDATED = "updated";

    /** Cambio de roadmaps_changed: se archivó un roadmap. */
    String ARCHIVED = "archived";

    /** Cambio de roadmaps_changed: cambió qué comisiones ven un roadmap. */
    String VISIBILITY = "visibility";

    /** Cambio de roadmaps_changed: cambió un ajuste del curso, como permitir varios roadmaps. */
    String SETTINGS = "settings";

    /** Cambio de badges_changed: cambió el catálogo de insignias del curso. */
    String CATALOG = "catalog";

    /** Cambio de badges_changed: se otorgó una insignia a un alumno. */
    String AWARDED = "awarded";

    /** Sin stream: no hace nada. Es el valor por defecto de quien lo recibe por inyección opcional. */
    CourseEventSink NONE = (courseCohortId, event, payload) -> { };

    /**
     * Publica un evento al confirmar la transacción actual, o en el acto si no hay.
     * @param courseCohortId cohorte
     * @param event nombre del evento
     * @param payload datos
     */
    void publish(UUID courseCohortId, String event, Object payload);

    /**
     * Avisa que cambiaron los roadmaps del curso.
     * @param courseCohortId cohorte
     * @param change {@link #CREATED}, {@link #UPDATED}, {@link #ARCHIVED}, {@link #VISIBILITY} o {@link #SETTINGS}
     * @param roadmapId roadmap afectado, o null si el cambio es del curso entero
     */
    default void roadmapsChanged(UUID courseCohortId, String change, UUID roadmapId) {
        publish(courseCohortId, ROADMAPS_CHANGED, new RoadmapsChanged(change, roadmapId));
    }

    /**
     * Avisa que cambiaron las insignias del curso.
     * @param courseCohortId cohorte
     * @param change {@link #CATALOG} si cambió el catálogo, {@link #AWARDED} si se otorgó una insignia
     * @param badgeId insignia afectada, o null si no se conoce una sola
     * @param studentId alumno que la ganó, solo con {@link #AWARDED}
     */
    default void badgesChanged(UUID courseCohortId, String change, UUID badgeId, UUID studentId) {
        publish(courseCohortId, BADGES_CHANGED, new BadgesChanged(change, badgeId, studentId));
    }

    /**
     * Cuerpo de roadmaps_changed.
     * @param change qué pasó
     * @param roadmapId roadmap afectado
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record RoadmapsChanged(String change, @JsonProperty("roadmap_id") UUID roadmapId) {
    }

    /**
     * Cuerpo de badges_changed.
     * @param change qué pasó
     * @param badgeId insignia afectada
     * @param studentId alumno que la ganó
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record BadgesChanged(String change, @JsonProperty("badge_id") UUID badgeId,
                         @JsonProperty("student_id") UUID studentId) {
    }
}
