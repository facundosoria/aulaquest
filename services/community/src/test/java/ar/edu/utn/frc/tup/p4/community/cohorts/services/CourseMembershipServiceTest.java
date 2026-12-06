package ar.edu.utn.frc.tup.p4.community.cohorts.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient.CohortMembership;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class CourseMembershipServiceTest {

    private static final UUID COHORT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID USER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private CourseClient courseClient;
    private CourseMembershipService service;

    @BeforeEach
    void setUp() {
        courseClient = mock(CourseClient.class);
        service = new CourseMembershipService(courseClient);
    }

    @Test
    @DisplayName("findRole devuelve el rol cuando el cliente de course confirma membresia activa")
    void findRole_whenActiveRole_returnsRole() {
        when(courseClient.getMembership(COHORT_ID, USER_ID))
                .thenReturn(new CohortMembership(COHORT_ID, "ACTIVE", "STUDENT", Boolean.TRUE));

        Optional<String> role = service.findRole(COHORT_ID, USER_ID);

        assertEquals(Optional.of("STUDENT"), role);
        verify(courseClient).getMembership(COHORT_ID, USER_ID);
    }

    @Test
    @DisplayName("findRole devuelve vacio cuando role es null o blanco")
    void findRole_whenBlankRole_returnsEmpty() {
        when(courseClient.getMembership(COHORT_ID, USER_ID))
                .thenReturn(new CohortMembership(COHORT_ID, "ACTIVE", null, Boolean.FALSE));

        Optional<String> role = service.findRole(COHORT_ID, USER_ID);

        assertTrue(role.isEmpty());
    }

    @Test
    @DisplayName("findRole devuelve vacio cuando role es string en blanco")
    void findRole_whenBlankString_returnsEmpty() {
        when(courseClient.getMembership(COHORT_ID, USER_ID))
                .thenReturn(new CohortMembership(COHORT_ID, "ACTIVE", "   ", Boolean.FALSE));

        Optional<String> role = service.findRole(COHORT_ID, USER_ID);

        assertTrue(role.isEmpty());
    }

    @Test
    @DisplayName("findRole propaga CommunityException de CourseClient (notFound)")
    void findRole_whenCourseNotFound_propagatesException() {
        when(courseClient.getMembership(COHORT_ID, USER_ID))
                .thenThrow(CommunityException.notFound("La cohorte no existe"));

        CommunityException ex = assertThrows(CommunityException.class,
                () -> service.findRole(COHORT_ID, USER_ID));
        assertEquals(ErrorTypes.NOT_FOUND, ex.getType());
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
    }

    @Test
    @DisplayName("findRole propaga serviceUnavailable cuando CourseClient lanza 503")
    void findRole_whenServiceUnavailable_propagatesException() {
        when(courseClient.getMembership(COHORT_ID, USER_ID))
                .thenThrow(CommunityException.serviceUnavailable("course no disponible", 30));

        CommunityException ex = assertThrows(CommunityException.class,
                () -> service.findRole(COHORT_ID, USER_ID));
        assertEquals(ErrorTypes.SERVICE_UNAVAILABLE, ex.getType());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
        assertEquals(30, ex.getRetryAfterSeconds());
    }

    @Test
    @DisplayName("constructor instantiates correctly")
    void constructor_instantiatesCorrectly() {
        CourseMembershipService created = new CourseMembershipService(courseClient);
        assertNotNull(created);
    }

    @Test
    @DisplayName("invalidateMembership delega la invalidacion al cliente de course")
    void invalidateMembership_delegatesToClient() {
        service.invalidateMembership(COHORT_ID, USER_ID);
        verify(courseClient).invalidateMembership(COHORT_ID, USER_ID);
    }
}
