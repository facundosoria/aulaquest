package com.utn.tpi.roadmap.clients.courses;

import java.util.UUID;

/**
 * Sección de una cohorte en Courses, reducida a lo que usa el roadmap.
 * @param id identificador de la sección en Courses
 * @param title título visible
 * @param orderIndex posición: entre las raíces de la cohorte, o entre las
 *                   hermanas de su padre en una subsección
 * @param visible false si está oculta: la unidad se oculta, no se da de baja
 * @param parentId sección de Courses que la contiene (HU-58); null en una raíz
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseSection(UUID id, String title, int orderIndex, boolean visible, UUID parentId) {

    /**
     * Sección raíz visible (el caso normal de Courses y de las pruebas).
     * @param sectionId identificador de la sección en Courses
     * @param sectionTitle título visible
     * @param position posición dentro de la cohorte
     */
    public CourseSection(UUID sectionId, String sectionTitle, int position) {
        this(sectionId, sectionTitle, position, true, null);
    }

    /**
     * Sección raíz, visible u oculta.
     * @param sectionId identificador de la sección en Courses
     * @param sectionTitle título visible
     * @param position posición dentro de la cohorte
     * @param isVisible false si está oculta
     */
    public CourseSection(UUID sectionId, String sectionTitle, int position, boolean isVisible) {
        this(sectionId, sectionTitle, position, isVisible, null);
    }

    /**
     * Si es una subsección de otra sección de Courses.
     * @return true si tiene padre
     */
    public boolean isSubsection() {
        return parentId != null;
    }
}
