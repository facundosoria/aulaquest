package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.ProgressScope;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.XpScopeService.CohortXp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * XP can be counted per course (the student's running total) or per roadmap (the ledger of
 * XP movements). Only a roadmap with {@code ProgressScope.ROADMAP} that was addressed
 * explicitly by id gets its own scope; everything else rolls up to the course.
 */
class XpScopeServiceTest {

    private static final UUID COHORT = UUID.randomUUID();

    private static final UUID STUDENT = UUID.randomUUID();

    private RoadmapRepository roadmaps;

    private XpMovementRepository movements;

    private XpScopeService service;

    @BeforeEach
    void setUp() {
        roadmaps = mock(RoadmapRepository.class);
        movements = mock(XpMovementRepository.class);
        service = new XpScopeService(roadmaps, movements);
    }

    private static RoadmapEntity roadmap(ProgressScope scope) {
        RoadmapEntity roadmap = new RoadmapEntity();
        ReflectionTestUtils.setField(roadmap, "id", UUID.randomUUID());
        roadmap.setCourseCohortId(COHORT);
        roadmap.setProgressScope(scope);
        return roadmap;
    }

    private static StudentCourseEntity enrollment(long totalXp) {
        StudentCourseEntity enrollment = mock(StudentCourseEntity.class);
        when(enrollment.getStudentId()).thenReturn(STUDENT);
        when(enrollment.getTotalXp()).thenReturn(totalXp);
        return enrollment;
    }

    @Test
    @DisplayName("a primary-roadmap reference resolves to the course scope without touching the database")
    void primaryReferenceIsCourseScoped() {
        XpScope scope = service.scopeOf(RoadmapRef.primaryOf(COHORT, null));

        assertTrue(scope.isCourse());
        assertEquals(COHORT, scope.courseCohortId());
        verifyNoInteractions(roadmaps);
    }

    @Test
    @DisplayName("an explicit reference to a ROADMAP-scoped roadmap gets its own scope")
    void ownScope() {
        RoadmapEntity roadmap = roadmap(ProgressScope.ROADMAP);
        when(roadmaps.findById(roadmap.getId())).thenReturn(Optional.of(roadmap));

        XpScope scope = service.scopeOf(RoadmapRef.of(roadmap));

        assertFalse(scope.isCourse());
        assertEquals(roadmap.getId(), scope.ownRoadmapId());
    }

    @Test
    @DisplayName("a COURSE-scoped roadmap still counts toward the course even when addressed by id")
    void courseScopedRoadmapRollsUp() {
        RoadmapEntity roadmap = roadmap(ProgressScope.COURSE);
        when(roadmaps.findById(roadmap.getId())).thenReturn(Optional.of(roadmap));

        assertTrue(service.scopeOf(RoadmapRef.of(roadmap)).isCourse());
    }

    @Test
    @DisplayName("an unknown roadmap id raises the reference's not-found error")
    void unknownRoadmap() {
        UUID missing = UUID.randomUUID();
        when(roadmaps.findById(missing)).thenReturn(Optional.empty());

        ApiException failure = assertThrows(ApiException.class,
                () -> service.scopeOf(new RoadmapRef(COHORT, missing, true)));

        assertEquals("roadmap.not-found-by-id", failure.getMessageKey());
    }

    @Test
    @DisplayName("course XP is the enrollment total; roadmap XP is the ledger sum")
    void xpOfDependsOnScope() {
        UUID roadmapId = UUID.randomUUID();
        when(movements.sumXp(roadmapId, STUDENT)).thenReturn(40L);
        StudentCourseEntity enrollment = enrollment(900);

        assertEquals(900, service.xpOf(XpScope.ofCourse(COHORT), enrollment));
        assertEquals(40, service.xpOf(new XpScope(COHORT, roadmapId), enrollment));
    }

    @Test
    @DisplayName("roadmap ids of a roadmap scope are just that roadmap; a course scope lists COURSE-scoped ones")
    void roadmapIdsOf() {
        UUID own = UUID.randomUUID();
        assertEquals(List.of(own), service.roadmapIdsOf(new XpScope(COHORT, own)));

        RoadmapEntity first = roadmap(ProgressScope.COURSE);
        RoadmapEntity second = roadmap(ProgressScope.COURSE);
        when(roadmaps.findAllByCourseCohortIdAndProgressScope(COHORT, ProgressScope.COURSE))
                .thenReturn(List.of(first, second));

        assertEquals(List.of(first.getId(), second.getId()), service.roadmapIdsOf(XpScope.ofCourse(COHORT)));
    }

    @Test
    @DisplayName("cohort XP for a roadmap scope reads the ledger once and defaults missing students to 0")
    void cohortXpFromLedger() {
        UUID roadmapId = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        List<Object[]> rows = new ArrayList<>();
        rows.add(new Object[] {STUDENT, 75L});
        rows.add(new Object[] {other, 5});
        when(movements.sumXpByStudent(roadmapId)).thenReturn(rows);

        CohortXp cohort = service.cohortXpOf(new XpScope(COHORT, roadmapId));

        assertEquals(75, cohort.xpOf(enrollment(9999)));
        StudentCourseEntity silent = mock(StudentCourseEntity.class);
        when(silent.getStudentId()).thenReturn(UUID.randomUUID());
        assertEquals(0, cohort.xpOf(silent));
        assertEquals(List.of(roadmapId), cohort.roadmapIds());
    }

    @Test
    @DisplayName("cohort XP for the course scope ignores the ledger and uses each enrollment total")
    void cohortXpFromEnrollments() {
        when(roadmaps.findAllByCourseCohortIdAndProgressScope(COHORT, ProgressScope.COURSE)).thenReturn(List.of());

        CohortXp cohort = service.cohortXpOf(XpScope.ofCourse(COHORT));

        assertEquals(900, cohort.xpOf(enrollment(900)));
    }
}
