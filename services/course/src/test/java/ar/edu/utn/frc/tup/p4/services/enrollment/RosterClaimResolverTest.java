package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A student who claims a roster entry is enrolled, so the invitation must stop being pending. */
@ExtendWith(MockitoExtension.class)
class RosterClaimResolverTest {

    private static final UUID COHORT_ID = UUID.randomUUID();

    @Mock
    private StudentRosterRepository rosterRepository;

    private RosterClaimResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new RosterClaimResolver(rosterRepository);
    }

    private StudentRoster entry(UUID owner, InvitationStatus status) {
        return StudentRoster.builder().institutionalEmail("usuario25@example.com").studentId(owner)
                .invitationStatus(status).active(true).build();
    }

    private void listedByEmail(StudentRoster entry) {
        when(rosterRepository.findByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(
                COHORT_ID, "usuario25@example.com")).thenReturn(Optional.of(entry));
    }

    @Test
    void aFirstClaimMarksTheInvitationEnrolledAndTheEntryAsTheirs() {
        UUID student = UUID.randomUUID();
        StudentRoster entry = entry(null, InvitationStatus.SENT);
        listedByEmail(entry);

        RosterClaimResolver.Claim claim = resolver.claim(COHORT_ID, "123", "usuario25@example.com", student);

        assertEquals(RosterClaimResolver.Claim.CLAIMED, claim);
        assertEquals(student, entry.getStudentId());
        assertEquals(InvitationStatus.ENROLLED, entry.getInvitationStatus());
        verify(rosterRepository).save(entry);
    }

    @Test
    void claimingAgainByTheSameStudentAlsoEndsUpEnrolled() {
        UUID student = UUID.randomUUID();
        StudentRoster entry = entry(student, InvitationStatus.REGISTERED);
        listedByEmail(entry);

        RosterClaimResolver.Claim claim = resolver.claim(COHORT_ID, "123", "usuario25@example.com", student);

        assertEquals(RosterClaimResolver.Claim.CLAIMED, claim);
        assertEquals(InvitationStatus.ENROLLED, entry.getInvitationStatus());
    }

    @Test
    void anEntryOfAnotherStudentIsLeftUntouched() {
        StudentRoster entry = entry(UUID.randomUUID(), InvitationStatus.SENT);
        listedByEmail(entry);

        RosterClaimResolver.Claim claim = resolver.claim(COHORT_ID, "123", "usuario25@example.com", UUID.randomUUID());

        assertEquals(RosterClaimResolver.Claim.TAKEN_BY_OTHER, claim);
        assertEquals(InvitationStatus.SENT, entry.getInvitationStatus());
        verify(rosterRepository, never()).save(any());
    }

    @Test
    void aStudentNotInTheRosterChangesNothing() {
        when(rosterRepository.findByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(any(), any()))
                .thenReturn(Optional.empty());
        when(rosterRepository.findByCourseCohortIdAndStudentNumberAndActiveTrue(any(), any()))
                .thenReturn(Optional.empty());

        RosterClaimResolver.Claim claim = resolver.claim(COHORT_ID, "123", "usuario25@example.com", UUID.randomUUID());

        assertEquals(RosterClaimResolver.Claim.NOT_LISTED, claim);
        verify(rosterRepository, never()).save(any());
    }

    @Test
    void skipsNullStudentNumberLookupWhenNoEmailOrNumberWasProvided() {
        RosterClaimResolver.Claim claim = resolver.claim(COHORT_ID, null, null, UUID.randomUUID());

        assertEquals(RosterClaimResolver.Claim.NOT_LISTED, claim);
        verify(rosterRepository, never()).findByCourseCohortIdAndStudentNumberAndActiveTrue(any(), any());
    }

    @Test
    void returnsRosterNumberWhenTheEntryIsMatchedByEmail() {
        UUID student = UUID.randomUUID();
        StudentRoster entry = entry(null, InvitationStatus.SENT);
        entry.setStudentNumber("412345");
        listedByEmail(entry);
        when(rosterRepository.save(entry)).thenReturn(entry);

        RosterClaimResolver.Resolution result = resolver.resolveAndClaim(
                COHORT_ID, null, "usuario25@example.com", student);

        assertEquals(RosterClaimResolver.Claim.CLAIMED, result.claim());
        assertEquals("412345", result.studentNumber());
        assertEquals(student, entry.getStudentId());
    }
}
