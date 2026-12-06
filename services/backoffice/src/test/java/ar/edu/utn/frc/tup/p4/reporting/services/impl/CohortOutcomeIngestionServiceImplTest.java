package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.CohortAcademicOutcome;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CohortAcademicOutcomeRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CohortArchived;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("CohortOutcomeIngestionServiceImpl")
class CohortOutcomeIngestionServiceImplTest {

    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    @Mock
    private CohortAcademicOutcomeRepository repository;

    @Mock
    private TenantContext tenantContext;

    @InjectMocks
    private CohortOutcomeIngestionServiceImpl service;

    private static CohortArchived archived(String courseId, UUID organization, int validated,
                                           Map<String, Integer> counts) {
        return new CohortArchived(courseId, organization, validated, counts);
    }

    @Test
    @DisplayName("record - a cohort never seen is stored with its organization and its counts")
    void record_newCohort_isCreated() {
        // GIVEN
        when(repository.findById("cur-1")).thenReturn(Optional.empty());

        // WHEN
        service.record(archived("cur-1", ORGANIZATION, 21, Map.of("PROMOTED", 20, "DROPPED_OUT", 1)));

        // THEN: the scope of the organization is applied before anything is read or written
        InOrder order = inOrder(tenantContext, repository);
        order.verify(tenantContext).apply(ReportScope.forOrganization(ORGANIZATION));
        order.verify(repository).findById("cur-1");
        ArgumentCaptor<CohortAcademicOutcome> saved = ArgumentCaptor.forClass(CohortAcademicOutcome.class);
        order.verify(repository).save(saved.capture());
        assertEquals("cur-1", saved.getValue().getCourseId());
        assertEquals(ORGANIZATION, saved.getValue().getOrganizationId());
        assertEquals(21, saved.getValue().getValidatedEnrollments());
        assertEquals(Map.of("PROMOTED", 20, "DROPPED_OUT", 1), saved.getValue().getStatusCounts());
    }

    @Test
    @DisplayName("record - a replay replaces the stored counts instead of adding to them")
    void record_storedCohort_isReplaced() {
        // GIVEN: the same cohort arrives again with the numbers it has now
        CohortAcademicOutcome stored = new CohortAcademicOutcome();
        stored.setCourseId("cur-1");
        stored.setOrganizationId(ORGANIZATION);
        stored.setValidatedEnrollments(10);
        stored.setStatusCounts(Map.of("PROMOTED", 10));
        when(repository.findById("cur-1")).thenReturn(Optional.of(stored));

        // WHEN
        service.record(archived("cur-1", ORGANIZATION, 12, Map.of("PROMOTED", 9, "REGULAR", 3)));

        // THEN
        verify(repository).save(stored);
        assertEquals(12, stored.getValidatedEnrollments());
        assertEquals(Map.of("PROMOTED", 9, "REGULAR", 3), stored.getStatusCounts());
        assertEquals(ORGANIZATION, stored.getOrganizationId());
    }

    @Test
    @DisplayName("record - without a cohort or an organization nothing is stored")
    void record_incomplete_isIgnored() {
        service.record(null);
        service.record(archived(null, ORGANIZATION, 1, Map.of("PROMOTED", 1)));
        service.record(archived("cur-1", null, 1, Map.of("PROMOTED", 1)));

        verifyNoInteractions(tenantContext);
        verify(repository, never()).save(any());
    }
}
