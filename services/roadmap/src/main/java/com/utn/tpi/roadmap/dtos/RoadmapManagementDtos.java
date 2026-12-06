package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.utn.tpi.roadmap.entities.CourseSettingsEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.models.ProgressScope;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.models.SectionSource;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Contratos de la gestión de roadmaps de un curso (HU-57, DEC-017): el ajuste
 * que habilita varios roadmaps y el alta, la lista y la edición de cada uno.
 */
@SuppressWarnings("PMD.CommentSize")
public interface RoadmapManagementDtos {

    /**
     * Ajustes del curso que manda el profesor (T-57.1).
     * @param multipleRoadmapsAllowed si el curso admite más de un roadmap
     */
    record CourseSettingsRequest(
            @NotNull @JsonProperty("multiple_roadmaps_allowed") Boolean multipleRoadmapsAllowed) {
    }

    /**
     * Ajustes vigentes del curso.
     * @param courseCohortId cohorte
     * @param multipleRoadmapsAllowed si el curso admite más de un roadmap
     */
    record CourseSettingsResponse(@JsonProperty("course_id") UUID courseCohortId,
                                  @JsonProperty("multiple_roadmaps_allowed") boolean multipleRoadmapsAllowed) {

        /**
         * Mapea la entidad.
         * @param settings ajustes guardados
         * @return el DTO
         */
        public static CourseSettingsResponse from(CourseSettingsEntity settings) {
            return new CourseSettingsResponse(settings.getCourseCohortId(), settings.isMultipleRoadmapsAllowed());
        }
    }

    /**
     * Alta de un roadmap en el curso.
     * @param name nombre visible, único en el curso sin distinguir mayúsculas
     * @param sectionSource origen de sus unidades; COURSE por defecto, OWN para unidades propias
     */
    record RoadmapCreateRequest(
            @NotBlank(message = "{graph.name.required}")
            @Size(max = RoadmapEntity.NAME_MAX_LENGTH, message = "{graph.name.size}")
            @JsonProperty("name") String name,
            @JsonProperty(WireNames.SECTION_SOURCE) SectionSource sectionSource) {
    }

    /**
     * Edición parcial de un roadmap (T-57.2, T-45.11): lo que viene null no cambia.
     * @param name nombre nuevo
     * @param primary true lo hace principal; false no se acepta
     * @param progressScope modo de XP nuevo (T-17.3)
     * @param rankingOrder criterio de orden del ranking (T-45.11)
     * @param sectionSource origen de las unidades; null no cambia
     * @param hidden true oculta el roadmap a los alumnos; false lo muestra; null no cambia
     */
    record RoadmapPatch(@Size(max = RoadmapEntity.NAME_MAX_LENGTH, message = "{graph.name.size}")
                        @JsonProperty("name") String name,
                        @JsonProperty("is_primary") Boolean primary,
                        @JsonProperty("progress_scope") ProgressScope progressScope,
                        @JsonProperty("ranking_order") RankingOrder rankingOrder,
                        @JsonProperty(WireNames.SECTION_SOURCE) SectionSource sectionSource,
                        @JsonProperty("is_hidden") Boolean hidden) {
    }

    /**
     * Comisiones que ven un roadmap (T-61.1, HU-61). Reemplaza la asignación
     * entera: sirve para asignar y para quitar.
     * @param all true: lo ven todos los alumnos del curso y las comisiones no cuentan
     * @param groupIds comisiones de Courses; al menos una cuando {@code all} es false
     */
    record RoadmapGroupsRequest(@NotNull @JsonProperty("all") Boolean all,
                                @JsonProperty("group_ids") List<@NotNull UUID> groupIds) {
    }

    /**
     * Roadmap del curso tal como lo ve la pantalla del profesor.
     * @param roadmapId roadmap
     * @param courseCohortId cohorte
     * @param name nombre visible
     * @param primary si es el principal (el de las rutas por curso)
     * @param progressScope a dónde suma su XP (T-17.3)
     * @param sectionSource origen de sus unidades (T-19.3)
     * @param rankingOrder criterio de orden del ranking (T-45.11)
     * @param archived curso archivado en Courses: solo lectura
     * @param createdAt alta
     * @param visibleToAll lo ven todos los alumnos del curso (HU-61)
     * @param groupIds comisiones que lo ven cuando no es para todos (T-61.1)
     * @param hidden oculto a los alumnos; el staff lo sigue viendo
     */
    record RoadmapSummary(@JsonProperty("roadmap_id") UUID roadmapId,
                          @JsonProperty("course_id") UUID courseCohortId,
                          @JsonProperty("name") String name,
                          @JsonProperty("is_primary") boolean primary,
                          @JsonProperty("progress_scope") ProgressScope progressScope,
                          @JsonProperty(WireNames.SECTION_SOURCE) SectionSource sectionSource,
                          @JsonProperty("ranking_order") RankingOrder rankingOrder,
                          @JsonProperty("archived") boolean archived,
                          @JsonProperty("created_at") Instant createdAt,
                          @JsonProperty("visible_to_all") boolean visibleToAll,
                          @JsonProperty("group_ids") List<UUID> groupIds,
                          @JsonProperty("is_hidden") boolean hidden) {

        /**
         * Mapea la entidad.
         * @param roadmap roadmap vigente
         * @return el DTO
         */
        public static RoadmapSummary from(RoadmapEntity roadmap) {
            return new RoadmapSummary(roadmap.getId(), roadmap.getCourseCohortId(), roadmap.getName(),
                    roadmap.isPrimary(), roadmap.getProgressScope(), roadmap.getSectionSource(),
                    roadmap.getRankingOrder(),
                    roadmap.isArchived(), roadmap.getCreatedAt(), roadmap.isVisibleToAll(),
                    List.copyOf(roadmap.getGroupIds()), roadmap.isHidden());
        }
    }

    /**
     * Pedido de clonado (T-71.2). {@code target_group_id} llega con HU-61:
     * si viene, 400 {@code roadmap.clone-group-unsupported}.
     * @param targetCourseId curso destino; puede ser el mismo del original
     * @param name nombre de la copia, libre en el curso destino
     * @param targetGroupId comisión destino; todavía no se acepta
     * @param sectionSource origen de las unidades; null hereda el del original
     */
    record RoadmapCloneRequest(
            @NotNull(message = "{roadmap.clone.target-course.required}")
            @JsonProperty("target_course_id") UUID targetCourseId,
            @NotBlank(message = "{graph.name.required}")
            @Size(max = RoadmapEntity.NAME_MAX_LENGTH, message = "{graph.name.size}")
            String name,
            @JsonProperty("target_group_id") UUID targetGroupId,
            @JsonProperty(WireNames.SECTION_SOURCE) SectionSource sectionSource) {
    }

    /** Qué perdió el ancla a Courses al clonar a otro curso (T-71.1). */
    enum UnlinkedType {
        /** Unidad: perdió {@code course_section_id}. */
        SECTION,
        /** Nodo: perdió {@code content_id}. */
        NODE
    }

    /**
     * Unidad o nodo de la copia que quedó sin ancla a Courses (T-71.1).
     * @param type unidad o nodo
     * @param id id en la copia
     * @param name nombre visible, para que el profesor lo encuentre
     */
    record UnlinkedElement(UnlinkedType type,
                           UUID id,
                           String name) {
    }

    /**
     * Roadmap clonado (T-71.1): el mismo resumen que la lista, más lo que
     * quedó sin ancla a Courses; vacío si se clonó en el mismo curso.
     * @param roadmap roadmap nuevo, con sus campos al nivel raíz
     * @param unlinked unidades y nodos que el profesor tiene que revisar
     */
    record RoadmapClone(@JsonUnwrapped RoadmapSummary roadmap,
                        @JsonProperty("unlinked") List<UnlinkedElement> unlinked) {
    }
}
