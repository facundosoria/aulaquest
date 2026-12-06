package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * @param id nodo
 * @param title título visible; nulo si está bloqueado
 * @param type tipo del nodo; nulo si está bloqueado
 * @param mandatory obligatorio; nulo si está bloqueado
 * @param readByMe si el alumno ya lo marcó como leído
 * @param material material de Courses vinculado (HU-42), o null
 * @param challengeId desafío del Motor del nodo (#202), o null
 * @param status UNLOCKED o LOCKED
 */
@SuppressWarnings("PMD.CommentSize")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NodeDetailDto(UUID id, String title, String type, Boolean mandatory,
                            @JsonProperty("read_by_me") Boolean readByMe,
                            Material material,
                            @JsonProperty("challenge_id") UUID challengeId, String status) {

    /** Estado cuando el alumno puede ver el detalle del nodo. */
    public static final String UNLOCKED = "UNLOCKED";

    /** Estado cuando el detalle está oculto para el alumno. */
    public static final String LOCKED = "LOCKED";

    /**
     * @param contentId material vinculado al nodo
     * @param title título del material
     * @param type tipo de Courses, texto opaco
     * @param status estado de publicación
     * @param accessUrl URL firmada de acceso, o null
     * @param accessUrlExpiresAt vencimiento de la URL, o null
     */
    @SuppressWarnings("PMD.CommentSize")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Material(
            @JsonProperty("content_id") UUID contentId,
            String title, String type, String status,
            @JsonProperty("access_url") String accessUrl,
            @JsonProperty("access_url_expires_at") Instant accessUrlExpiresAt) {
    }

    /**
     * @param linkedMaterial material de Courses vinculado
     * @return el mismo detalle con el material
     */
    public NodeDetailDto withMaterial(Material linkedMaterial) {
        return new NodeDetailDto(id, title, type, mandatory, readByMe, linkedMaterial, challengeId, status);
    }

    /**
     * @param id nodo
     * @param title título visible
     * @param type tipo del nodo
     * @param mandatory obligatorio para promocionar
     * @param readByMe si el alumno ya lo marcó como propio
     * @return el detalle completo, sin material ni desafío
     */
    public static NodeDetailDto unlocked(UUID id, String title, String type, Boolean mandatory,
                                         Boolean readByMe) {
        return unlocked(id, title, type, mandatory, readByMe, null, null);
    }

    /**
     * @param id nodo
     * @param title título visible
     * @param type tipo del nodo
     * @param mandatory obligatorio para promocionar
     * @param readByMe si el alumno ya lo marcó como propio
     * @param material material de Courses vinculado, o null
     * @return el detalle completo, sin desafío
     */
    public static NodeDetailDto unlocked(UUID id, String title, String type, Boolean mandatory,
                                         Boolean readByMe, Material material) {
        return unlocked(id, title, type, mandatory, readByMe, material, null);
    }

    /**
     * @param id nodo
     * @param title título visible
     * @param type tipo del nodo
     * @param mandatory obligatorio para promocionar
     * @param readByMe si el alumno ya lo marcó como propio
     * @param material material de Courses vinculado, o null
     * @param challengeId desafío del Motor del nodo (#202), o null
     * @return el detalle completo
     */
    public static NodeDetailDto unlocked(UUID id, String title, String type, Boolean mandatory,
                                         Boolean readByMe, Material material, UUID challengeId) {
        return new NodeDetailDto(id, title, type, mandatory, readByMe, material, challengeId, UNLOCKED);
    }

    /**
     * Detalle oculto de un nodo bloqueado: solo id y estado.
     * @param id nodo
     * @return el detalle sin título, tipo ni obligatoriedad
     */
    public static NodeDetailDto locked(UUID id) {
        return new NodeDetailDto(id, null, null, null, null, null, null, LOCKED);
    }
}
