package ar.edu.utn.frc.tup.p4.reporting.services.access;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
class ReportScopeTest {

    @Test
    @DisplayName("all - platform scope has no course")
    void all_platformScope_hasNoCourse() {
        // GIVEN / WHEN
        ReportScope scope = ReportScope.all();

        // THEN
        assertTrue(scope.isAllCourses());
        assertNull(scope.getCourseId());
    }

    @Test
    @DisplayName("ofCourse - valid course id builds a single-course scope")
    void ofCourse_validCourseId_buildsCourseScope() {
        // GIVEN
        String courseId = "course-1";

        // WHEN
        ReportScope scope = ReportScope.ofCourse(courseId);

        // THEN
        assertFalse(scope.isAllCourses());
        assertEquals(courseId, scope.getCourseId());
    }

    @Test
    @DisplayName("ofCourse - null course id is rejected")
    void ofCourse_nullCourseId_throwsIllegalArgument() {
        // GIVEN / WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> ReportScope.ofCourse(null));
    }

    @Test
    @DisplayName("ofCourse - blank course id is rejected")
    void ofCourse_blankCourseId_throwsIllegalArgument() {
        // GIVEN / WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> ReportScope.ofCourse("  "));
    }
}
