package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.TeacherPanelResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.LivesBalanceSource;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentLivesBalance;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.StudentLivesBalanceStore;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.StudentLivesSeeder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.access.AccessDeniedException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests of the teacher panel with the current lives of each student (HU24):
 * the report runs first, the stored lives are added after it in one read, and
 * the students without lives are only handed to the background seed, so a
 * student without data keeps null lives (the front shows "veces agotadas").
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("LivesAwareTeacherPanelService")
class LivesAwareTeacherPanelServiceTest {

    private static final String COURSE = "C-1";
    private static final OffsetDateTime AS_OF = OffsetDateTime.of(2026, 10, 19, 12, 0, 0, 0, ZoneOffset.UTC);

    @Mock
    private TeacherPanelServiceImpl teacherPanelService;

    @Mock
    private StudentLivesBalanceStore livesStore;

    @Mock
    private StudentLivesSeeder livesSeeder;

    private LivesAwareTeacherPanelService service;

    @BeforeEach
    void setUp() {
        service = new LivesAwareTeacherPanelService(teacherPanelService, livesStore, livesSeeder);
    }

    private static StudentActivitySummaryDto student(String studentId) {
        return StudentActivitySummaryDto.builder().courseId(COURSE).studentId(studentId).livesExhausted(1).build();
    }

    private static TeacherPanelResponseDto panel(StudentActivitySummaryDto... students) {
        return TeacherPanelResponseDto.builder().courseId(COURSE).students(List.of(students)).build();
    }

    private static StudentLivesBalance balance(String studentId, Integer current, LivesBalanceSource source) {
        return new StudentLivesBalance(COURSE, studentId, current, source, AS_OF, null, AS_OF);
    }

    @Test
    @DisplayName("Stored lives fill their students, the rest stay null and are handed to the background seed")
    void getTeacherPanel_storedBalances_fillsThemAndRequestsTheSeed() {
        // GIVEN
        when(teacherPanelService.getTeacherPanel(COURSE)).thenReturn(panel(student("s-1"), student("s-2")));
        Map<String, StudentLivesBalance> stored = Map.of("s-1", balance("s-1", 6, LivesBalanceSource.EVENT));
        when(livesStore.findByCourse(COURSE)).thenReturn(stored);

        // WHEN
        TeacherPanelResponseDto result = service.getTeacherPanel(COURSE);

        // THEN
        assertEquals(6, result.getStudents().get(0).getCurrentLives(), "above max_lives is kept as is");
        assertNull(result.getStudents().get(1).getCurrentLives());
        assertEquals(1, result.getStudents().get(1).getLivesExhausted(), "the existing fields are kept");
        verify(livesSeeder).requestSeed(COURSE, List.of("s-1", "s-2"), stored);
    }

    @Test
    @DisplayName("A student without account or rejected by T08 has null lives")
    void getTeacherPanel_rowsWithoutLives_leaveNull() {
        // GIVEN
        when(teacherPanelService.getTeacherPanel(COURSE)).thenReturn(panel(student("s-1"), student("s-2")));
        when(livesStore.findByCourse(COURSE)).thenReturn(Map.of(
                "s-1", balance("s-1", null, LivesBalanceSource.NO_ACCOUNT),
                "s-2", balance("s-2", null, LivesBalanceSource.LOOKUP_FAILED)));

        // WHEN
        TeacherPanelResponseDto result = service.getTeacherPanel(COURSE);

        // THEN
        assertNull(result.getStudents().get(0).getCurrentLives());
        assertNull(result.getStudents().get(1).getCurrentLives());
    }

    @Test
    @DisplayName("When the stored lives cannot be read the panel is served without lives and nothing is seeded")
    void getTeacherPanel_storeUnreadable_servesPanelWithoutSeeding() {
        // GIVEN
        TeacherPanelResponseDto report = panel(student("s-1"));
        when(teacherPanelService.getTeacherPanel(COURSE)).thenReturn(report);
        when(livesStore.findByCourse(COURSE)).thenThrow(new DataAccessResourceFailureException("pool exhausted"));

        // WHEN
        TeacherPanelResponseDto result = service.getTeacherPanel(COURSE);

        // THEN
        assertSame(report, result);
        assertNull(result.getStudents().get(0).getCurrentLives());
        verifyNoInteractions(livesSeeder);
    }

    @Test
    @DisplayName("A panel without students reads no lives")
    void getTeacherPanel_noStudents_readsNoLives() {
        // GIVEN
        when(teacherPanelService.getTeacherPanel(COURSE)).thenReturn(panel());

        // WHEN
        service.getTeacherPanel(COURSE);

        // THEN
        verifyNoInteractions(livesStore, livesSeeder);
    }

    @Test
    @DisplayName("A denied report never reads nor seeds lives: access is checked first")
    void getTeacherPanel_accessDenied_propagatesWithoutLives() {
        // GIVEN
        when(teacherPanelService.getTeacherPanel(COURSE)).thenThrow(new AccessDeniedException("denied"));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> service.getTeacherPanel(COURSE));
        verifyNoInteractions(livesStore, livesSeeder);
    }

    @Test
    @DisplayName("A student without id is skipped and the seed gets only the known ids")
    void getTeacherPanel_studentWithoutId_isSkipped() {
        // GIVEN
        when(teacherPanelService.getTeacherPanel(COURSE)).thenReturn(panel(student(null), student("s-1")));
        when(livesStore.findByCourse(COURSE)).thenReturn(Map.of());

        // WHEN
        TeacherPanelResponseDto result = service.getTeacherPanel(COURSE);

        // THEN
        verify(livesSeeder).requestSeed(COURSE, List.of("s-1"), Map.of());
        assertNull(result.getStudents().get(0).getCurrentLives());
    }

    @Test
    @DisplayName("The lives are looked up with the course id the report resolved")
    void getTeacherPanel_trimmedCourse_usesTheReportCourse() {
        // GIVEN
        when(teacherPanelService.getTeacherPanel(" C-1 ")).thenReturn(panel(student("s-1")));
        when(livesStore.findByCourse(COURSE)).thenReturn(Map.of());

        // WHEN
        service.getTeacherPanel(" C-1 ");

        // THEN
        verify(livesStore).findByCourse(COURSE);
        verify(livesSeeder).requestSeed(COURSE, List.of("s-1"), Map.of());
    }
}
