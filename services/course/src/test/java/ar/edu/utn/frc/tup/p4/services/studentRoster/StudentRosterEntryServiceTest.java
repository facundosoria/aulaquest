package ar.edu.utn.frc.tup.p4.services.studentRoster;

import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortAccessService;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The race that the friendly duplicate query cannot cover: two requests for the
 * same address arrive together, both find the roster without it, and the unique
 * index rejects the second insert. The loser has to hear 400, the same as the
 * caller that repeats an email it can already see.
 */
@ExtendWith(MockitoExtension.class)
class StudentRosterEntryServiceTest {

    /** Course Cohort used by all the scenarios. */
    private static final UUID COHORT_ID = UUID.randomUUID();

    @Mock
    private StudentRosterRepository rosterRepository;

    @Mock
    private CourseCohortRepository cohortRepository;

    @Mock
    private CourseCohortAccessService accessService;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private InvitationService invitationService;

    @InjectMocks
    private StudentRosterEntryService service;

    @Test
    void manualEntryStoresOnlyTheNormalizedEmail() {
        when(rosterRepository.existsByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(
                COHORT_ID, "ana@test.com")).thenReturn(false);
        when(rosterRepository.saveAndFlush(any(StudentRoster.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        StudentRoster entry = service.addEntry(COHORT_ID, " Ana@Test.com ");

        assertEquals("ana@test.com", entry.getInstitutionalEmail());
        assertNull(entry.getStudentNumber());
        assertNull(entry.getFirstName());
        assertNull(entry.getLastName());
    }

    @Test
    void losingTheRaceForTheUniqueIndexIsReportedAsADuplicateAndKeepsTheViolation() {
        lenient().when(currentUserProvider.getUserId()).thenReturn(UUID.randomUUID());
        when(rosterRepository.existsByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(
                COHORT_ID, "ana@test.com")).thenReturn(false);
        when(rosterRepository.saveAndFlush(any(StudentRoster.class)))
                .thenThrow(new DataIntegrityViolationException("uq_student_roster_active_email"));

        RosterDuplicateException thrown = assertThrows(
                RosterDuplicateException.class, () -> service.addEntry(COHORT_ID, "ana@test.com"));

        assertEquals(HttpStatus.BAD_REQUEST, thrown.status());
        assertEquals(StudentRosterEntryService.EXISTING_EMAIL_MESSAGE, thrown.getMessage());
        assertNotNull(thrown.getCause(), "the index violation must not be discarded");
        verify(invitationService, never()).inviteLoaded(any(), any());
    }

    @Test
    void aViolationThatIsNotTheDuplicateEmailIndexIsRethrown() {
        when(rosterRepository.existsByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(
                COHORT_ID, "ana@test.com")).thenReturn(false);
        DataIntegrityViolationException other =
                new DataIntegrityViolationException("uq_something_else");
        when(rosterRepository.saveAndFlush(any(StudentRoster.class))).thenThrow(other);

        DataIntegrityViolationException thrown = assertThrows(
                DataIntegrityViolationException.class, () -> service.addEntry(COHORT_ID, "ana@test.com"));

        assertSame(other, thrown);
        verify(invitationService, never()).inviteLoaded(any(), any());
    }

    @Test
    void anEmailAlreadyListedIsAConflictBeforeAnyInsert() {
        when(rosterRepository.existsByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(
                COHORT_ID, "ana@test.com")).thenReturn(true);

        ResponseStatusException thrown = assertThrows(
                ResponseStatusException.class, () -> service.addEntry(COHORT_ID, "Ana@Test.com"));

        assertEquals(HttpStatus.BAD_REQUEST, thrown.getStatusCode());
        assertEquals(StudentRosterEntryService.EXISTING_EMAIL_MESSAGE, thrown.getReason());
        verify(rosterRepository, never()).saveAndFlush(any(StudentRoster.class));
    }

    @Test
    void somethingThatIsNotAnEmailIsABadRequest() {
        ResponseStatusException thrown = assertThrows(
                ResponseStatusException.class, () -> service.addEntry(COHORT_ID, "not-an-email"));

        assertEquals(HttpStatus.BAD_REQUEST, thrown.getStatusCode());
        assertEquals(StudentRosterEntryService.INVALID_EMAIL_MESSAGE, thrown.getReason());
        verify(rosterRepository, never()).saveAndFlush(any(StudentRoster.class));
    }
}
