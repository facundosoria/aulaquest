package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.UsersDirectoryClient;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CohortNameSearchTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();

    @Mock
    private CourseCohortRepository cohortRepository;

    @Mock
    private UsersDirectoryClient directoryClient;

    @InjectMocks
    private CohortNameSearch nameSearch;

    @Test
    void searchesTheNameInTheOrganizationOfTheCohort() {
        when(cohortRepository.findOrganizationIdById(COHORT_ID)).thenReturn(Optional.of(ORGANIZATION_ID));
        UUID accountId = UUID.randomUUID();
        when(directoryClient.search("ana", ORGANIZATION_ID)).thenReturn(
                new UsersDirectoryClient.Matches(List.of("ana@test.com"), List.of(accountId)));

        assertEquals(List.of("ana@test.com"), nameSearch.emailsMatching(COHORT_ID, "ana"));
        assertEquals(List.of(accountId), nameSearch.matching(COHORT_ID, "ana").userIds());
    }

    @Test
    void asksNothingWithoutATerm() {
        assertTrue(nameSearch.emailsMatching(COHORT_ID, " ").isEmpty());
        assertTrue(nameSearch.emailsMatching(COHORT_ID, null).isEmpty());
        verifyNoInteractions(cohortRepository, directoryClient);
    }

    @Test
    void answersEmptyForACohortWithoutOrganization() {
        when(cohortRepository.findOrganizationIdById(COHORT_ID)).thenReturn(Optional.empty());

        assertTrue(nameSearch.emailsMatching(COHORT_ID, "ana").isEmpty());
        verify(directoryClient, never()).search(any(), any());
    }
}
