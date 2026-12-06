package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.ActiveCalibration;
import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.ProcessedLlmEvent;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedLlmEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Projects the calibration truth reported by LLM Evaluation onto the cohort.
 * Only an activated calibration makes the status APPROVED; a suspended one
 * brings it back to PENDING. AI usage is enabled here only when the teacher had
 * already asked for it, never on behalf of LLM.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CalibrationProjectionService {

    /** Records applied and ignored events, for auditing the projection. */
    private static final Logger LOG = LoggerFactory.getLogger(CalibrationProjectionService.class);

    /** Cohort persistence. */
    private final CourseCohortRepository courseCohorts;

    /** Idempotency records of the consumed events. */
    private final ProcessedLlmEventRepository processedEvents;

    /** Notifies when ai_enabled changes so consumers can invalidate cache. */
    private CohortAiToggledNotifier aiToggledNotifier;

    /**
     * Creates the projection service.
     *
     * @param courseCohortRepository cohort persistence
     * @param processedLlmEventRepository idempotency records
     */
    public CalibrationProjectionService(CourseCohortRepository courseCohortRepository,
                                        ProcessedLlmEventRepository processedLlmEventRepository) {
        this(courseCohortRepository, processedLlmEventRepository, null);
    }

    /**
     * Creates the projection service with its AI notifier collaborator.
     *
     * @param courseCohortRepository cohort persistence
     * @param processedLlmEventRepository idempotency records
     * @param notifier notifier for AI toggled events
     */
    @org.springframework.beans.factory.annotation.Autowired
    public CalibrationProjectionService(CourseCohortRepository courseCohortRepository,
                                        ProcessedLlmEventRepository processedLlmEventRepository,
                                        @org.springframework.beans.factory.annotation.Autowired(required = false)
                                        CohortAiToggledNotifier notifier) {
        this.courseCohorts = courseCohortRepository;
        this.processedEvents = processedLlmEventRepository;
        this.aiToggledNotifier = notifier;
    }

    /**
     * Sets the notifier for AI toggled events.
     * @param notifier notifier for AI toggled events
     */
    public void setAiToggledNotifier(CohortAiToggledNotifier notifier) {
        this.aiToggledNotifier = notifier;
    }

    /**
     * Applies a CALIBRATION_ACTIVATED event. When the teacher had asked for AI
     * before calibrating, the request is honoured in the same transaction.
     *
     * @param eventId identifier of the consumed event
     * @param cohortId cohort carried as course_id
     * @param activationId activation that is now in force
     * @param occurredAt moment of the activation
     */
    @Transactional
    public void activated(UUID eventId, UUID cohortId, UUID activationId, Instant occurredAt) {
        if (alreadyProcessed(eventId)) {
            return;
        }
        Optional<CourseCohort> found = courseCohorts.findByIdAndActiveTrueForUpdate(cohortId);
        if (found.isPresent()) {
            CourseCohort cohort = found.get();
            if (!isStale(cohort, occurredAt)) {
                boolean previousAiEnabled = cohort.isAiEnabled();
                applyActivation(cohort, activationId, occurredAt);
                CourseCohort saved = courseCohorts.save(cohort);
                if (aiToggledNotifier != null) {
                    aiToggledNotifier.notifyIfChanged(saved, previousAiEnabled);
                }
            }
        } else {
            LOG.info("Ignoring activation {} for unknown or deactivated cohort {}", activationId, cohortId);
        }
        markProcessed(eventId, "CALIBRATION_ACTIVATED");
    }

    /**
     * Applies a CALIBRATION_SUSPENDED event: the cohort goes back to PENDING and
     * keeps its current AI usage.
     *
     * @param eventId identifier of the consumed event
     * @param cohortId cohort carried as course_id
     * @param activationId suspended activation
     * @param occurredAt moment of the suspension
     */
    @Transactional
    public void suspended(UUID eventId, UUID cohortId, UUID activationId, Instant occurredAt) {
        if (alreadyProcessed(eventId)) {
            return;
        }
        Optional<CourseCohort> found = courseCohorts.findByIdAndActiveTrueForUpdate(cohortId);
        if (found.isPresent()) {
            CourseCohort cohort = found.get();
            if (isCurrentActivation(cohort, activationId) && !isStale(cohort, occurredAt)) {
                cohort.setCalibrationStatus(CalibrationStatus.PENDING);
                cohort.setCalibrationActivationId(activationId);
                cohort.setCalibrationEventAt(occurredAt);
                cohort.setLastUpdatedDatetime(LocalDateTime.now());
                courseCohorts.save(cohort);
            }
        } else {
            LOG.info("Ignoring suspension {} for unknown or deactivated cohort {}", activationId, cohortId);
        }
        markProcessed(eventId, "CALIBRATION_SUSPENDED");
    }

    /**
     * Reconciles the projection with LLM Evaluation. When LLM reports no active
     * calibration (404), it turns AI off and marks calibration PENDING so the
     * tutor is not used without an approved calibration.
     *
     * @param cohortId cohort to reconcile
     * @param active calibration in force, or empty when LLM reported 404
     * @param observedAt moment the HTTP read started; newer events win
     */
    @Transactional
    public void reconcile(UUID cohortId, Optional<ActiveCalibration> active, Instant observedAt) {
        Optional<CourseCohort> found = courseCohorts.findByIdAndActiveTrueForUpdate(cohortId);
        if (found.isEmpty()) {
            return;
        }
        CourseCohort cohort = found.get();
        if (cohort.getCalibrationEventAt() != null && observedAt != null
                && cohort.getCalibrationEventAt().isAfter(observedAt)) {
            return;
        }
        boolean previousAiEnabled = cohort.isAiEnabled();
        cohort.setCalibrationCheckedAt(Instant.now());
        if (active.isPresent()) {
            ActiveCalibration calibration = active.get();
            if (!isStale(cohort, calibration.activatedAt())) {
                // The endpoint does not return the activation id; the identity is
                // unknown, so any later suspension must be allowed to apply.
                cohort.setCalibrationActivationId(null);
                applyActivation(cohort, null, calibration.activatedAt());
            }
        } else {
            cohort.setCalibrationStatus(CalibrationStatus.PENDING);
            cohort.setCalibrationActivationId(null);
            cohort.setAiEnabled(false);
        }
        cohort.setLastUpdatedDatetime(LocalDateTime.now());
        CourseCohort saved = courseCohorts.save(cohort);
        if (aiToggledNotifier != null) {
            aiToggledNotifier.notifyIfChanged(saved, previousAiEnabled);
        }
    }

    private void applyActivation(CourseCohort cohort, UUID activationId, Instant occurredAt) {
        cohort.setCalibrationStatus(CalibrationStatus.APPROVED);
        if (activationId != null) {
            cohort.setCalibrationActivationId(activationId);
        }
        if (occurredAt != null) {
            cohort.setCalibrationEventAt(occurredAt);
        }
        if (cohort.getAiRequestedAt() != null && cohort.getStatus() != CohortStatus.ARCHIVED) {
            cohort.setAiEnabled(true);
        }
        cohort.setAiRequestedAt(null);
        cohort.setAiRequestedBy(null);
        cohort.setLastUpdatedDatetime(LocalDateTime.now());
    }

    private boolean isCurrentActivation(CourseCohort cohort, UUID activationId) {
        return cohort.getCalibrationActivationId() == null
                || activationId == null
                || cohort.getCalibrationActivationId().equals(activationId);
    }

    private boolean isStale(CourseCohort cohort, Instant occurredAt) {
        return cohort.getCalibrationEventAt() != null
                && occurredAt != null
                && occurredAt.isBefore(cohort.getCalibrationEventAt());
    }

    private boolean alreadyProcessed(UUID eventId) {
        return eventId != null && processedEvents.existsById(eventId);
    }

    private void markProcessed(UUID eventId, String eventType) {
        if (eventId != null) {
            processedEvents.save(new ProcessedLlmEvent(eventId, eventType, Instant.now()));
        }
    }
}
