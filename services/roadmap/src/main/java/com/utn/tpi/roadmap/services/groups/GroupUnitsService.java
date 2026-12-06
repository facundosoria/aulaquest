package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.models.Roadmap;
import com.utn.tpi.roadmap.models.Section;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.RoadmapRef;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Unidades que un alumno ve en cada una de sus comisiones (HU-44, T-44.1).
 * Cruza las comisiones del alumno con las condiciones {@code GROUP} de la
 * sección de Courses de cada unidad (por {@code course_section_id}). Solo
 * lectura: no decide desbloqueos ni toca el progreso, y no evalúa
 * {@code DATE} ni {@code SECTION_COMPLETED}.
 * Deuda: Courses se consulta dentro de la transacción y sin caché.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class GroupUnitsService {

    /** Roadmaps vigentes. */
    private final RoadmapRepository roadmaps;

    /** Comisiones de Courses (T-10.2). */
    private final CourseGroupsClient groups;

    /** Restricciones de sección de Courses. */
    private final CourseRestrictionsClient restrictions;

    /**
     * Unidades del alumno en cada una de sus comisiones. Una unidad manual
     * (sin sección de Courses) es general. Una unidad con sección asociada
     * que Courses no encuentra queda como no resuelta: no se muestra en
     * ninguna vista, porque no se puede saber si estaba restringida.
     * @param courseCohortId cohorte del roadmap
     * @param studentId alumno
     * @return las unidades por comisión, las generales y las no resueltas
     * @throws ApiException 404 si la cohorte no tiene roadmap; 503 si Courses no responde
     */
    @Transactional(readOnly = true)
    public StudentGroupUnits unitsOf(UUID courseCohortId, UUID studentId) {
        return contextOf(courseCohortId).unitsOf(studentId);
    }

    /**
     * Lee de Courses, una sola vez, lo necesario para resolver las comisiones
     * de toda la cohorte (T-44.2). La evaluación por alumno se hace después
     * sobre la foto, sin más llamadas.
     * @param courseCohortId cohorte del roadmap
     * @return la foto de comisiones y restricciones de la cohorte
     * @throws ApiException 404 si la cohorte no tiene roadmap; 503 si Courses no responde
     */
    @Transactional(readOnly = true)
    public CohortGroupContext contextOf(UUID courseCohortId) {
        Roadmap roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(courseCohortId).map(RoadmapEntity::toModel)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "roadmap.not-found", courseCohortId));
        return contextOf(courseCohortId, roadmap);
    }

    /**
     * Como {@link #contextOf(UUID)}, sobre las unidades del roadmap que
     * resolvió la ruta (T-17.2): las comisiones siguen siendo las del curso.
     * @param ref roadmap principal del curso o pedido por id
     * @return la foto de comisiones y restricciones del roadmap
     * @throws ApiException 404 si no hay roadmap; 503 si Courses no responde
     */
    @Transactional(readOnly = true)
    public CohortGroupContext contextOf(RoadmapRef ref) {
        Roadmap roadmap = roadmaps.findById(ref.requireRoadmapId()).map(RoadmapEntity::toModel)
                .orElseThrow(ref::notFound);
        return contextOf(ref.courseCohortId(), roadmap);
    }

    /**
     * Foto de comisiones y restricciones de las unidades de un roadmap.
     * @param courseCohortId cohorte del roadmap
     * @param roadmap roadmap con sus unidades
     * @return la foto
     */
    private CohortGroupContext contextOf(UUID courseCohortId, Roadmap roadmap) {
        List<Section> sections = roadmap.getSections();
        Map<UUID, List<CourseGroup>> groupsByStudent = groups.groupsByStudent(courseCohortId);
        Map<UUID, SectionGroupRestriction> byCourseSection = restrictions.restrictionsOf(sections.stream()
                .map(Section::getCourseSectionId)
                .filter(Objects::nonNull)
                .toList());
        CohortGroupContext context = new CohortGroupContext(sections, groupsByStudent, byCourseSection);
        List<UUID> unresolved = context.unresolvedSectionIds();
        if (!unresolved.isEmpty()) {
            log.warn("Cohorte {}: Courses no encontró la sección de {} unidades; no se muestran: {}",
                    courseCohortId, unresolved.size(), unresolved);
        }
        return context;
    }
}
