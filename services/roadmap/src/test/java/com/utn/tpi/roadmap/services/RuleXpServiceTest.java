package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.ProgressScope;
import com.utn.tpi.roadmap.models.XpSourceType;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU-58, T-58.1 y T-20.2: el XP con el que se evalúa el XP mínimo sale del roadmap de la regla:
 * el total del curso si es COURSE, el ledger propio si es ROADMAP, y en lote para el congelado.
 */
@ExtendWith(MockitoExtension.class)
class RuleXpServiceTest {

    @Mock
    private RoadmapRepository roadmaps;

    @Mock
    private XpMovementRepository movements;

    @Mock
    private StudentCourseRepository studentCourses;

    private RuleXpService service;

    private final UUID course = UUID.randomUUID();

    private final UUID roadmapId = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private RoadmapEntity roadmap;

    @BeforeEach
    void setUp() {
        service = new RuleXpService(new XpScopeService(roadmaps, movements), studentCourses, movements);
        roadmap = new RoadmapEntity();
        ReflectionTestUtils.setField(roadmap, "id", roadmapId);
        roadmap.setCourseCohortId(course);
    }

    private StudentCourseEntity enrollment(UUID studentId, long totalXp) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setTotalXp(totalXp);
        return state;
    }

    @Test
    @DisplayName("un roadmap COURSE mide el total del curso y no mira el ledger")
    void courseRoadmapUsesTheCourseTotal() {
        when(studentCourses.findByCourseCohortIdAndStudentId(course, student))
                .thenReturn(Optional.of(enrollment(student, 480L)));

        assertEquals(480L, service.xpOf(roadmap, student));
        verify(movements, never()).sumXp(roadmapId, student);
    }

    @Test
    @DisplayName("un roadmap ROADMAP mide su propio ledger y no el total del curso")
    void ownRoadmapUsesItsLedger() {
        roadmap.setProgressScope(ProgressScope.ROADMAP);
        when(studentCourses.findByCourseCohortIdAndStudentId(course, student))
                .thenReturn(Optional.of(enrollment(student, 900L)));
        when(movements.sumXp(roadmapId, student)).thenReturn(120L);

        assertEquals(120L, service.xpOf(roadmap, student));
    }

    @Test
    @DisplayName("quien no está inscripto tiene 0 XP, en los dos modos")
    void aStudentWithoutEnrollmentHasNoXp() {
        when(studentCourses.findByCourseCohortIdAndStudentId(course, student)).thenReturn(Optional.empty());

        assertEquals(0L, service.xpOf(roadmap, student));
        roadmap.setProgressScope(ProgressScope.ROADMAP);
        assertEquals(0L, service.xpOf(roadmap, student));
        verify(movements, never()).sumXp(roadmapId, student);
    }

    @Test
    @DisplayName("un roadmap COURSE descuenta el XP de cofre: comprar XP no abre nodos (#476)")
    void courseRoadmapLeavesOutChestXp() {
        when(studentCourses.findByCourseCohortIdAndStudentId(course, student))
                .thenReturn(Optional.of(enrollment(student, 480L)));
        when(movements.sumCourseXpBySource(course, student, XpSourceType.MARKET_CHEST)).thenReturn(150L);

        assertEquals(330L, service.xpOf(roadmap, student));
    }

    @Test
    @DisplayName("un roadmap ROADMAP no consulta el XP de cofre: su ledger propio nunca lo tiene")
    void ownRoadmapNeverLooksForChestXp() {
        roadmap.setProgressScope(ProgressScope.ROADMAP);
        when(studentCourses.findByCourseCohortIdAndStudentId(course, student))
                .thenReturn(Optional.of(enrollment(student, 900L)));
        when(movements.sumXp(roadmapId, student)).thenReturn(120L);

        assertEquals(120L, service.xpOf(roadmap, student));
        verify(movements, never()).sumCourseXpBySource(any(), any(), any());
    }

    @Test
    @DisplayName("quien no está inscripto no dispara la consulta del XP de cofre")
    void aStudentWithoutEnrollmentSkipsTheChestQuery() {
        when(studentCourses.findByCourseCohortIdAndStudentId(course, student)).thenReturn(Optional.empty());

        assertEquals(0L, service.xpOf(roadmap, student));
        verify(movements, never()).sumCourseXpBySource(any(), any(), any());
    }
}
