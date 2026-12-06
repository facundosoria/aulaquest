package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertNotificationRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.ManualNoticeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Dispatches student notices and resolves affected students for alerts (S3-28).
 */
@Component
@RequiredArgsConstructor
@Slf4j
@SuppressWarnings("PMD.GodClass")
public class AlertNotificationDispatcher {

    /** Default fallback actor identifier when unauthenticated. */
    private static final String DEFAULT_ACTOR = "system";

    /** Maximum allowed character length for actor identifier. */
    private static final int MAX_ACTOR_LENGTH = 64;

    /** Prefix for alert notification reason fallback. */
    private static final String REASON_PREFIX = "Academic risk alert: ";

    /** Idempotency key prefix for student notices. */
    private static final String KEY_PREFIX = "alert-";

    /** Key student separator. */
    private static final String KEY_STUDENT_SEP = "-student-";

    /** Query port for cohort student rosters and academic risk summaries. */
    private final CohortSummaryQuery cohortSummaryQuery;

    /** Service dispatching manual student notices (S3-28 / S3-31). */
    private final ManualNoticeService manualNoticeService;

    /**
     * Resolves affected students and dispatches notices to downstream service.
     *
     * @param alert alert entity to notify
     * @param request notification payload with optional student IDs and reason
     * @return count of dispatched notices
     */
    public int dispatchAlertNotifications(final Alert alert,
                                          final AlertNotificationRequestDto request) {
        if (alert.getCourseId() == null || alert.getCourseId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Alert must be associated with a course to notify students");
        }

        final List<UUID> targetStudentIds = resolveTargetStudents(alert, request);
        if (targetStudentIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "No affected students found to notify for alert " + alert.getId());
        }

        final String reason = resolveReason(alert, request);
        final String actorId = resolveCurrentActor();
        return sendNotices(alert, targetStudentIds, reason, actorId);
    }

    /**
     * Resolves target students either from explicit list or cohort query.
     *
     * @param alert alert entity
     * @param request notification payload
     * @return list of distinct student UUIDs
     */
    private List<UUID> resolveTargetStudents(final Alert alert,
                                             final AlertNotificationRequestDto request) {
        final List<UUID> explicitIds = extractExplicitStudentIds(request);
        if (!explicitIds.isEmpty()) {
            validateEnrolledStudents(alert.getCourseId(), explicitIds);
            return explicitIds;
        }
        return resolveCohortStudents(alert);
    }

    /**
     * Validates that explicit students belong to the alert course cohort.
     *
     * @param courseId course identifier
     * @param studentIds list of student identifiers
     */
    private void validateEnrolledStudents(final String courseId, final List<UUID> studentIds) {
        if (cohortSummaryQuery == null) {
            return;
        }
        for (UUID studentId : studentIds) {
            if (!cohortSummaryQuery.isStudentEnrolled(courseId, studentId.toString())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Student " + studentId + " is not enrolled in course " + courseId);
            }
        }
    }

    /**
     * Extracts and sanitizes explicit student IDs from request.
     *
     * @param request notification request
     * @return distinct non-null student UUIDs
     */
    private List<UUID> extractExplicitStudentIds(final AlertNotificationRequestDto request) {
        if (request == null || request.getStudentIds() == null || request.getStudentIds().isEmpty()) {
            return List.of();
        }
        return request.getStudentIds().stream()
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
    }

    /**
     * Resolves students from cohort summary query based on alert indicator.
     *
     * @param alert alert entity
     * @return list of student UUIDs
     */
    private List<UUID> resolveCohortStudents(final Alert alert) {
        if (cohortSummaryQuery == null) {
            return List.of();
        }
        final List<StudentActivitySummaryDto> summaries =
                cohortSummaryQuery.getCohortSummary(alert.getCourseId());
        if (summaries == null || summaries.isEmpty()) {
            return List.of();
        }
        return filterStudentsByIndicator(alert, summaries);
    }

    /**
     * Filters student summaries by alert indicator.
     *
     * @param alert alert entity
     * @param summaries student activity summaries
     * @return student UUIDs matching indicator criteria
     */
    private List<UUID> filterStudentsByIndicator(final Alert alert,
                                                 final List<StudentActivitySummaryDto> summaries) {
        final AlertIndicator indicator = alert.getIndicator();
        if (indicator == AlertIndicator.HIGH_RISK_STUDENTS_RATE) {
            return filterHighRiskStudents(summaries);
        }
        if (indicator == AlertIndicator.FAILURE_RATE) {
            return filterFailedStudents(summaries);
        }
        if (indicator == AlertIndicator.INACTIVITY_DAYS) {
            return filterInactiveStudents(alert, summaries);
        }
        if (indicator == AlertIndicator.DROPOUT_RATE) {
            return filterDropoutStudents(summaries);
        }
        if (indicator == AlertIndicator.CSAT_SATISFACTION || indicator == AlertIndicator.CSAT_DETRACTORS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Indicator " + indicator + " does not target individual students automatically; "
                            + "explicit student_ids must be provided");
        }
        return List.of();
    }

    /**
     * Filters students classified with RED risk level.
     *
     * @param summaries cohort activity summaries
     * @return student UUIDs in high risk
     */
    private List<UUID> filterHighRiskStudents(final List<StudentActivitySummaryDto> summaries) {
        return summaries.stream()
                .filter(s -> s.getRiskLevel() == RiskLevel.RED)
                .map(s -> parseStudentUuid(s.getStudentId()))
                .flatMap(Optional::stream)
                .distinct()
                .collect(Collectors.toList());
    }

    /**
     * Filters students with one or more failed challenges.
     *
     * @param summaries cohort activity summaries
     * @return student UUIDs with failures
     */
    private List<UUID> filterFailedStudents(final List<StudentActivitySummaryDto> summaries) {
        return summaries.stream()
                .filter(s -> s.getChallengesFailed() != null && s.getChallengesFailed() > 0)
                .map(s -> parseStudentUuid(s.getStudentId()))
                .flatMap(Optional::stream)
                .distinct()
                .collect(Collectors.toList());
    }

    /**
     * Filters students exceeding inactivity days threshold.
     *
     * @param alert alert entity
     * @param summaries cohort activity summaries
     * @return student UUIDs with inactive days
     */
    private List<UUID> filterInactiveStudents(final Alert alert,
                                              final List<StudentActivitySummaryDto> summaries) {
        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        final long threshold = resolveInactivityThreshold(alert);
        return summaries.stream()
                .filter(s -> isStudentInactive(s, now, threshold))
                .map(s -> parseStudentUuid(s.getStudentId()))
                .flatMap(Optional::stream)
                .distinct()
                .collect(Collectors.toList());
    }

    /**
     * Checks if a student is inactive based on last activity instant.
     *
     * @param summary student summary
     * @param now current UTC timestamp
     * @param threshold inactivity days threshold
     * @return true if inactive, false otherwise
     */
    private boolean isStudentInactive(final StudentActivitySummaryDto summary,
                                      final OffsetDateTime now,
                                      final long threshold) {
        return summary.getLastActivityAt() == null
                || Duration.between(summary.getLastActivityAt(), now).toDays() >= threshold;
    }

    /**
     * Resolves inactivity threshold days from alert threshold or metric value.
     * Prioritizes maxValue (upper bound) over minValue (HU14/S3-28).
     *
     * @param alert alert entity
     * @return minimum days threshold
     */
    private long resolveInactivityThreshold(final Alert alert) {
        if (alert.getThreshold() != null) {
            if (alert.getThreshold().getMaxValue() != null) {
                return alert.getThreshold().getMaxValue().longValue();
            }
            if (alert.getThreshold().getMinValue() != null) {
                return alert.getThreshold().getMinValue().longValue();
            }
        }
        if (alert.getCurrentValue() != null) {
            return alert.getCurrentValue().longValue();
        }
        return 1L;
    }

    /**
     * Filters students with 0 attempts (dropout rate indicator).
     *
     * @param summaries cohort activity summaries
     * @return student UUIDs classified as dropouts
     */
    private List<UUID> filterDropoutStudents(final List<StudentActivitySummaryDto> summaries) {
        return summaries.stream()
                .filter(s -> s.getAttempts() == null || s.getAttempts() == 0)
                .map(s -> parseStudentUuid(s.getStudentId()))
                .flatMap(Optional::stream)
                .distinct()
                .collect(Collectors.toList());
    }

    /**
     * Parses a raw string student identifier into a UUID.
     *
     * @param rawId raw string representation of UUID
     * @return optional containing UUID if valid, empty otherwise
     */
    private Optional<UUID> parseStudentUuid(final String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(rawId.trim()));
        } catch (IllegalArgumentException ex) {
            log.warn("Invalid student UUID in cohort summary: {}", rawId);
            return Optional.empty();
        }
    }

    private int sendNotices(final Alert alert,
                            final List<UUID> studentIds,
                            final String reason,
                            final String actorId) {
        if (manualNoticeService == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Manual notice service is unavailable");
        }

        final String courseId = alert.getCourseId();
        int count = 0;
        for (UUID studentId : studentIds) {
            final String idempotencyKey = KEY_PREFIX + alert.getId() + KEY_STUDENT_SEP + studentId;
            final ManualNoticeRequestDto noticeReq = ManualNoticeRequestDto.builder()
                    .courseId(courseId)
                    .studentId(studentId)
                    .reason(reason)
                    .build();
            manualNoticeService.notify(noticeReq, idempotencyKey, actorId, alert.getOrganizationId());
            count++;
        }
        return count;
    }

    /**
     * Resolves notification reason, truncating to maximum length if needed.
     *
     * @param alert alert entity
     * @param request notification payload
     * @return sanitized reason string
     */
    private String resolveReason(final Alert alert,
                                 final AlertNotificationRequestDto request) {
        if (request != null && request.getReason() != null && !request.getReason().isBlank()) {
            return truncate(request.getReason().trim());
        }
        if (alert.getDetails() != null && !alert.getDetails().isBlank()) {
            return truncate(alert.getDetails().trim());
        }
        return REASON_PREFIX + alert.getIndicator();
    }

    /**
     * Truncates text to maximum allowed reason length.
     *
     * @param text input text
     * @return truncated text
     */
    private String truncate(final String text) {
        return text.length() > AlertNotificationRequestDto.REASON_MAX_LENGTH
                ? text.substring(0, AlertNotificationRequestDto.REASON_MAX_LENGTH)
                : text;
    }

    /**
     * Extracts username of current authenticated actor truncated to 64 chars.
     *
     * @return actor identifier
     */
    public String resolveCurrentActor() {
        final Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getName() != null && !auth.getName().isBlank()) {
            final String name = auth.getName().trim();
            return name.length() > MAX_ACTOR_LENGTH ? name.substring(0, MAX_ACTOR_LENGTH) : name;
        }
        return DEFAULT_ACTOR;
    }
}
