package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.ActiveCalibration;
import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedLlmEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CalibrationProjectionServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID ACTIVATION_ID = UUID.randomUUID();
    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final Instant ACTIVATED_AT = Instant.parse("2026-10-20T18:01:48Z");

    @Mock
    private CourseCohortRepository courseCohorts;

    @Mock
    private ProcessedLlmEventRepository processedEvents;

    @Mock
    private CohortAiToggledNotifier aiToggledNotifier;

    private CalibrationProjectionService service;
    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        service = new CalibrationProjectionService(courseCohorts, processedEvents, aiToggledNotifier);
        cohort = new CourseCohort();
        cohort.setId(COHORT_ID);
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort.setActive(true);
        cohort.setAiEnabled(false);
        cohort.setCalibrationStatus(CalibrationStatus.PENDING);
    }

    private void lockReturnsCohort() {
        when(courseCohorts.findByIdAndActiveTrueForUpdate(COHORT_ID)).thenReturn(Optional.of(cohort));
    }

    @Test
    void anActivationMakesTheCalibrationApproved() {
        lockReturnsCohort();
        when(courseCohorts.save(any(CourseCohort.class))).thenAnswer(i -> i.getArgument(0));

        service.activated(EVENT_ID, COHORT_ID, ACTIVATION_ID, ACTIVATED_AT);

        assertEquals(CalibrationStatus.APPROVED, cohort.getCalibrationStatus());
        assertEquals(ACTIVATION_ID, cohort.getCalibrationActivationId());
        assertEquals(ACTIVATED_AT, cohort.getCalibrationEventAt());
        verify(processedEvents).save(any());
    }

    @Test
    void anActivationHonoursAPendingAiRequest() {
        cohort.setAiRequestedAt(Instant.now());
        cohort.setAiRequestedBy(UUID.randomUUID());
        lockReturnsCohort();
        when(courseCohorts.save(any(CourseCohort.class))).thenAnswer(i -> i.getArgument(0));

        service.activated(EVENT_ID, COHORT_ID, ACTIVATION_ID, ACTIVATED_AT);

        assertTrue(cohort.isAiEnabled());
        assertEquals(CalibrationStatus.APPROVED, cohort.getCalibrationStatus());
        assertNull(cohort.getAiRequestedAt());
        assertNull(cohort.getAiRequestedBy());
        verify(aiToggledNotifier).notifyIfChanged(cohort, false);
    }

    @Test
    void anActivationClearsTheRequestEvenWhenTheCohortIsArchived() {
        cohort.setStatus(CohortStatus.ARCHIVED);
        cohort.setAiRequestedAt(Instant.now());
        cohort.setAiRequestedBy(UUID.randomUUID());
        lockReturnsCohort();
        when(courseCohorts.save(any(CourseCohort.class))).thenAnswer(i -> i.getArgument(0));

        service.activated(EVENT_ID, COHORT_ID, ACTIVATION_ID, ACTIVATED_AT);

        assertFalse(cohort.isAiEnabled());
        assertEquals(CalibrationStatus.APPROVED, cohort.getCalibrationStatus());
        assertNull(cohort.getAiRequestedAt());
        assertNull(cohort.getAiRequestedBy());
    }

    @Test
    void aDuplicateEventIsNotAppliedAgain() {
        when(processedEvents.existsById(EVENT_ID)).thenReturn(true);

        service.activated(EVENT_ID, COHORT_ID, ACTIVATION_ID, ACTIVATED_AT);

        verify(courseCohorts, never()).findByIdAndActiveTrueForUpdate(any());
        verify(courseCohorts, never()).save(any());
    }

    @Test
    void aStaleEventDoesNotOverwriteANewerProjection() {
        cohort.setCalibrationEventAt(ACTIVATED_AT.plusSeconds(60));
        cohort.setCalibrationStatus(CalibrationStatus.PENDING);
        lockReturnsCohort();

        service.activated(EVENT_ID, COHORT_ID, ACTIVATION_ID, ACTIVATED_AT);

        assertEquals(CalibrationStatus.PENDING, cohort.getCalibrationStatus());
        assertNull(cohort.getCalibrationActivationId());
        verify(courseCohorts, never()).save(any());
    }

    @Test
    void aSuspensionReturnsToPendingAndKeepsAiOn() {
        cohort.setAiEnabled(true);
        cohort.setCalibrationStatus(CalibrationStatus.APPROVED);
        lockReturnsCohort();
        when(courseCohorts.save(any(CourseCohort.class))).thenAnswer(i -> i.getArgument(0));
        Instant suspendedAt = ACTIVATED_AT.plusSeconds(3600);

        service.suspended(EVENT_ID, COHORT_ID, ACTIVATION_ID, suspendedAt);

        assertEquals(CalibrationStatus.PENDING, cohort.getCalibrationStatus());
        assertTrue(cohort.isAiEnabled());
    }

    @Test
    void anUnknownCohortIsIgnoredButTheEventIsRecorded() {
        when(courseCohorts.findByIdAndActiveTrueForUpdate(COHORT_ID)).thenReturn(Optional.empty());

        service.activated(EVENT_ID, COHORT_ID, ACTIVATION_ID, ACTIVATED_AT);

        verify(courseCohorts, never()).save(any());
        verify(processedEvents).save(any());
    }

    @Test
    void aSuspensionForAnotherActivationIsIgnored() {
        cohort.setCalibrationStatus(CalibrationStatus.APPROVED);
        cohort.setCalibrationActivationId(ACTIVATION_ID);
        lockReturnsCohort();
        UUID otherActivation = UUID.randomUUID();

        service.suspended(EVENT_ID, COHORT_ID, otherActivation, ACTIVATED_AT.plusSeconds(60));

        assertEquals(CalibrationStatus.APPROVED, cohort.getCalibrationStatus());
        assertEquals(ACTIVATION_ID, cohort.getCalibrationActivationId());
        verify(courseCohorts, never()).save(any());
    }

    @Test
    void reconciliationWithoutACalibrationCorrectsTheStatusAndTurnsAiOff() {
        cohort.setAiEnabled(true);
        cohort.setCalibrationStatus(CalibrationStatus.APPROVED);
        lockReturnsCohort();
        when(courseCohorts.save(any(CourseCohort.class))).thenAnswer(i -> i.getArgument(0));

        service.reconcile(COHORT_ID, Optional.empty(), Instant.now());

        assertEquals(CalibrationStatus.PENDING, cohort.getCalibrationStatus());
        assertFalse(cohort.isAiEnabled());
        assertNull(cohort.getCalibrationActivationId());
        assertNotNull(cohort.getCalibrationCheckedAt());
        verify(aiToggledNotifier).notifyIfChanged(cohort, true);
    }

    @Test
    void reconciliationDoesNotUndoAnEventNewerThanTheHttpRead() {
        cohort.setCalibrationStatus(CalibrationStatus.APPROVED);
        cohort.setCalibrationEventAt(Instant.now().plusSeconds(60));
        lockReturnsCohort();

        service.reconcile(COHORT_ID, Optional.empty(), Instant.now());

        assertEquals(CalibrationStatus.APPROVED, cohort.getCalibrationStatus());
        verify(courseCohorts, never()).save(any());
    }

    @Test
    void reconciliationWithACalibrationMakesItApproved() {
        cohort.setCalibrationActivationId(UUID.randomUUID());
        lockReturnsCohort();
        when(courseCohorts.save(any(CourseCohort.class))).thenAnswer(i -> i.getArgument(0));

        service.reconcile(COHORT_ID,
                Optional.of(new ActiveCalibration(COHORT_ID, UUID.randomUUID(), ACTIVATED_AT)), Instant.now());

        assertEquals(CalibrationStatus.APPROVED, cohort.getCalibrationStatus());
        assertNull(cohort.getCalibrationActivationId());
        assertFalse(cohort.isAiEnabled());
    }
}
