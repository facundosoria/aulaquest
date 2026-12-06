package com.utn.tpi.roadmap.clients.courses;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Doble en memoria del material de Courses (P-11.6, HT-09). Determinista por
 * sección: cada sección devuelve un material publicado con URL, sin coordinar
 * identificadores con quien lo consuma. Con {@code stub-unavailable=true}
 * simula la caída. Se activa con {@code app.clients.course-materials.mode=stub}.
 */
public final class InMemoryCoursesMaterialClient implements CoursesMaterialClient {

    private static final Logger LOG = LoggerFactory.getLogger(InMemoryCoursesMaterialClient.class);

    /** Caracteres del UUID que arman el título. */
    private static final int TITLE_PREFIX_LENGTH = 8;

    /** Tipo opaco fijo: el doble no conoce los tipos reales de Courses. */
    private static final String STUB_TYPE = "STUB";

    /** Mensaje de la caída simulada, para no repetir el literal. */
    private static final String STUB_UNAVAILABLE_MESSAGE = "stub-unavailable=true";

    /** Configuración externa; solo se usa {@code stubUnavailable}. */
    private final CoursesMaterialProperties properties;

    /**
     * Crea el doble.
     * @param materialProperties configuración externa del cliente
     */
    public InMemoryCoursesMaterialClient(CoursesMaterialProperties materialProperties) {
        this.properties = materialProperties;
        LOG.warn("Cliente de material de Courses en modo STUB (P-11.6): no usar en producción.");
    }

    @Override
    public List<CourseMaterial> materialOf(UUID courseCohortId, Collection<UUID> sectionIds) {
        if (properties.stubUnavailable()) {
            throw new MaterialUnavailableException(new IllegalStateException(STUB_UNAVAILABLE_MESSAGE));
        }
        if (sectionIds == null) {
            return List.of();
        }
        return new LinkedHashSet<>(sectionIds).stream()
                .filter(Objects::nonNull)
                .map(this::describe)
                .collect(Collectors.toList());
    }

    @Override
    public List<CourseMaterial> cohortMaterialOf(UUID courseCohortId) {
        if (properties.stubUnavailable()) {
            throw new MaterialUnavailableException(new IllegalStateException(STUB_UNAVAILABLE_MESSAGE));
        }
        return List.of();
    }

    /**
     * Arma la respuesta determinista de una sección.
     * @param sectionId sección consultada
     * @return un material publicado siempre igual para esa sección
     */
    private CourseMaterial describe(UUID sectionId) {
        UUID contentId = UUID.nameUUIDFromBytes(("material:" + sectionId).getBytes(StandardCharsets.UTF_8));
        return new CourseMaterial(contentId, sectionId,
                "Material " + sectionId.toString().substring(0, TITLE_PREFIX_LENGTH),
                STUB_TYPE, MaterialPublicationStatus.PUBLISHED, "http://gateway/stub/materials/" + contentId, null);
    }
}
