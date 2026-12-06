package com.utn.socialnotifications.notifications.service;

import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.common.text.HtmlSanitizer;
import com.utn.socialnotifications.common.text.TextLimiter;
import com.utn.socialnotifications.config.KafkaConfig;
import com.utn.socialnotifications.notifications.dto.ChallengeNotificationPreview;
import com.utn.socialnotifications.notifications.dto.ChallengePublishedPayload;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.ProcessedEvent;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fans a {@code CHALLENGE_PUBLISHED} event out as one in-app notification per student, folding in
 * the docente's optional custom text.
 *
 * <p>Composition is fixed here: a blank or markup-only custom text becomes
 * {@code Nuevo desafío: {title}. Fecha límite: {dueDate}}; otherwise
 * {@code {title} — {text} (Vence: {dueDate})}. Due dates are {@code dd/MM/yyyy HH:mm} UTC.</p>
 *
 * <p>Every saved row also goes through
 * {@link UserNotificationService#publishReceived(UserNotification)}, which bumps that student's
 * unread badge and emits {@code NOTIFICATION_RECEIVED} on their live stream, so the bell reacts
 * to a challenge publish without the client having to poll.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChallengePublishNotificationService {

    /** Notification body maximum length, taken from the entity column. */
    private static final int BODY_MAX_LENGTH = UserNotification.BODY_LENGTH;

    /** Notification title maximum length, taken from the entity column. */
    private static final int TITLE_MAX_LENGTH = UserNotification.TITLE_LENGTH;

    /** Fallback title when the challenge title is missing or markup-only. */
    private static final String DEFAULT_TITLE = "Nuevo desafío";

    /** Docente custom text is cut here, before the due date is appended, so the date survives. */
    static final int CUSTOM_TEXT_MAX_LENGTH = 300;

    /** Human-readable due date format shown to students, in UTC. */
    private static final DateTimeFormatter DUE_DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneOffset.UTC);

    /** Per-user notification persistence. */
    private final UserNotificationRepository userNotificationRepository;

    /** Idempotency store. */
    private final ProcessedEventRepository processedEventRepository;

    /** Sanitizes docente-authored free text (desafío title and custom message) before use. */
    private final HtmlSanitizer htmlSanitizer;

    /** Bumps the unread badge and emits {@code NOTIFICATION_RECEIVED} for each saved row. */
    private final UserNotificationService userNotificationService;

    /** Confirms student recipients are members of the published event's organization. */
    private final NotificationRecipientResolver recipientResolver;

    /**
     * Creates the challenge-publish notification service.
     *
     * @param userNotifications per-user notification repository.
     * @param processedEvents processed event repository.
     * @param sanitizer HTML sanitizer for docente-authored text.
     * @param notificationService bumps the unread badge and emits the live bell event per
     *                            recipient once their row is saved.
     */
    public ChallengePublishNotificationService(final UserNotificationRepository userNotifications,
                                               final ProcessedEventRepository processedEvents,
                                               final HtmlSanitizer sanitizer,
                                               final UserNotificationService notificationService) {
        this(userNotifications, processedEvents, sanitizer, notificationService, null);
    }

    /**
     * Creates the publisher with organization membership verification.
     *
     * @param userNotifications per-user notification repository.
     * @param processedEvents processed event repository.
     * @param sanitizer HTML sanitizer for docente-authored text.
     * @param notificationService unread counter and stream publisher.
     * @param recipients organization-scoped recipient resolver.
     */
    @org.springframework.beans.factory.annotation.Autowired
    public ChallengePublishNotificationService(final UserNotificationRepository userNotifications,
                                               final ProcessedEventRepository processedEvents,
                                               final HtmlSanitizer sanitizer,
                                               final UserNotificationService notificationService,
                                               final NotificationRecipientResolver recipients) {
        this.userNotificationRepository = userNotifications;
        this.processedEventRepository = processedEvents;
        this.htmlSanitizer = sanitizer;
        this.userNotificationService = notificationService;
        this.recipientResolver = recipients;
    }

    /**
     * Consumes a {@code CHALLENGE_PUBLISHED} event once and fans it out to every recipient student.
     *
     * @param envelope consumed event.
     * @param acknowledgment Kafka manual ACK. The publish spy passes a no-op acknowledgment.
     */
    @Transactional
    public void process(final EventEnvelope<ChallengePublishedPayload> envelope,
                        final Acknowledgment acknowledgment) {
        if (processedEventRepository.existsById(envelope.eventId())) {
            acknowledgment.acknowledge();
            return;
        }

        ChallengePublishedPayload payload = envelope.payload();
        ChallengeNotificationPreview preview = compose(payload);
        Instant now = Instant.now();
        List<UUID> studentUserIds = recipientResolver != null
                ? recipientResolver.resolveRecipients(envelope, payload.studentUserIds())
                : payload.studentUserIds();
        UserNotification.ChallengePublishContext context = new UserNotification.ChallengePublishContext(
                payload.docenteId(), payload.desafioId(), payload.comisionId());

        UUID organizationId = EventOrganization.require(envelope.organizationId());
        List<UserNotification> notifications = studentUserIds.stream()
                .map(studentUserId -> UserNotification.forChallengePublishScoped(
                        UUID.randomUUID(), new NotificationOwner(studentUserId, organizationId),
                        preview.title(), preview.body(),
                        preview.targetUrl(), now, context))
                .toList();

        userNotificationRepository.saveAll(notifications);
        notifications.forEach(userNotificationService::publishReceived);
        processedEventRepository.save(new ProcessedEvent(envelope.eventId(), now, KafkaConfig.GROUP_ID));
        acknowledgment.acknowledge();
    }

    /**
     * Sanitizes the desafío title so no markup reaches the bell, falling back to a default when
     * it is missing or contains no text once stripped.
     *
     * @param raw desafío title as published by the docente; may be {@code null}.
     * @return sanitized, decoded title, or {@link #DEFAULT_TITLE} when {@code raw} is blank or
     *     markup-only.
     */
    private String sanitizeTitle(final String raw) {
        String sanitized = htmlSanitizer.stripToPlainText(raw);
        if (sanitized == null || sanitized.isBlank()) {
            return DEFAULT_TITLE;
        }
        return sanitized.strip();
    }

    /**
     * Composes the bell copy without persisting it. The custom text is cut at
     * {@link #CUSTOM_TEXT_MAX_LENGTH} before the due date is appended.
     *
     * @param payload challenge publish payload.
     * @return title, body, deep link and how much of the custom text was kept.
     */
    public ChallengeNotificationPreview compose(final ChallengePublishedPayload payload) {
        String title = truncate(sanitizeTitle(payload.title()), TITLE_MAX_LENGTH);
        String customText = cutCustomText(payload.customTeacherMessage());
        String body = composeBody(payload, title, customText);
        return new ChallengeNotificationPreview(
                title,
                body,
                buildTargetUrl(payload.comisionId(), payload.desafioId()),
                customText.length(),
                CUSTOM_TEXT_MAX_LENGTH);
    }

    /**
     * Strips markup and cuts the docente text at {@link #CUSTOM_TEXT_MAX_LENGTH}.
     *
     * @param raw docente-authored text; may be {@code null}.
     * @return plain text that fits the counter, never {@code null}.
     */
    private String cutCustomText(final String raw) {
        String sanitized = htmlSanitizer.stripToPlainText(raw);
        if (sanitized == null || sanitized.isBlank()) {
            return "";
        }
        return truncate(sanitized.strip(), CUSTOM_TEXT_MAX_LENGTH);
    }

    /**
     * Composes the notification body from the already-cut custom text, title and due date.
     *
     * @param payload consumed challenge-publish payload.
     * @param title already-truncated desafío title.
     * @param customText plain docente text, already cut, never {@code null}.
     * @return composed body that fits {@link #BODY_MAX_LENGTH} and is never blank.
     */
    private String composeBody(final ChallengePublishedPayload payload, final String title, final String customText) {
        String formattedDueDate = DUE_DATE_FORMATTER.format(payload.dueDate());
        String body;
        if (customText.isBlank()) {
            body = "Nuevo desafío: " + title + ". Fecha límite: " + formattedDueDate;
        } else {
            body = title + " — " + customText + " (Vence: " + formattedDueDate + ")";
        }
        return truncate(body, BODY_MAX_LENGTH);
    }

    /**
     * Builds the deep link the frontend uses to open the desafío from the bell.
     *
     * @param comisionId comisión the desafío was published to.
     * @param desafioId published desafío identifier.
     * @return deep link path.
     */
    private static String buildTargetUrl(final UUID comisionId, final UUID desafioId) {
        return "/comisiones/" + comisionId + "/desafios/" + desafioId;
    }

    /**
     * Truncates a required string so it fits a column. A missing value still fails here, as it did
     * before the shared limiter existed: challenge-publish composition never stores a null title.
     *
     * @param value string to truncate.
     * @param maxLength maximum allowed length, including the truncation suffix.
     * @return {@code value} when it already fits, otherwise a truncated copy.
     */
    private static String truncate(final String value, final int maxLength) {
        return TextLimiter.truncate(Objects.requireNonNull(value, "value is required"), maxLength);
    }
}
