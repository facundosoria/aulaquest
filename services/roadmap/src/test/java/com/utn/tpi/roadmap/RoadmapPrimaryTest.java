package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.GraphService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-17.1 (HT-17, DEC-017): un curso admite varios roadmaps con un solo
 * principal, y las operaciones por curso siguen resolviendo el principal.
 * Corre sobre la migración real (Flyway en H2); la base es compartida, así que
 * cada caso usa su propia cohorte.
 */
@SpringBootTest
class RoadmapPrimaryTest {

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private GraphService graphService;

    @Autowired
    private JdbcTemplate jdbc;

    private final UUID course = UUID.randomUUID();

    /** Un segundo roadmap no principal en el mismo curso se guarda. */
    @Test
    void aCourseKeepsTwoRoadmaps() {
        RoadmapEntity primary = roadmaps.saveAndFlush(roadmap(course, true));
        RoadmapEntity secondary = roadmaps.saveAndFlush(roadmap(course, false));

        assertEquals(2, jdbc.queryForObject(
                "SELECT count(*) FROM roadmap WHERE course_cohort_id = ?", Integer.class, course));
        assertEquals(primary.getId(), roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow().getId());
        assertEquals(course, roadmaps.findById(secondary.getId()).orElseThrow().getCourseCohortId());
    }

    /** Un segundo principal en el mismo curso lo rechaza la base. */
    @Test
    void aSecondPrimaryInTheSameCourseIsRejected() {
        roadmaps.saveAndFlush(roadmap(course, true));

        assertThrows(DataIntegrityViolationException.class, () -> roadmaps.saveAndFlush(roadmap(course, true)));
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM roadmap WHERE course_cohort_id = ?", Integer.class, course));
    }

    /** El índice es por curso: cursos distintos tienen cada uno su principal. */
    @Test
    void primariesOfDifferentCoursesDoNotCollide() {
        UUID otherCourse = UUID.randomUUID();
        roadmaps.saveAndFlush(roadmap(course, true));

        roadmaps.saveAndFlush(roadmap(otherCourse, true));

        assertTrue(roadmaps.findByCourseCohortIdAndPrimaryTrue(otherCourse).isPresent());
    }

    /** El primer roadmap que crea el editor para un curso queda como principal. */
    @Test
    void theFirstRoadmapCreatedForACourseIsPrimary() {
        graphService.createSection(course, new SectionRequest("Unidad 1", 1));

        assertTrue(roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow().isPrimary());
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM roadmap WHERE course_cohort_id = ?", Integer.class, course));
    }

    /**
     * Con un roadmap no principal en el curso, la lectura y la edición por curso
     * siguen yendo al principal (sin IncorrectResultSizeDataAccessException).
     */
    @Test
    void courseRoutesKeepResolvingThePrimary() {
        SectionResponse first = graphService.createSection(course, new SectionRequest("Unidad 1", 1));
        UUID primaryId = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow().getId();
        roadmaps.saveAndFlush(roadmap(course, false));

        SectionResponse second = graphService.createSection(course, new SectionRequest("Unidad 2", 2));
        RoadmapResponse read = graphService.getRoadmap(course);

        assertEquals(primaryId, read.id());
        assertEquals(2, read.sections().size());
        assertEquals(first.id(), read.sections().get(0).id());
        assertEquals(second.id(), read.sections().get(1).id());
    }

    private static RoadmapEntity roadmap(UUID courseCohortId, boolean primary) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseCohortId);
        roadmap.setPrimary(primary);
        // Nombre único (V45): estos casos prueban solo el índice del principal.
        roadmap.setName("Roadmap " + UUID.randomUUID());
        return roadmap;
    }
}
