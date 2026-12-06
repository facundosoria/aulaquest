package com.utn.tpi.roadmap.clients.motor;

import com.utn.tpi.roadmap.models.NodeType;

import java.util.UUID;

/**
 * Detalle de un desafío del Motor leído por id (HU-47, T2).
 * A diferencia del pool, conserva el estado del ciclo de vida para poder
 * rechazar un desafío que no está publicado.
 * @param id identificador del desafío en el Motor
 * @param status estado del ciclo de vida ({@code PUBLISHED}, {@code DRAFT}, ...)
 * @param nodeType tipo del desafío traducido a nodo, o null si es desconocido
 * @param authorId autor del desafío, o null si el catálogo no lo informa
 */
@SuppressWarnings("PMD.CommentSize")
public record MotorChallengeDetail(UUID id, String status, NodeType nodeType, UUID authorId) {

    /** Valida que el detalle tenga un identificador. */
    public MotorChallengeDetail {
        if (id == null) {
            throw new IllegalArgumentException("El desafío necesita id");
        }
    }

    /**
     * Indica si el desafío está publicado.
     * @return true si el estado es {@code PUBLISHED}
     */
    public boolean isPublished() {
        return "PUBLISHED".equals(status);
    }

    /**
     * Indica si el desafío sigue en borrador.
     * Se puede asignar al nodo, pero el nodo no puede estar disponible: el
     * alumno vería "Este desafío no está disponible".
     * @return true si el estado es {@code DRAFT}
     */
    public boolean isDraft() {
        return "DRAFT".equals(status);
    }

    /**
     * Indica si el desafío se puede asignar a un nodo: publicado o en borrador.
     * Un borrador se asigna para armar el nodo mientras se termina el desafío;
     * el alta lo crea no disponible y rechaza {@code available=true}.
     * @return true si el estado es {@code PUBLISHED} o {@code DRAFT}
     */
    public boolean isAssignable() {
        return isPublished() || isDraft();
    }
}
