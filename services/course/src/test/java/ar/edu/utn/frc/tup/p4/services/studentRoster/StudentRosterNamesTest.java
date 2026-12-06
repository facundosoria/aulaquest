package ar.edu.utn.frc.tup.p4.services.studentRoster;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.StudentRosterEntryDto;
import ar.edu.utn.frc.tup.p4.dtos.external.UserBatchRosterResponseDto;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.services.studentRoster.StudentRosterNames.PersonName;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StudentRosterNamesTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();

    @Mock
    private CourseCohortRepository cohortRepository;

    @Mock
    private UsersProfileClient profileClient;

    @InjectMocks
    private StudentRosterNames rosterNames;

    @BeforeEach
    void organization() {
        org.mockito.Mockito.lenient().when(cohortRepository.findOrganizationIdById(COHORT_ID))
                .thenReturn(Optional.of(ORGANIZATION_ID));
    }

    private static UserBatchRosterResponseDto account(String email, String first, String last, String full) {
        return new UserBatchRosterResponseDto(UUID.randomUUID(), email, first, last, full,
                "STUDENT", "ACTIVE", null, "REGISTERED");
    }

    private static StudentRosterEntryDto entry(String email) {
        return new StudentRosterEntryDto().institutionalEmail(email);
    }

    @Test
    void fillsTheEntriesWithoutANameInOneLookup() {
        StudentRosterEntryDto ana = entry("Ana@Test.com");
        StudentRosterEntryDto named = entry("luis@test.com").firstName("Luis").lastName("Paz");
        StudentRosterEntryDto noAccount = entry("eva@test.com");
        when(profileClient.fetchProfilesByEmails(List.of("Ana@Test.com", "eva@test.com"), ORGANIZATION_ID))
                .thenReturn(List.of(account("ana@test.com", "Ana", "López", "Ana López")));

        rosterNames.fillMissing(COHORT_ID, List.of(ana, named, noAccount));

        assertEquals("Ana", ana.getFirstName());
        assertEquals("López", ana.getLastName());
        assertEquals("Luis", named.getFirstName());
        assertNull(noAccount.getFirstName());
    }

    @Test
    void showsTheComposedNameWhenUsersAnswersOnlyThat() {
        StudentRosterEntryDto ana = entry("ana@test.com");
        when(profileClient.fetchProfilesByEmails(any(), any()))
                .thenReturn(List.of(account("ana@test.com", null, null, "Ana López")));

        rosterNames.fillMissing(COHORT_ID, List.of(ana));

        assertEquals("Ana López", ana.getFirstName());
        assertNull(ana.getLastName());
    }

    @Test
    void leavesTheEntriesAsTheyAreWhenUsersFails() {
        StudentRosterEntryDto ana = entry("ana@test.com");
        when(profileClient.fetchProfilesByEmails(any(), any())).thenThrow(new IllegalStateException("down"));

        rosterNames.fillMissing(COHORT_ID, List.of(ana));

        assertNull(ana.getFirstName());
    }

    @Test
    void asksNothingWhenEveryEntryHasAName() {
        rosterNames.fillMissing(COHORT_ID, List.of(entry("a@test.com").firstName("A")));

        verify(profileClient, never()).fetchProfilesByEmails(any(), any());
    }

    @Test
    void namesByEmailAreKeyedByTheLowercaseEmail() {
        when(profileClient.fetchProfilesByEmails(List.of("Ana@Test.com"), ORGANIZATION_ID))
                .thenReturn(List.of(account("ANA@test.com", "Ana", "López", null)));

        Map<String, PersonName> names = rosterNames.namesByEmail(COHORT_ID, List.of("Ana@Test.com", "Ana@Test.com"));

        assertEquals(new PersonName("Ana", "López"), names.get(StudentRosterNames.key(" ana@TEST.com ")));
        assertTrue(rosterNames.namesByEmail(COHORT_ID, List.of()).isEmpty());
    }
}
