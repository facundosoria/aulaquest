package com.utn.tpi.roadmap.clients.courses;

import java.time.Instant;
import java.util.UUID;

/**
 * @param contentId material en Courses
 * @param courseSectionId seccion de Courses
 * @param orderIndex posicion de la actividad dentro de la seccion, o null
 * @param title titulo
 * @param type tipo de Courses
 * @param status estado de publicacion
 * @param accessUrl URL firmada, o null
 * @param accessUrlExpiresAt vencimiento, o null
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseMaterial(UUID contentId, UUID courseSectionId, Integer orderIndex, String title, String type,
                             MaterialPublicationStatus status, String accessUrl, Instant accessUrlExpiresAt) {

    /**
     * Material sin orden informado por Courses; el orden de la actividad queda null.
     * @param materialId material en Courses
     * @param sectionId seccion de Courses
     * @param name titulo
     * @param kind tipo de Courses
     * @param publicationStatus estado de publicacion
     * @param url URL firmada, o null
     * @param expiresAt vencimiento, o null
     */
    public CourseMaterial(UUID materialId, UUID sectionId, String name, String kind,
                          MaterialPublicationStatus publicationStatus, String url, Instant expiresAt) {
        this(materialId, sectionId, null, name, kind, publicationStatus, url, expiresAt);
    }

    /**
     * Indica si el material se puede abrir ahora.
     * @return true si está publicado y tiene una URL de acceso
     */
    public boolean isOpenable() {
        return status == MaterialPublicationStatus.PUBLISHED && accessUrl != null && !accessUrl.isBlank();
    }
}
