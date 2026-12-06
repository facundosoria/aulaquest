package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.events.OutboxEventRequestDto;
import ar.edu.utn.frc.tup.p4.administration.services.DomainEventOutbox;
import ar.edu.utn.frc.tup.p4.reporting.dtos.events.ManualStudentNoticeRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeResultDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.NoticeDispatch;
import ar.edu.utn.frc.tup.p4.reporting.repositories.NoticeDispatchRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.ManualNoticeService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

/**
 * Default {@link ManualNoticeService} implementation with transactional outbox.
 */
@Service
public class ManualNoticeServiceImpl implements ManualNoticeService {

    /** Event type routed by notifications service. */
    private static final String EVENT_TYPE = "MANUAL_STUDENT_NOTICE_REQUESTED";

    /** Aggregate name for outbox message. */
    private static final String AGGREGATE_TYPE = "NoticeDispatch";

    /** Source tag carried in payload. */
    private static final String SOURCE = "backoffice-service";

    /** Suffix for character length validation error messages. */
    private static final String CHARACTERS_SUFFIX = " characters";

    /** Repository for notice dispatches. */
    private final NoticeDispatchRepository noticeDispatchRepository;

    /** Transactional outbox for emitting domain events. */
    private final DomainEventOutbox domainEventOutbox;

    /** Notification topic configured for outbox dispatches. */
    private final String noticeTopic;

    /**
     * Creates the service.
     *
     * @param repository repository for notices
     * @param outbox outbox for event publishing
     * @param topic notification topic name
     */
    public ManualNoticeServiceImpl(NoticeDispatchRepository repository,
                                  DomainEventOutbox outbox,
                                  @Value("${app.notifications.topic:notifications.events}") String topic) {
        this.noticeDispatchRepository = repository;
        this.domainEventOutbox = outbox;
        this.noticeTopic = topic;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public ManualNoticeResultDto notify(ManualNoticeRequestDto request, String idempotencyKey,
                                        String actorId, UUID organizationId) {
        if (organizationId == null) {
            throw new IllegalStateException("The notice needs the organization of its course");
        }
        validate(request, idempotencyKey, actorId);

        String trimmedKey = idempotencyKey.trim();
        Optional<NoticeDispatch> existing =
                noticeDispatchRepository.findByOrganizationIdAndIdempotencyKey(organizationId, trimmedKey);
        if (existing.isPresent()) {
            return toResult(existing.get(), true);
        }

        return createNotice(request, trimmedKey, actorId.trim(), organizationId);
    }

    private ManualNoticeResultDto createNotice(ManualNoticeRequestDto request, String idempotencyKey,
                                               String actorId, UUID organizationId) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        NoticeDispatch notice = new NoticeDispatch();
        notice.setId(UUID.randomUUID());
        notice.setOrganizationId(organizationId);
        notice.setIdempotencyKey(idempotencyKey);
        notice.setCourseId(request.getCourseId().trim());
        notice.setStudentId(request.getStudentId());
        notice.setReason(request.getReason().trim());
        notice.setRequestedBy(actorId);
        notice.setCreatedAt(now);

        int inserted = noticeDispatchRepository.insertIfAbsent(notice);
        if (inserted == 0) {
            NoticeDispatch existing = noticeDispatchRepository.findByOrganizationIdAndIdempotencyKey(organizationId, idempotencyKey)
                    .orElseThrow(() -> new IllegalStateException("Notice not found for existing key"));
            return toResult(existing, true);
        }

        domainEventOutbox.append(OutboxEventRequestDto.builder()
                .aggregateType(AGGREGATE_TYPE)
                .aggregateId(notice.getId().toString())
                .partitionKey(notice.getStudentId().toString())
                .eventType(EVENT_TYPE)
                .payload(payloadOf(notice))
                .topic(noticeTopic)
                .organizationId(organizationId)
                .build());

        return toResult(notice, false);
    }

    private ManualStudentNoticeRequestedPayloadDto payloadOf(NoticeDispatch notice) {
        return ManualStudentNoticeRequestedPayloadDto.builder()
                .noticeId(notice.getId())
                .courseCohortId(notice.getCourseId())
                .courseId(notice.getCourseId())
                .studentId(notice.getStudentId())
                .reason(notice.getReason())
                .sentBy(notice.getRequestedBy())
                .source(SOURCE)
                .build();
    }

    private void validate(ManualNoticeRequestDto request, String idempotencyKey, String actorId) {
        if (request == null) {
            throw new IllegalArgumentException("The notice request must not be null");
        }
        if (request.getCourseId() == null || request.getCourseId().isBlank()) {
            throw new IllegalArgumentException("The course_id is mandatory");
        }
        if (request.getCourseId().trim().length() > NoticeDispatch.IDENTIFIER_LENGTH) {
            throw new IllegalArgumentException("The course_id must contain at most "
                    + NoticeDispatch.IDENTIFIER_LENGTH + CHARACTERS_SUFFIX);
        }
        if (request.getStudentId() == null) {
            throw new IllegalArgumentException("The student_id is mandatory");
        }
        if (request.getReason() == null || request.getReason().isBlank()) {
            throw new IllegalArgumentException("The reason is mandatory");
        }
        if (request.getReason().trim().length() > NoticeDispatch.REASON_MAX_LENGTH) {
            throw new IllegalArgumentException("The reason must contain at most "
                    + NoticeDispatch.REASON_MAX_LENGTH + CHARACTERS_SUFFIX);
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("The idempotency key is mandatory");
        }
        if (idempotencyKey.trim().length() > NoticeDispatch.IDEMPOTENCY_KEY_MAX_LENGTH) {
            throw new IllegalArgumentException("The idempotency key must contain at most "
                    + NoticeDispatch.IDEMPOTENCY_KEY_MAX_LENGTH + CHARACTERS_SUFFIX);
        }
        if (actorId == null || actorId.isBlank()) {
            throw new IllegalArgumentException("The actor is mandatory");
        }
        if (actorId.trim().length() > NoticeDispatch.IDENTIFIER_LENGTH) {
            throw new IllegalArgumentException("The actor must contain at most "
                    + NoticeDispatch.IDENTIFIER_LENGTH + CHARACTERS_SUFFIX);
        }
    }

    private ManualNoticeResultDto toResult(NoticeDispatch notice, boolean replayed) {
        return ManualNoticeResultDto.builder()
                .noticeId(notice.getId())
                .createdAt(notice.getCreatedAt())
                .replayed(replayed)
                .build();
    }
}
