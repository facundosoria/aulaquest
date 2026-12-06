package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ManualAlert;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ManualAlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.ManualAlertService;
import ar.edu.utn.frc.tup.p4.reporting.services.ManualNoticeService;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.ManualAlertAuditor;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import lombok.RequiredArgsConstructor;
import org.modelmapper.ModelMapper;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Default {@link ManualAlertService}: the alert, its notices and their outbox
 * events share one transaction, so a failure leaves nothing and sends nothing.
 */
@Service
@RequiredArgsConstructor
public class ManualAlertServiceImpl implements ManualAlertService {

    /** Actor stored when the security context carries no name. */
    private static final String DEFAULT_ACTOR = "system";

    /** Prefix of the idempotency key of each student notice. */
    private static final String NOTICE_KEY_PREFIX = "manual-alert-";

    /** Separator between the alert and the student in a notice key. */
    private static final String NOTICE_KEY_STUDENT = "-student-";

    /** Answer to a key its author already used for a different alert. */
    private static final String KEY_REUSED_MESSAGE =
            "The Idempotency-Key was already used with a different request";

    /** Repository of manual alerts. */
    private final ManualAlertRepository manualAlertRepository;

    /** Sends each student notice through the outbox (S3-31). */
    private final ManualNoticeService manualNoticeService;

    /** Resolves and checks the students who receive the alert. */
    private final ManualAlertRecipientResolver recipientResolver;

    /** Applies the caller's course scope (403 for a course not taught). */
    private final ReportScopeResolver reportScopeResolver;

    /** Maps alerts to their response. */
    private final ModelMapper modelMapper;

    /** Records successful mutations in this action's transaction. */
    private final ManualAlertAuditor auditor;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public ManualAlertResponseDto create(final ManualAlertRequestDto request, final String idempotencyKey) {
        final String key = requireIdempotencyKey(idempotencyKey);
        final String courseId = request.getCourseId().trim();
        final UUID organizationId = reportScopeResolver.resolve(courseId).getOrganizationId();

        final String actor = currentActor();
        final List<UUID> chosen = chosenStudents(request);
        final String requestHash = ManualAlertFingerprint.of(courseId, request, chosen);
        final Optional<ManualAlert> existing = manualAlertRepository.findByCreatedByAndIdempotencyKey(actor, key);
        if (existing.isPresent()) {
            return replay(existing.get(), requestHash);
        }

        final List<UUID> students = recipientResolver.resolve(request.getRecipients(), chosen, courseId);
        final ManualAlert alert = newAlert(request, key, organizationId, courseId, students.size(), actor, requestHash);
        if (manualAlertRepository.insertIfAbsent(alert) == 0) {
            // Hidden by the scope: the same author used the key in another course.
            final ManualAlert stored = manualAlertRepository.findByCreatedByAndIdempotencyKey(actor, key)
                    .orElseThrow(() -> new BusinessConflictException(KEY_REUSED_MESSAGE));
            if (!organizationId.equals(stored.getOrganizationId())) {
                throw new BusinessConflictException(KEY_REUSED_MESSAGE);
            }
            return replay(stored, requestHash);
        }

        for (UUID studentId : students) {
            final ManualNoticeRequestDto notice = ManualNoticeRequestDto.builder()
                    .courseId(courseId)
                    .studentId(studentId)
                    .reason(alert.getMessage())
                    .build();
            manualNoticeService.notify(notice, NOTICE_KEY_PREFIX + alert.getId() + NOTICE_KEY_STUDENT + studentId,
                    alert.getCreatedBy(), organizationId);
        }
        auditor.created(alert);
        return toResponse(alert, false);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public List<ManualAlertResponseDto> list(final String courseId) {
        final String course = courseId == null || courseId.isBlank() ? null : courseId.trim();
        final UUID organizationId = reportScopeResolver.resolve(course).getOrganizationId();
        final List<ManualAlert> alerts = course == null
                ? manualAlertRepository.findAllByOrganizationIdAndDeletedAtIsNullOrderByCreatedAtDesc(organizationId)
                : manualAlertRepository.findByOrganizationIdAndCourseIdAndDeletedAtIsNullOrderByCreatedAtDesc(
                        organizationId, course);
        return alerts.stream().map(alert -> toResponse(alert, false)).toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public void delete(final UUID alertId) {
        if (alertId == null) {
            throw new IllegalArgumentException("Manual alert ID must not be null");
        }
        // Organization-wide scope: only an ADMIN of the organization removes.
        final UUID organizationId = reportScopeResolver.resolve(null).getOrganizationId();
        final ManualAlert before = manualAlertRepository.findByIdAndOrganizationId(alertId, organizationId)
                .orElseThrow(() -> manualAlertNotFound(alertId));
        if (manualAlertRepository.markDeleted(alertId, organizationId, OffsetDateTime.now(ZoneOffset.UTC)) == 0) {
            throw manualAlertNotFound(alertId);
        }
        auditor.deleted(before);
    }

    /** Builds the same not-found response for missing or concurrently removed rows.
     * @param alertId requested manual alert identifier
     * @return domain exception without disclosing another tenant's metadata
     */
    private ResourceNotFoundException manualAlertNotFound(final UUID alertId) {
        return new ResourceNotFoundException(BackofficeErrorCode.BACKOFFICE_ALERT_NOT_FOUND,
                Map.of("manual_alert_id", String.valueOf(alertId)),
                "Manual alert not found with ID: " + alertId);
    }

    private String requireIdempotencyKey(final String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("The Idempotency-Key header is mandatory");
        }
        final String key = idempotencyKey.trim();
        if (key.length() > ManualAlert.IDEMPOTENCY_KEY_MAX_LENGTH) {
            throw new IllegalArgumentException("The Idempotency-Key header must contain at most "
                    + ManualAlert.IDEMPOTENCY_KEY_MAX_LENGTH + " characters");
        }
        return key;
    }

    /**
     * Answers a repeated key: the stored alert for the same request, a 409
     * otherwise, so an edited text never gets back an alert it did not send.
     * @param stored alert stored with the key
     * @param requestHash fingerprint of the current request
     * @return the stored alert marked as replayed
     */
    private ManualAlertResponseDto replay(final ManualAlert stored, final String requestHash) {
        if (!requestHash.equals(stored.getRequestHash())) {
            throw new BusinessConflictException(KEY_REUSED_MESSAGE);
        }
        return toResponse(stored, true);
    }

    /**
     * The students named in the request, without nulls or repetitions.
     * @param request the alert request
     * @return the chosen students in request order, never null
     */
    private static List<UUID> chosenStudents(final ManualAlertRequestDto request) {
        return request.getStudentIds() == null
                ? List.of()
                : request.getStudentIds().stream().filter(Objects::nonNull).distinct().toList();
    }

    private ManualAlert newAlert(final ManualAlertRequestDto request, final String key, final UUID organizationId,
                                 final String courseId, final int noticesCount, final String actor, final String requestHash) {
        final ManualAlert alert = new ManualAlert();
        alert.setId(UUID.randomUUID());
        alert.setIdempotencyKey(key);
        alert.setOrganizationId(organizationId);
        alert.setCourseId(courseId);
        alert.setTitle(request.getTitle().trim());
        alert.setMessage(request.getMessage().trim());
        alert.setRecipients(request.getRecipients());
        alert.setNoticesCount(noticesCount);
        alert.setCreatedBy(actor);
        alert.setCreatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        alert.setRequestHash(requestHash);
        return alert;
    }

    private String currentActor() {
        final Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null || auth.getName().isBlank()) {
            return DEFAULT_ACTOR;
        }
        final String name = auth.getName().trim();
        return name.length() > ManualAlert.IDENTIFIER_LENGTH ? name.substring(0, ManualAlert.IDENTIFIER_LENGTH) : name;
    }

    private ManualAlertResponseDto toResponse(final ManualAlert alert, final boolean replayed) {
        final ManualAlertResponseDto response = modelMapper.map(alert, ManualAlertResponseDto.class);
        response.setReplayed(replayed);
        return response;
    }
}
