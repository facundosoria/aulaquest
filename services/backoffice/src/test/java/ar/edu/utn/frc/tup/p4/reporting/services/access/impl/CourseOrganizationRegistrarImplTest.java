package ar.edu.utn.frc.tup.p4.reporting.services.access.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the course ownership registration that the report access
 * triggers when Courses confirms a teaching membership.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class CourseOrganizationRegistrarImplTest {

    private static final String COURSE = "2bee96b9-b7c1-46b8-a397-1a9ac427d506";
    private static final UUID ORGANIZATION_A = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID ORGANIZATION_B = UUID.fromString("20000000-0000-4000-8000-000000000002");

    @Mock
    private CourseOrganizationRepository courseOrganizationRepository;

    @InjectMocks
    private CourseOrganizationRegistrarImpl registrar;

    @Test
    @DisplayName("A new course is stored for the organization and the registration succeeds")
    void register_newCourse_storesItAndReturnsTrue() {
        // GIVEN
        when(courseOrganizationRepository.insertIfAbsent(COURSE, ORGANIZATION_A)).thenReturn(1);
        when(courseOrganizationRepository.findById(COURSE)).thenReturn(Optional.of(owned(ORGANIZATION_A)));

        // WHEN
        boolean registered = registrar.register(COURSE, ORGANIZATION_A);

        // THEN
        assertTrue(registered);
        verify(courseOrganizationRepository).insertIfAbsent(COURSE, ORGANIZATION_A);
    }

    @Test
    @DisplayName("A course already stored for the same organization is still a success (a concurrent request)")
    void register_courseAlreadyOwnedBySameOrganization_returnsTrue() {
        // GIVEN: the insert finds the row (0 inserted) and the owner is the same
        when(courseOrganizationRepository.insertIfAbsent(COURSE, ORGANIZATION_A)).thenReturn(0);
        when(courseOrganizationRepository.findById(COURSE)).thenReturn(Optional.of(owned(ORGANIZATION_A)));

        // WHEN / THEN
        assertTrue(registrar.register(COURSE, ORGANIZATION_A));
    }

    @Test
    @DisplayName("A course owned by another organization is refused and the first owner is kept")
    void register_courseOwnedByAnotherOrganization_returnsFalse() {
        // GIVEN
        when(courseOrganizationRepository.insertIfAbsent(COURSE, ORGANIZATION_A)).thenReturn(0);
        when(courseOrganizationRepository.findById(COURSE)).thenReturn(Optional.of(owned(ORGANIZATION_B)));

        // WHEN / THEN
        assertFalse(registrar.register(COURSE, ORGANIZATION_A));
    }

    @Test
    @DisplayName("A course that cannot be read back after the insert is not registered")
    void register_courseMissingAfterInsert_returnsFalse() {
        // GIVEN
        when(courseOrganizationRepository.insertIfAbsent(COURSE, ORGANIZATION_A)).thenReturn(0);
        when(courseOrganizationRepository.findById(COURSE)).thenReturn(Optional.empty());

        // WHEN / THEN
        assertFalse(registrar.register(COURSE, ORGANIZATION_A));
    }

    @Test
    @DisplayName("A null or blank course, or one longer than its column, never reaches the database")
    void register_unusableCourse_returnsFalseWithoutTouchingTheRepository() {
        // GIVEN: 65 characters, one more than the 64 of the column
        String tooLong = "x".repeat(65);

        // WHEN / THEN
        assertFalse(registrar.register(null, ORGANIZATION_A));
        assertFalse(registrar.register("  ", ORGANIZATION_A));
        assertFalse(registrar.register(tooLong, ORGANIZATION_A));
        verifyNoInteractions(courseOrganizationRepository);
    }

    @Test
    @DisplayName("Without an organization nothing is stored")
    void register_nullOrganization_returnsFalseWithoutTouchingTheRepository() {
        // WHEN / THEN
        assertFalse(registrar.register(COURSE, null));
        verifyNoInteractions(courseOrganizationRepository);
    }

    @Test
    @DisplayName("A course identifier with surrounding whitespace is sanitized and stored trimmed")
    void register_whitespaceSurroundedCourse_trimsAndRegisters() {
        // GIVEN
        final String rawCourse = "  " + COURSE + "  ";
        when(courseOrganizationRepository.insertIfAbsent(COURSE, ORGANIZATION_A)).thenReturn(1);
        when(courseOrganizationRepository.findById(COURSE)).thenReturn(Optional.of(owned(ORGANIZATION_A)));

        // WHEN
        boolean registered = registrar.register(rawCourse, ORGANIZATION_A);

        // THEN
        assertTrue(registered);
        verify(courseOrganizationRepository).insertIfAbsent(COURSE, ORGANIZATION_A);
        verify(courseOrganizationRepository).findById(COURSE);
    }

    private static CourseOrganization owned(UUID organizationId) {
        CourseOrganization course = new CourseOrganization();
        course.setCourseId(COURSE);
        course.setOrganizationId(organizationId);
        return course;
    }
}
