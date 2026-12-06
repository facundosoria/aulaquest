package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortAccessService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseCohortAccessServiceTest {

    @Mock
    private CourseCohortService courseCohortService;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private ArchivedCohortGuard archivedCohortGuard;

    @InjectMocks
    private CourseCohortAccessService accessService;

    /** Course Cohort used in the scenarios. */
    private static final UUID COHORT_ID = UUID.randomUUID();

    /** Professor used in the scenarios. */
    private static final UUID PROFESSOR_ID = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        lenient().when(currentUserProvider.getUserId()).thenReturn(PROFESSOR_ID);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void allowsGestorToManageAnyCohort() {
        when(courseCohortService.exists(COHORT_ID)).thenReturn(true);
        when(courseCohortService.canManageAnyCohort()).thenReturn(true);
        authenticate("GESTOR");

        assertDoesNotThrow(() -> accessService.ensureCanManage(COHORT_ID));

        verify(courseCohortService, never()).hasWriteAccess(any(), any());
    }

    @Test
    void allowsGestorToReadAnyCohortWithoutAnOrganizationHeader() {
        when(courseCohortService.exists(COHORT_ID)).thenReturn(true);
        when(courseCohortService.canManageAnyCohort()).thenReturn(true);
        authenticate("GESTOR");

        assertDoesNotThrow(() -> accessService.ensureCanRead(COHORT_ID));

        verify(courseCohortService, never()).hasWriteAccess(any(), any());
    }

    @Test
    void allowsProfessorWithWriteAccess() {
        when(courseCohortService.exists(COHORT_ID)).thenReturn(true);
        when(courseCohortService.hasWriteAccess(COHORT_ID, PROFESSOR_ID)).thenReturn(true);
        authenticate("PROFESSOR");

        assertDoesNotThrow(() -> accessService.ensureCanManage(COHORT_ID));
    }

    @Test
    void rejectsProfessorWithoutWriteAccess() {
        when(courseCohortService.exists(COHORT_ID)).thenReturn(true);
        when(courseCohortService.hasWriteAccess(COHORT_ID, PROFESSOR_ID)).thenReturn(false);
        authenticate("PROFESSOR");

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> accessService.ensureCanManage(COHORT_ID));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertEquals(CourseCohortAccessService.FORBIDDEN_MESSAGE, exception.getReason());
    }

    @Test
    void rejectsRolesWithoutManagementPermissions() {
        when(courseCohortService.exists(COHORT_ID)).thenReturn(true);
        when(courseCohortService.hasWriteAccess(COHORT_ID, PROFESSOR_ID)).thenReturn(false);
        authenticate("STUDENT");

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> accessService.ensureCanManage(COHORT_ID));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertEquals(CourseCohortAccessService.FORBIDDEN_MESSAGE, exception.getReason());
    }

    @Test
    void rejectsAGestorWhenCohortDoesNotExist() {
        when(courseCohortService.exists(COHORT_ID)).thenReturn(false);
        authenticate("GESTOR");

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> accessService.ensureCanManage(COHORT_ID));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertEquals(CourseCohortAccessService.FORBIDDEN_MESSAGE, exception.getReason());
    }

    @Test
    void allowsStudentWithWriteAccess() {
        when(courseCohortService.exists(COHORT_ID)).thenReturn(true);
        when(courseCohortService.hasWriteAccess(COHORT_ID, PROFESSOR_ID)).thenReturn(true);
        authenticate("STUDENT");

        assertDoesNotThrow(() -> accessService.ensureCanManage(COHORT_ID));
    }

    @Test
    void rejectsAnAdminWithoutTheGlobalManagementPermission() {
        when(courseCohortService.exists(COHORT_ID)).thenReturn(true);
        when(courseCohortService.hasWriteAccess(COHORT_ID, PROFESSOR_ID)).thenReturn(false);
        authenticate("ADMIN");

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> accessService.ensureCanManage(COHORT_ID));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertEquals(CourseCohortAccessService.FORBIDDEN_MESSAGE, exception.getReason());
    }

    @Test
    void allowsAnAdminWithGlobalManagementPermissionToEditRoster() {
        when(courseCohortService.exists(COHORT_ID)).thenReturn(true);
        when(courseCohortService.canManageAnyCohort()).thenReturn(true);
        authenticate("ADMIN");

        assertDoesNotThrow(() -> accessService.ensureCanEdit(COHORT_ID));
    }

    private void authenticate(String... roles) {
        List<SimpleGrantedAuthority> authorities = Arrays.stream(roles)
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                .toList();
        Authentication authentication =
                new UsernamePasswordAuthenticationToken(PROFESSOR_ID.toString(), null, authorities);
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
