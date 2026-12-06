package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.events.OutboxEventRequestDto;
import ar.edu.utn.frc.tup.p4.administration.services.DomainEventOutbox;
import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.events.StudentAtHighRiskEventPayload;
import ar.edu.utn.frc.tup.p4.reporting.entities.CohortRoster;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentActivitySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CohortRosterRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentActivitySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.StudentRiskRecomputationService;
import ar.edu.utn.frc.tup.p4.reporting.services.risk.AcademicRiskClassifier;
import ar.edu.utn.frc.tup.p4.reporting.services.risk.RiskEvaluationResult;
import ar.edu.utn.frc.tup.p4.reporting.services.risk.RiskProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.risk.StudentRiskMetrics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.modelmapper.ModelMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Service orchestrating student academic risk recomputation
 * and outbox event publishing on RED transition.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StudentRiskRecomputationServiceImpl implements StudentRiskRecomputationService {

    /** Event type emitted when a student enters high academic risk. */
    public static final String EVENT_TYPE_STUDENT_AT_HIGH_RISK = "STUDENT_AT_HIGH_RISK";

    /** Aggregate type for student risk domain events. */
    public static final String AGGREGATE_TYPE_STUDENT_RISK = "StudentRisk";

    /** Risk level label matching contratos-kafka v8 §4.3.A. */
    public static final String RISK_LEVEL_HIGH = "HIGH";

    /** Risk level label matching legacy CONTRATOS_JSON.md §2.3. */
    public static final String RISK_LEVEL_CRITICO_ROJO = "CRITICO_ROJO";

    /** Scale factor for rounding rates to two decimal places. */
    private static final double RATE_ROUNDING_SCALE = 100.0;

    /** Repository for student activity summaries. */
    private final StudentActivitySummaryRepository studentActivitySummaryRepository;

    /** Repository for cohort roster records. */
    private final CohortRosterRepository cohortRosterRepository;

    /** Domain engine for academic risk classification. */
    private final AcademicRiskClassifier academicRiskClassifier;

    /** Risk thresholds and properties. */
    private final RiskProperties riskProperties;

    /** Transactional outbox for publishing domain events. */
    private final DomainEventOutbox domainEventOutbox;

    /** ModelMapper bean for entity to DTO transformations. */
    private final ModelMapper modelMapper;

    /** Registry for operational metrics. */
    private final MeterRegistry meterRegistry;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public StudentActivitySummaryDto recomputeStudentRisk(String courseId, String studentId, OffsetDateTime now) {
        return recomputeStudentRisk(courseId, studentId, now, false);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public StudentActivitySummaryDto recomputeStudentRisk(String courseId, String studentId, OffsetDateTime now,
            boolean firstEvaluation) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException("Course ID must not be null or blank");
        }
        if (studentId == null || studentId.isBlank()) {
            throw new IllegalArgumentException("Student ID must not be null or blank");
        }

        OffsetDateTime evaluationTime = now != null ? now : OffsetDateTime.now(ZoneOffset.UTC);
        String trimmedCourseId = courseId.trim();
        String trimmedStudentId = studentId.trim();

        // 1. Retrieve or initialize StudentActivitySummary entity.
        // A summary the caller just created (the read model projector)
        // exists but was never evaluated: its default GREEN is no level.
        Optional<StudentActivitySummary> stored = studentActivitySummaryRepository
                .findByCourseIdAndStudentId(trimmedCourseId, trimmedStudentId);
        boolean isFirstComputation = firstEvaluation || stored.isEmpty();

        // 2. Lookup enrollment info (a new summary takes its organization here)
        Optional<CohortRoster> rosterRecord = cohortRosterRepository
                .findByCourseIdAndStudentId(trimmedCourseId, trimmedStudentId);

        StudentActivitySummary entity = stored.orElseGet(() -> createInitialSummary(
                trimmedCourseId, trimmedStudentId, evaluationTime,
                rosterRecord.map(CohortRoster::getOrganizationId).orElse(null)));

        RiskLevel previousLevel = isFirstComputation ? null : entity.getRiskLevel();

        OffsetDateTime enrolledAt = rosterRecord.map(CohortRoster::getEnrolledAt).orElse(null);

        // 3. Map to domain metrics
        StudentRiskMetrics metrics = StudentRiskMetrics.builder()
                .attempts(entity.getAttempts())
                .passed(entity.getPassed())
                .failed(entity.getFailed())
                .challengesPassed(entity.getChallengesPassed())
                .challengesFailed(entity.getChallengesFailed())
                .livesExhausted(entity.getLivesExhausted())
                .lastActivityAt(entity.getLastActivityAt())
                .enrolledAt(enrolledAt)
                .build();

        // 4. Execute domain classification
        RiskEvaluationResult evaluation = academicRiskClassifier.classify(metrics, riskProperties, evaluationTime);

        // 5. Update state preserving previous level
        entity.setPreviousRiskLevel(previousLevel);
        entity.setRiskLevel(evaluation.getRiskLevel());
        entity.setRiskFactors(evaluation.getJoinedRiskFactors());
        entity.setRiskComputedAt(evaluationTime);

        // 6. Persist and return mapped DTO
        StudentActivitySummary saved = studentActivitySummaryRepository.save(entity);
        log.debug("Recomputed risk for student {} in course {}: level={}, factors={}",
                trimmedStudentId, trimmedCourseId, saved.getRiskLevel(), saved.getRiskFactors());

        // 7. Emit outbox event ONLY on genuine transition to RED
        boolean isTransitionToRed = previousLevel != null
                && previousLevel != RiskLevel.RED
                && saved.getRiskLevel() == RiskLevel.RED;

        if (isTransitionToRed) {
            if (CanonicalUuids.isCanonical(saved.getStudentId())) {
                publishStudentAtHighRiskEvent(saved, metrics, evaluationTime);
            } else {
                skipHighRiskEvent(saved);
            }
        }

        return modelMapper.map(saved, StudentActivitySummaryDto.class);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public List<StudentActivitySummaryDto> recomputeCourseRisk(String courseId, OffsetDateTime now) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException("Course ID must not be null or blank");
        }

        OffsetDateTime evaluationTime = now != null ? now : OffsetDateTime.now(ZoneOffset.UTC);
        String trimmedCourseId = courseId.trim();

        // Collect all distinct student IDs from roster and existing activity summaries
        Set<String> studentIds = new HashSet<>();
        cohortRosterRepository.findByCourseId(trimmedCourseId).forEach(r -> studentIds.add(r.getStudentId()));
        studentActivitySummaryRepository.findByCourseId(trimmedCourseId).forEach(s -> studentIds.add(s.getStudentId()));

        List<StudentActivitySummaryDto> results = new ArrayList<>();
        for (String studentId : studentIds) {
            results.add(recomputeStudentRisk(trimmedCourseId, studentId, evaluationTime));
        }

        return results;
    }

    /**
     * Skips publishing when the student ID is not a canonical UUID.
     *
     * @param summary student activity summary entity
     */
    private void skipHighRiskEvent(StudentActivitySummary summary) {
        Counter.builder("backoffice.notifications.skipped")
                .tag("event_type", EVENT_TYPE_STUDENT_AT_HIGH_RISK)
                .tag("reason", "non_uuid_student")
                .register(meterRegistry)
                .increment();
        log.warn("Skipping {} notification: student ID is not a canonical UUID (course: {})",
                EVENT_TYPE_STUDENT_AT_HIGH_RISK, summary.getCourseId());
    }

    /**
     * Publishes a high risk event to the Transactional Outbox.
     *
     * @param summary student activity summary entity
     * @param metrics evaluated student metrics
     * @param now evaluation timestamp
     */
    private void publishStudentAtHighRiskEvent(StudentActivitySummary summary,
                                               StudentRiskMetrics metrics,
                                               OffsetDateTime now) {
        Duration inactivity = academicRiskClassifier.calculateInactivity(metrics, now);
        long inactivityDays = Math.max(0L, inactivity.toDays());

        int attempts = summary.getAttempts() != null ? summary.getAttempts() : 0;
        int failed = summary.getFailed() != null ? summary.getFailed() : 0;
        double failedAttemptsRate = attempts > 0 ? (double) failed / attempts : 0.0;

        double roundedRate = Math.round(failedAttemptsRate * RATE_ROUNDING_SCALE) / RATE_ROUNDING_SCALE;

        List<String> factorList = summary.getRiskFactors() != null && !summary.getRiskFactors().isBlank()
                ? Arrays.stream(summary.getRiskFactors().split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .toList()
                : List.of();

        StudentAtHighRiskEventPayload payload = StudentAtHighRiskEventPayload.builder()
                .courseId(summary.getCourseId())
                .studentId(summary.getStudentId())
                .riskScore(roundedRate)
                .riskLevel(RISK_LEVEL_HIGH)
                .inactivityDays(inactivityDays)
                .failedAttemptsRate(roundedRate)
                .riskFactors(factorList)
                .recommendedAction("Intervencion docente recomendada")
                .occurredAt(summary.getRiskComputedAt())
                .build();

        OutboxEventRequestDto outboxEvent = OutboxEventRequestDto.builder()
                .aggregateType(AGGREGATE_TYPE_STUDENT_RISK)
                .aggregateId(summary.getCourseId() + ":" + summary.getStudentId())
                // Key = recipient (#182): every notification of a student stays in order.
                .partitionKey(summary.getStudentId())
                .eventType(EVENT_TYPE_STUDENT_AT_HIGH_RISK)
                .topic(riskProperties.getNotificationEventsTopic())
                .payload(payload)
                .build();

        domainEventOutbox.append(outboxEvent);
        log.info("Emitted {} outbox event for student {} in course {}",
                EVENT_TYPE_STUDENT_AT_HIGH_RISK, summary.getStudentId(), summary.getCourseId());
    }

    /**
     * Creates an initial default activity summary for an enrolled student.
     * @param courseId course identifier
     * @param studentId student identifier
     * @param now reference timestamp
     * @param organizationId organization of the student's roster entry
     * @return initialized student activity summary
     */
    private StudentActivitySummary createInitialSummary(String courseId, String studentId, OffsetDateTime now,
            UUID organizationId) {
        if (organizationId == null) {
            throw new IllegalStateException("No organization for student " + studentId + " in course " + courseId);
        }
        StudentActivitySummary summary = new StudentActivitySummary();
        summary.setOrganizationId(organizationId);
        summary.setCourseId(courseId);
        summary.setStudentId(studentId);
        summary.setAttempts(0);
        summary.setPassed(0);
        summary.setFailed(0);
        summary.setLivesExhausted(0);
        summary.setRiskLevel(RiskLevel.GREEN);
        summary.setRiskComputedAt(now);
        return summary;
    }
}

