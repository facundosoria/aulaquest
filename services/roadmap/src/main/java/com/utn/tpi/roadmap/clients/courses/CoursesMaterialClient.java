package com.utn.tpi.roadmap.clients.courses;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Lectura por lote del material y las actividades de Courses (HU-42, HU-46,
 * P-11.6). Una unidad de 20 nodos = 1 request, no 20. También valida el
 * vínculo de un nodo (HU-04, T-04.2); el vínculo sigue siendo solo
 * {@code content_id}.
 */
public interface CoursesMaterialClient {

    /**
     * Trae el material de varias secciones en una sola llamada.
     * @param courseCohortId cohorte dueña de las secciones
     * @param sectionIds secciones a leer; vacío no genera llamada
     * @return los materiales; lista vacía si Courses no devolvió ninguno
     * @throws MaterialUnavailableException si Courses no responde
     */
    List<CourseMaterial> materialOf(UUID courseCohortId, Collection<UUID> sectionIds);

    /**
     * Trae materiales creados directamente en la cohorte (sin sección).
     * @param courseCohortId cohorte dueña del material
     * @return los materiales de cohorte; lista vacía si Courses no devolvió ninguno
     * @throws MaterialUnavailableException si Courses no responde
     */
    List<CourseMaterial> cohortMaterialOf(UUID courseCohortId);
}
