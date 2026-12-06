package com.utn.socialnotifications.notifications.service;

import com.utn.socialnotifications.chat.directory.DirectoryBatchEntry;
import com.utn.socialnotifications.chat.directory.UserDirectoryService;
import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.shared.dto.ChallengeCompletedPayload;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Resolves the recipients of a bus event from its {@link RecipientPolicy}.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public class NotificationRecipientResolver {

    /** Logger for events that name a recipient outside their organization. */
    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationRecipientResolver.class);

    /** Maximum number of identities accepted by the Users batch directory endpoint. */
    private static final int DIRECTORY_BATCH_SIZE = 200;

    /** Payload field carrying the student identifier on every event except a completed challenge. */
    private static final String STUDENT_PAYLOAD_FIELD = "student_id";

    /** Student field of {@code CHALLENGE_COMPLETED} on the Motor v8 wire. */
    private static final String CHALLENGE_COMPLETED_USER_FIELD = "id_user";

    /** Event whose student is {@code id_user}, not {@code student_id}. */
    private static final String CHALLENGE_COMPLETED = "CHALLENGE_COMPLETED";

    /** Payload field carrying the docente identifier. */
    private static final String DOCENTE_PAYLOAD_FIELD = "docente_id";

    /** Camel-case docente field of the Practical events ({@code PRACTICAL_RETEST_FINISHED}). */
    private static final String DOCENTE_CAMEL_PAYLOAD_FIELD = "docenteId";

    /** Payload field carrying an explicit recipient, student or docente (community events). */
    private static final String RECIPIENT_USER_PAYLOAD_FIELD = "recipient_user_id";

    /** Users directory, scoped to the event organization. Mandatory: the check never runs open. */
    private final UserDirectoryService userDirectoryService;

    /**
     * Creates the resolver with the Users directory used to prove each event recipient belongs to its organization.
     * Without the directory the service does not start: validating recipients is not optional.
     *
     * @param userDirectory organization-scoped Users directory.
     */
    @Autowired
    public NotificationRecipientResolver(final UserDirectoryService userDirectory) {
        this.userDirectoryService = Objects.requireNonNull(userDirectory, "userDirectoryService is required");
    }

    /**
     * Resolves every recipient of an event.
     *
     * @param envelope parsed event envelope.
     * @return distinct recipients; empty when none resolve.
     */
    public List<UUID> resolve(final EventEnvelope<?> envelope) {
        RecipientPolicy policy = RecipientPolicy.forEventType(envelope.eventType());
        Set<UUID> recipients = new LinkedHashSet<>();
        if (policy.notifiesStudent()) {
            addIfPresent(recipients, extractUuid(envelope.payload(), studentField(envelope.eventType())));
        }
        if (policy.notifiesDocente()) {
            UUID docente = extractUuid(envelope.payload(), DOCENTE_PAYLOAD_FIELD);
            addIfPresent(recipients, docente != null
                    ? docente : extractUuid(envelope.payload(), DOCENTE_CAMEL_PAYLOAD_FIELD));
        }
        if (policy.notifiesRecipientUser()) {
            addIfPresent(recipients, extractUuid(envelope.payload(), RECIPIENT_USER_PAYLOAD_FIELD));
        }
        if (policy.notifiesAdmins()) {
            addIfPresent(recipients, extractUuid(envelope.payload(), "admin_id"));
        }
        return verifyOrganizationMembership(envelope, recipients);
    }

    /**
     * Resolves the effective organization for a notification created from the event.
     *
     * @param envelope source event.
     * @return the organization of the event.
     * @throws com.utn.socialnotifications.common.security.MissingEventOrganizationException when the event
     *     names none; the event goes straight to the dead-letter topic.
     */
    public UUID resolveOrganization(final EventEnvelope<?> envelope) {
        return EventOrganization.require(envelope.organizationId());
    }

    /**
     * Verifies a caller-supplied recipient list against the event's organization.
     *
     * @param envelope source event.
     * @param recipients event recipients.
     * @return only recipients Users confirms belong to the event organization.
     */
    public List<UUID> resolveRecipients(final EventEnvelope<?> envelope, final Collection<UUID> recipients) {
        Set<UUID> distinct = new LinkedHashSet<>(recipients);
        distinct.remove(null);
        return verifyOrganizationMembership(envelope, distinct);
    }

    private List<UUID> verifyOrganizationMembership(final EventEnvelope<?> envelope,
                                                    final Set<UUID> recipients) {
        UUID organizationId = EventOrganization.require(envelope.organizationId());
        if (recipients.isEmpty()) {
            return List.of();
        }
        List<UUID> candidates = List.copyOf(recipients);
        Set<UUID> verified = new LinkedHashSet<>();
        for (int offset = 0; offset < candidates.size(); offset += DIRECTORY_BATCH_SIZE) {
            List<UUID> batch = candidates.subList(offset, Math.min(offset + DIRECTORY_BATCH_SIZE, candidates.size()));
            List<DirectoryBatchEntry> entries = userDirectoryService.byIds(batch, organizationId);
            entries.stream()
                    .filter(DirectoryBatchEntry::found)
                    .map(DirectoryBatchEntry::userId)
                    .filter(batch::contains)
                    .forEach(verified::add);
        }
        candidates.stream().filter(candidate -> !verified.contains(candidate)).forEach(candidate ->
                LOGGER.warn("Discarding cross-organization notification eventId={} eventType={} organizationId={} "
                                + "recipientId={}",
                        envelope.eventId(), envelope.eventType(), organizationId, candidate));
        return recipients.stream().filter(verified::contains).toList();
    }

    private static String studentField(final String eventType) {
        if (CHALLENGE_COMPLETED.equals(eventType)) {
            return CHALLENGE_COMPLETED_USER_FIELD;
        }
        return STUDENT_PAYLOAD_FIELD;
    }

    private static void addIfPresent(final Set<UUID> recipients, final UUID recipientId) {
        if (recipientId != null) {
            recipients.add(recipientId);
        }
    }

    /**
     * Reads a UUID field from an event payload.
     *
     * @param payload deserialized event payload.
     * @param field payload field name.
     * @return the identifier, or null when it is missing or invalid.
     */
    private static UUID extractUuid(final Object payload, final String field) {
        if (payload instanceof ChallengeCompletedPayload challengePayload) {
            if (CHALLENGE_COMPLETED_USER_FIELD.equals(field)) {
                return parseUuid(challengePayload.idUser());
            }
            return null;
        }
        if (!(payload instanceof Map<?, ?> payloadMap)) {
            return null;
        }
        Object value = payloadMap.get(field);
        if (value == null) {
            return null;
        }
        return parseUuid(value.toString());
    }

    private static UUID parseUuid(final String value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
