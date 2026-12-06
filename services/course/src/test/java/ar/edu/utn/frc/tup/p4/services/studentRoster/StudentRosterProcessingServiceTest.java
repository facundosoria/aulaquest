package ar.edu.utn.frc.tup.p4.services.studentRoster;

import ar.edu.utn.frc.tup.p4.dtos.StudentRosterCsvErrorDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentRosterUploadSummaryDto;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortAccessService;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationService;
import ar.edu.utn.frc.tup.p4.services.studentRoster.StudentRosterCsvStructureValidator;
import ar.edu.utn.frc.tup.p4.services.studentRoster.StudentRosterProcessingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StudentRosterProcessingServiceTest {

    /** Course Cohort used by all the scenarios. */
    private static final UUID COHORT_ID = UUID.randomUUID();

    /** Professor identifier used by all the scenarios. */
    private static final UUID PROFESSOR_ID = UUID.randomUUID();

    @Mock
    private StudentRosterRepository rosterRepository;

    @Mock
    private CourseCohortAccessService accessService;

    @Mock
    private StudentRosterCsvStructureValidator structureValidator;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private InvitationService invitationService;

    @InjectMocks
    private StudentRosterProcessingService processingService;

    @BeforeEach
    void setUp() {
        lenient().when(currentUserProvider.getUserId()).thenReturn(PROFESSOR_ID);
    }

    @Test
    void addsValidRowsUsingSaveAll() {
        String csv = "institutional_email\na@test.com\nb@test.com";

        processingService.process(COHORT_ID, csv);

        verify(rosterRepository, times(1))
                .findInstitutionalEmailsByCourseCohortIdAndActiveTrue(COHORT_ID);
        verify(rosterRepository, times(1)).saveAll(anyList());
    }

    @Test
    void buildsAnUploadSummaryWithTheExpectedCounts() {
        String csv = "institutional_email\na@test.com\nb@test.com";

        StudentRosterUploadSummaryDto summary = processingService.process(COHORT_ID, csv);

        assertEquals(2, summary.getProcessedCount());
        assertEquals(2, summary.getAddedCount());
        assertEquals(0, summary.getDuplicateCount());
        assertEquals(0, summary.getRejectedCount());
        assertEquals(0, summary.getErrors().size());
        verify(rosterRepository, times(1)).saveAll(anyList());
    }

    @Test
    void rejectsRowsMissingTheEmail() {
        String csv = "institutional_email\na@test.com\n\"\"\nc@test.com";

        StudentRosterUploadSummaryDto summary = processingService.process(COHORT_ID, csv);

        assertEquals(3, summary.getProcessedCount());
        assertEquals(2, summary.getAddedCount());
        assertEquals(1, summary.getRejectedCount());
        assertEquals(1, summary.getErrors().size());
        assertEquals(3L, summary.getErrors().get(0).getRowNumber());
        assertEquals(StudentRosterProcessingService.INSTITUTIONAL_EMAIL_FIELD,
                summary.getErrors().get(0).getField());
        assertEquals(StudentRosterProcessingService.INSTITUTIONAL_EMAIL_REQUIRED_MESSAGE,
                summary.getErrors().get(0).getMessage());
        verify(rosterRepository, times(1)).saveAll(anyList());
    }

    @Test
    void importsOnlyEmailsAndLeavesOtherRosterFieldsEmpty() {
        String csv = "institutional_email\nAna@Test.com \nbeto@test.com";

        StudentRosterUploadSummaryDto summary = processingService.process(COHORT_ID, csv);

        assertEquals(2, summary.getAddedCount());
        ArgumentCaptor<List<StudentRoster>> captor = ArgumentCaptor.forClass(List.class);
        verify(rosterRepository).saveAll(captor.capture());
        assertNull(captor.getValue().get(0).getStudentNumber());
        assertNull(captor.getValue().get(0).getFirstName());
        assertNull(captor.getValue().get(0).getLastName());
        assertEquals("ana@test.com", captor.getValue().get(0).getInstitutionalEmail());
        assertEquals("beto@test.com", captor.getValue().get(1).getInstitutionalEmail());
        assertEquals(InvitationStatus.NOT_INVITED, captor.getValue().get(0).getInvitationStatus());
    }

    @Test
    void treatsEmailsThatDifferOnlyInCaseAsTheSameStudent() {
        String csv = "institutional_email\nana@test.com\nANA@test.com";

        StudentRosterUploadSummaryDto summary = processingService.process(COHORT_ID, csv);

        assertEquals(1, summary.getAddedCount());
        assertEquals(1, summary.getDuplicateCount());
        assertEquals(StudentRosterProcessingService.INSTITUTIONAL_EMAIL_FIELD,
                summary.getErrors().get(0).getField());
        assertEquals(StudentRosterProcessingService.DUPLICATED_ROW_MESSAGE,
                summary.getErrors().get(0).getMessage());
    }

    @Test
    void skipsAnEmailAlreadyInTheCohortWithoutTouchingIt() {
        when(rosterRepository.findInstitutionalEmailsByCourseCohortIdAndActiveTrue(COHORT_ID))
                .thenReturn(List.of("Ana@Test.com"));
        String csv = "institutional_email\nana@test.com\nbeto@test.com";

        StudentRosterUploadSummaryDto summary = processingService.process(COHORT_ID, csv);

        assertEquals(1, summary.getAddedCount());
        assertEquals(1, summary.getDuplicateCount());
        assertEquals(StudentRosterProcessingService.EXISTING_STUDENT_MESSAGE,
                summary.getErrors().get(0).getMessage());
    }

    @Test
    void rejectsAnEmailThatIsNotAnAddress() {
        String csv = "institutional_email\nnot-an-email\nana@test\n" + "x".repeat(150) + "@test.com";

        StudentRosterUploadSummaryDto summary = processingService.process(COHORT_ID, csv);

        assertEquals(0, summary.getAddedCount());
        assertEquals(3, summary.getRejectedCount());
        assertEquals(StudentRosterProcessingService.INSTITUTIONAL_EMAIL_INVALID_MESSAGE,
                summary.getErrors().get(0).getMessage());
        verify(rosterRepository, never()).saveAll(any());
    }

    @Test
    void asksToInviteTheStoredEntriesSoAnActiveCohortInvitesThemAtOnce() {
        List<StudentRoster> stored = List.of(StudentRoster.builder().institutionalEmail("a@test.com").build());
        when(rosterRepository.saveAll(anyList())).thenReturn(stored);

        processingService.process(COHORT_ID, "institutional_email\na@test.com");

        verify(invitationService).inviteLoaded(COHORT_ID, stored);
    }

    @Test
    void invitesNobodyWhenTheUploadAddedNothing() {
        processingService.process(COHORT_ID, "institutional_email\nnot-an-email");

        verifyNoInteractions(invitationService);
    }

    @Test
    void acceptsRowsWithDifferentEmails() {
        String csv = "institutional_email\na@test.com\nb@test.com";

        StudentRosterUploadSummaryDto summary = processingService.process(COHORT_ID, csv);

        assertEquals(2, summary.getAddedCount());
        assertEquals(0, summary.getDuplicateCount());
    }

    @Test
    void filtersRowsDuplicatedWithinTheFile() {
        String csv = "institutional_email\na@test.com\nA@test.com";

        StudentRosterUploadSummaryDto summary = processingService.process(COHORT_ID, csv);

        assertEquals(2, summary.getProcessedCount());
        assertEquals(1, summary.getAddedCount());
        assertEquals(1, summary.getDuplicateCount());
        StudentRosterCsvErrorDto error = summary.getErrors().get(0);
        assertEquals(3L, error.getRowNumber());
        assertEquals(StudentRosterProcessingService.INSTITUTIONAL_EMAIL_FIELD, error.getField());
        assertEquals(StudentRosterProcessingService.DUPLICATED_ROW_MESSAGE,
                error.getMessage());
        verify(rosterRepository, times(1)).saveAll(anyList());
    }

    @Test
    void filtersRowsAlreadyInTheCohort() {
        when(rosterRepository.findInstitutionalEmailsByCourseCohortIdAndActiveTrue(COHORT_ID))
                .thenReturn(List.of("a@test.com"));
        String csv = "institutional_email\na@test.com\nb@test.com";

        StudentRosterUploadSummaryDto summary = processingService.process(COHORT_ID, csv);

        assertEquals(2, summary.getProcessedCount());
        assertEquals(1, summary.getAddedCount());
        assertEquals(1, summary.getDuplicateCount());
        assertEquals(StudentRosterProcessingService.EXISTING_STUDENT_MESSAGE,
                summary.getErrors().get(0).getMessage());
        verify(rosterRepository, times(1)).saveAll(anyList());
    }

    @Test
    void processesMixedContentKeepingOnlyTheValidRows() {
        when(rosterRepository.findInstitutionalEmailsByCourseCohortIdAndActiveTrue(COHORT_ID))
                .thenReturn(List.of("a@test.com"));
        String csv = "institutional_email\n"
                + "a@test.com\n"
                + "b@test.com\n"
                + "c@test.com\n"
                + "C@test.com\n"
                + "extra,cell";

        StudentRosterUploadSummaryDto summary = processingService.process(COHORT_ID, csv);

        assertEquals(5, summary.getProcessedCount());
        assertEquals(2, summary.getAddedCount());
        assertEquals(2, summary.getDuplicateCount());
        assertEquals(1, summary.getRejectedCount());
        assertEquals(3, summary.getErrors().size());

        ArgumentCaptor<List<StudentRoster>> captor = ArgumentCaptor.forClass(List.class);
        verify(rosterRepository, times(1)).saveAll(captor.capture());
        List<StudentRoster> inserted = captor.getValue();
        assertEquals(2, inserted.size());
        assertNull(inserted.get(0).getStudentNumber());
        assertNull(inserted.get(1).getStudentNumber());
        assertEquals(PROFESSOR_ID, inserted.get(0).getCreatedUser());
        assertEquals(PROFESSOR_ID, inserted.get(1).getCreatedUser());
    }

    @Test
    void doesNotPersistWhenAllRowsAreInvalid() {
        String csv = "institutional_email\n\"\"\n\" \"";

        StudentRosterUploadSummaryDto summary = processingService.process(COHORT_ID, csv);

        assertEquals(2, summary.getProcessedCount());
        assertEquals(0, summary.getAddedCount());
        assertEquals(2, summary.getRejectedCount());
        verify(rosterRepository, never()).saveAll(any());
    }

    @Test
    void registersTheAuthenticatedUserAsTheCreatorOfTheRow() {
        String csv = "institutional_email\na@test.com";

        processingService.process(COHORT_ID, csv);

        ArgumentCaptor<List<StudentRoster>> captor = ArgumentCaptor.forClass(List.class);
        verify(rosterRepository, times(1)).saveAll(captor.capture());
        assertEquals(PROFESSOR_ID, captor.getValue().get(0).getCreatedUser());
    }

    @Test
    void rejectsTheRowsThatCarryAnUnsupportedColumnCount() {
        String csv = "institutional_email\na@test.com,unexpected";

        StudentRosterUploadSummaryDto summary = processingService.process(COHORT_ID, csv);

        assertEquals(0, summary.getAddedCount());
        assertEquals(1, summary.getRejectedCount());
        assertEquals(StudentRosterProcessingService.COLUMN_COUNT_MESSAGE,
                summary.getErrors().get(0).getMessage());
        verify(rosterRepository, never()).saveAll(any());
    }

    @Test
    void rejectsTheWholeUploadWhenItExceedsTheCohortCapacity() {
        when(rosterRepository.countByCourseCohortIdAndActiveTrue(COHORT_ID))
                .thenReturn((long) StudentRosterProcessingService.MAX_ACTIVE_STUDENTS);
        String csv = "institutional_email\na@test.com";

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> processingService.process(COHORT_ID, csv));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals(StudentRosterProcessingService.MAX_ACTIVE_STUDENTS_MESSAGE,
                exception.getReason());
        verify(rosterRepository, never()).saveAll(any());
    }

    @Test
    void acceptsUploadsThatKeepTheCohortWithinItsCapacity() {
        when(rosterRepository.countByCourseCohortIdAndActiveTrue(COHORT_ID))
                .thenReturn((long) StudentRosterProcessingService.MAX_ACTIVE_STUDENTS - 1);
        String csv = "institutional_email\na@test.com";

        StudentRosterUploadSummaryDto summary = processingService.process(COHORT_ID, csv);

        assertEquals(1, summary.getAddedCount());
        verify(rosterRepository, times(1)).saveAll(anyList());
    }

    @Test
    void countsRowsWithoutStudentNumberTowardsTheCapacity() {
        when(rosterRepository.countByCourseCohortIdAndActiveTrue(COHORT_ID))
                .thenReturn((long) StudentRosterProcessingService.MAX_ACTIVE_STUDENTS);
        String csv = "institutional_email\nana@test.com";

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> processingService.process(COHORT_ID, csv));

        assertEquals(StudentRosterProcessingService.MAX_ACTIVE_STUDENTS_MESSAGE,
                exception.getReason());
    }
}