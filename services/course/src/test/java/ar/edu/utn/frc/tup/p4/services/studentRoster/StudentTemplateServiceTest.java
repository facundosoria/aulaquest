package ar.edu.utn.frc.tup.p4.services.studentRoster;

import ar.edu.utn.frc.tup.p4.dtos.StudentRosterPageResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.mappers.StudentRosterMapper;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortNameSearch;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortAccessService;
import ar.edu.utn.frc.tup.p4.services.studentRoster.StudentTemplateService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StudentTemplateServiceTest {

    @Mock
    private StudentRosterRepository rosterRepository;

    @Mock
    private CourseCohortAccessService accessService;

    @Mock
    private StudentRosterNames rosterNames;

    @Mock
    private CohortNameSearch nameSearch;

    @Spy
    private StudentRosterMapper rosterMapper = new StudentRosterMapper();

    @InjectMocks
    private StudentTemplateService studentTemplateService;

    /** Course Cohort used in the scenarios. */
    private static final UUID COHORT_ID = UUID.randomUUID();

    /** Gestor identifier used in the scenarios. */
    private static final UUID GESTOR_ID = UUID.randomUUID();

    /** Professor identifier used in the scenarios. */
    private static final UUID PROFESSOR_ID = UUID.randomUUID();

    /** Page used by the scenarios that do not care about its contents. */
    private static final Pageable PAGE = PageRequest.of(0, 20);

    private StudentRoster roster(String number, String email) {
        return StudentRoster.builder()
                .courseCohort(CourseCohort.builder().id(COHORT_ID).build())
                .studentNumber(number)
                .institutionalEmail(email)
                .createdUser(GESTOR_ID)
                .active(true)
                .build();
    }

    private StudentRoster namedRoster(String number, String email, String firstName,
                                      String lastName) {
        return StudentRoster.builder()
                .courseCohort(CourseCohort.builder().id(COHORT_ID).build())
                .studentNumber(number)
                .institutionalEmail(email)
                .firstName(firstName)
                .lastName(lastName)
                .createdUser(GESTOR_ID)
                .active(true)
                .build();
    }

    @Test
    void propagatesForbiddenWhenTheGuardRejectsTheRequest() {
        doThrow(new ResponseStatusException(
                HttpStatus.FORBIDDEN, StudentTemplateService.FORBIDDEN_MESSAGE))
                .when(accessService).ensureCanRead(any());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> studentTemplateService.buildStudentTemplate(COHORT_ID));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertEquals(StudentTemplateService.FORBIDDEN_MESSAGE, exception.getReason());
    }

    @Test
    void returnsOnlyTheCsvHeaderWhenNoStudentIsRegistered() {
        String template = studentTemplateService.buildStudentTemplate(COHORT_ID);

        assertEquals(StudentTemplateService.STUDENT_TEMPLATE_HEADER, template);
    }

    @Test
    void neverIncludesRegisteredStudentsWhenBuildingTheTemplate() {
        String template = studentTemplateService.buildStudentTemplate(COHORT_ID);

        assertEquals(StudentTemplateService.STUDENT_TEMPLATE_HEADER, template);
        verify(rosterRepository, never())
                .findByCourseCohortIdAndActiveTrueOrderByStudentNumberAsc(any());
    }

    @Test
    void exportsOnlyEmailsForRostersWithAndWithoutNameMetadata() {
        when(rosterRepository.findByCourseCohortIdAndActiveTrueOrderByStudentNumberAsc(COHORT_ID))
                .thenReturn(List.of(
                        roster("101", "a@test.com"),
                        namedRoster("102", "b@test.com", "Beto", "Sosa")));

        String roster = studentTemplateService.buildStudentRoster(COHORT_ID);

        assertEquals("institutional_email\n"
                + "a@test.com\n"
                + "b@test.com", roster);
    }

    @Test
    void buildsStudentRosterWithRegisteredStudents() {
        when(rosterRepository.findByCourseCohortIdAndActiveTrueOrderByStudentNumberAsc(COHORT_ID))
                .thenReturn(List.of(
                        namedRoster("101", "a@test.com", "Ana", "Gomez"),
                        namedRoster("102", "b@test.com", "Beto", "Sosa")));

        String roster = studentTemplateService.buildStudentRoster(COHORT_ID);

        assertEquals("institutional_email\n"
                + "a@test.com\n"
                + "b@test.com", roster);
    }

    @Test
    void returnsEmptyRosterWhenNoStudentIsRegistered() {
        when(rosterRepository.findByCourseCohortIdAndActiveTrueOrderByStudentNumberAsc(COHORT_ID))
                .thenReturn(List.of());

        String roster = studentTemplateService.buildStudentRoster(COHORT_ID);

        assertEquals(StudentTemplateService.STUDENT_TEMPLATE_HEADER, roster);
    }

    @Test
    void throwsForbiddenWhenUserIsNotAuthorized() {
        doThrow(new ResponseStatusException(
                HttpStatus.FORBIDDEN, StudentTemplateService.FORBIDDEN_MESSAGE))
                .when(accessService).ensureCanRead(any());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> studentTemplateService.buildStudentTemplate(COHORT_ID));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertEquals(StudentTemplateService.FORBIDDEN_MESSAGE, exception.getReason());
    }

    @Test
    void throwsForbiddenWhenRosterAccessIsNotAuthorized() {
        doThrow(new ResponseStatusException(
                HttpStatus.FORBIDDEN, StudentTemplateService.FORBIDDEN_MESSAGE))
                .when(accessService).ensureCanRead(any());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> studentTemplateService.buildStudentRoster(COHORT_ID));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
    }

    @Test
    void listsEveryStudentOfTheCohortWhenNoTermIsGiven() {
        Pageable pageable = PageRequest.of(0, 20);
        when(rosterRepository.findRosterPage(COHORT_ID, pageable))
                .thenReturn(new PageImpl<>(List.of(entry("101", "a@test.com"))));

        Page<StudentRoster> page =
                studentTemplateService.findStudents(COHORT_ID, null, pageable);

        assertEquals(1, page.getTotalElements());
        verify(rosterRepository, never()).findRosterPageMatching(any(), any(), any());
    }

    @Test
    void ignoresABlankSearchTerm() {
        Pageable pageable = PageRequest.of(0, 20);
        when(rosterRepository.findRosterPage(COHORT_ID, pageable))
                .thenReturn(new PageImpl<>(List.of(entry("101", "a@test.com"))));

        studentTemplateService.findStudents(COHORT_ID, "   ", pageable);

        verify(rosterRepository).findRosterPage(COHORT_ID, pageable);
        verify(rosterRepository, never()).findRosterPageMatching(any(), any(), any());
    }

    @Test
    void searchesWithTheTermLowercasedAndWrappedInWildcards() {
        Pageable pageable = PageRequest.of(1, 10);
        when(rosterRepository.findRosterPageMatching(COHORT_ID, "%gomez%", pageable))
                .thenReturn(new PageImpl<>(List.of(entry("101", "gomez@test.com"))));

        Page<StudentRoster> page =
                studentTemplateService.findStudents(COHORT_ID, "  GomeZ  ", pageable);

        assertEquals(1, page.getTotalElements());
        verify(rosterRepository).findRosterPageMatching(COHORT_ID, "%gomez%", pageable);
    }

    @Test
    void alsoKeepsTheEntriesWhoseAccountNameMatches() {
        Pageable pageable = PageRequest.of(0, 20);
        when(nameSearch.emailsMatching(COHORT_ID, "Ana López")).thenReturn(List.of("ana@test.com"));
        when(rosterRepository.findRosterPageMatchingOrEmailIn(
                COHORT_ID, "%ana lópez%", List.of("ana@test.com"), pageable))
                .thenReturn(new PageImpl<>(List.of(entry(null, "ana@test.com"))));

        Page<StudentRoster> page = studentTemplateService.findStudents(COHORT_ID, "Ana López", pageable);

        assertEquals(1, page.getTotalElements());
        verify(rosterRepository, never()).findRosterPageMatching(any(), any(), any());
    }

    @Test
    void searchesTheNameWithinTheInvitationStatus() {
        Pageable pageable = PageRequest.of(0, 20);
        when(nameSearch.emailsMatching(COHORT_ID, "ana")).thenReturn(List.of("ana@test.com"));
        when(rosterRepository.findRosterPageMatchingOrEmailInByStatus(
                COHORT_ID, "%ana%", List.of("ana@test.com"), InvitationStatus.SENT, pageable))
                .thenReturn(new PageImpl<>(List.of()));

        studentTemplateService.findStudents(COHORT_ID, "ana", InvitationStatus.SENT, pageable);

        verify(rosterRepository).findRosterPageMatchingOrEmailInByStatus(
                COHORT_ID, "%ana%", List.of("ana@test.com"), InvitationStatus.SENT, pageable);
    }

    @Test
    void listingCompletesTheNamesOfThePage() {
        Pageable pageable = PageRequest.of(0, 20);
        when(rosterRepository.findRosterPage(COHORT_ID, pageable))
                .thenReturn(new PageImpl<>(List.of(entry("101", "a@test.com"))));

        StudentRosterPageResponseDto response = studentTemplateService.listStudents(COHORT_ID, null, null, pageable);

        verify(rosterNames).fillMissing(COHORT_ID, response.getContent());
        verify(nameSearch, never()).emailsMatching(any(), any());
    }

    @Test
    void throwsForbiddenWhenTheUserCannotListTheStudents() {
        doThrow(new ResponseStatusException(
                HttpStatus.FORBIDDEN, StudentTemplateService.FORBIDDEN_MESSAGE))
                .when(accessService).ensureCanRead(any());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> studentTemplateService.findStudents(COHORT_ID, null, PAGE));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertEquals(StudentTemplateService.FORBIDDEN_MESSAGE, exception.getReason());
        verify(rosterRepository, never()).findRosterPage(any(), any());
        verify(rosterRepository, never()).findRosterPageMatching(any(), any(), any());
    }

    private StudentRoster entry(String number, String email) {
        return StudentRoster.builder()
                .studentNumber(number)
                .institutionalEmail(email)
                .active(true)
                .build();
    }
}