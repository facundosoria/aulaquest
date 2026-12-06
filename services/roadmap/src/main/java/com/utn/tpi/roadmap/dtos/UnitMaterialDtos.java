package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Material teórico del curso agrupado por unidad (HU-46, T-46.1).
 */
@SuppressWarnings("PMD.CommentSize")
public interface UnitMaterialDtos {

    /**
     * @param courseId cohorte consultada
     * @param units unidades con material, en el orden del roadmap
     */
    record CourseMaterials(@JsonProperty("course_id") UUID courseId, List<UnitMaterials> units) {
    }

    /**
     * @param sectionId unidad (sección del roadmap)
     * @param name nombre de la unidad
     * @param materials materiales de la unidad, en el orden de sus nodos
     */
    record UnitMaterials(@JsonProperty("section_id") UUID sectionId, String name, List<UnitMaterial> materials) {
    }

    /**
     * @param nodeId nodo de lectura que vincula el material; es el que se marca como leído
     * @param contentId material en Courses
     * @param title título; null si está bloqueado
     * @param type tipo de Courses, texto opaco; null si está bloqueado
     * @param status PUBLISHED, DRAFT, NOT_AVAILABLE o LOCKED
     * @param accessUrl URL firmada; solo si está desbloqueado y se puede abrir
     * @param accessUrlExpiresAt vencimiento de la URL, o null
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record UnitMaterial(@JsonProperty("node_id") UUID nodeId,
                        @JsonProperty("content_id") UUID contentId, String title, String type,
                        @Schema(description = "PUBLISHED, DRAFT, NOT_AVAILABLE o LOCKED",
                                example = "PUBLISHED") String status,
                        @JsonProperty("access_url") String accessUrl,
                        @JsonProperty("access_url_expires_at") Instant accessUrlExpiresAt) {

        /** Material bloqueado: no se revela título, tipo ni URL (HU-05, CA2). */
        public static final String LOCKED = "LOCKED";

        /**
         * Material oculto: solo nodo, id y estado.
         * @param nodeId nodo de lectura que vincula el material
         * @param contentId material en Courses
         * @return el material bloqueado
         */
        public static UnitMaterial locked(UUID nodeId, UUID contentId) {
            return new UnitMaterial(nodeId, contentId, null, null, LOCKED, null, null);
        }
    }
}
