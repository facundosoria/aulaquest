package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.models.Section;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Foto de las comisiones de una cohorte, ya leída de Courses (HU-44, T-44.2).
 * Separa la carga, que consulta a Courses una vez por cohorte, de la
 * evaluación por alumno, que no usa la red: quien necesite resolver a muchos
 * alumnos de la misma cohorte carga una vez y evalúa por cada uno. Las
 * unidades ocultas, o con algún ancestro oculto, no forman parte de la foto
 * visible de ningún alumno.
 * @param sections unidades del roadmap, en orden
 * @param groupsByStudent comisiones de cada alumno de la cohorte
 * @param restrictionsByCourseSection restricción por comisión de cada sección de Courses
 */
@SuppressWarnings("PMD.CommentSize")
public record CohortGroupContext(List<Section> sections, Map<UUID, List<CourseGroup>> groupsByStudent,
                                 Map<UUID, SectionGroupRestriction> restrictionsByCourseSection) {

    /** Copia defensiva de la foto. */
    public CohortGroupContext {
        sections = List.copyOf(sections);
        groupsByStudent = Map.copyOf(groupsByStudent);
        restrictionsByCourseSection = Map.copyOf(restrictionsByCourseSection);
    }

    /**
     * Unidades de un alumno en cada una de sus comisiones. Un alumno que
     * Courses no lista se trata como sin comisión. Una unidad oculta, o con
     * algún ancestro oculto, no se ofrece en ninguna comisión.
     * @param studentId alumno
     * @return las unidades por comisión, las generales y las no resueltas
     */
    public StudentGroupUnits unitsOf(UUID studentId) {
        List<CourseGroup> studentGroups = groupsByStudent.getOrDefault(studentId, List.of());
        List<Section> visibleSections = visibleSections();
        List<GroupUnits> units = studentGroups.stream()
                .map(group -> new GroupUnits(group, visibleSections.stream()
                        .filter(section -> restrictionOf(section)
                                .map(restriction -> GroupVisibilityRules.isVisibleIn(
                                        group.id(), restriction))
                                .orElse(false))
                        .map(Section::getId)
                        .toList()))
                .toList();
        List<UUID> withoutGroupRestriction = visibleSections.stream()
                .filter(section -> restrictionOf(section)
                        .map(restriction -> !restriction.restrictsByGroup())
                        .orElse(false))
                .map(Section::getId)
                .toList();
        return new StudentGroupUnits(units, withoutGroupRestriction, unresolvedSectionIds());
    }

    /**
     * Unidades que entran en la vista de una comisión para el staff: las
     * generales y las restringidas a ella. A diferencia del alumno, no quita
     * las ocultas (el docente las sigue editando). Las no resueltas no entran.
     * @param groupId comisión cuya vista se arma
     * @return las unidades de la comisión, en orden
     */
    public List<UUID> sectionIdsOfGroup(UUID groupId) {
        return sections.stream()
                .filter(section -> restrictionOf(section)
                        .map(restriction -> GroupVisibilityRules.isVisibleIn(groupId, restriction))
                        .orElse(false))
                .map(Section::getId)
                .toList();
    }

    /**
     * Unidades con sección asociada que Courses no encontró. Las ocultas no
     * se informan como no resueltas: no llegan a ninguna vista.
     * @return las unidades no resueltas, en orden
     */
    public List<UUID> unresolvedSectionIds() {
        return visibleSections().stream()
                .filter(section -> restrictionOf(section).isEmpty())
                .map(Section::getId)
                .toList();
    }

    /**
     * Unidades que el alumno puede ver: visibles ellas y toda su cadena de
     * ancestros. Una unidad con un padre ausente de la foto se considera oculta.
     * @return las unidades visibles, en orden
     */
    private List<Section> visibleSections() {
        Map<UUID, Section> byId = sections.stream()
                .collect(Collectors.toMap(Section::getId, section -> section));
        return sections.stream().filter(section -> isVisibleToStudent(section, byId)).toList();
    }

    /**
     * Si la unidad y todos sus ancestros son visibles.
     * @param section unidad evaluada
     * @param byId unidades de la foto por id
     * @return true si el alumno la ve
     */
    private static boolean isVisibleToStudent(Section section, Map<UUID, Section> byId) {
        Section current = section;
        while (current != null) {
            if (!current.isVisible()) {
                return false;
            }
            UUID parentId = current.getParentSectionId();
            if (parentId == null) {
                return true;
            }
            current = byId.get(parentId);
            if (current == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * Restricción por comisión de una unidad. Distingue la unidad manual, que
     * es general, de la que tiene una sección que Courses no encontró.
     * @param section unidad del roadmap
     * @return la restricción a evaluar; vacío si la unidad no se pudo resolver
     */
    private Optional<SectionGroupRestriction> restrictionOf(Section section) {
        if (section.getCourseSectionId() == null) {
            return Optional.of(SectionGroupRestriction.NONE);
        }
        return Optional.ofNullable(restrictionsByCourseSection.get(section.getCourseSectionId()));
    }
}
