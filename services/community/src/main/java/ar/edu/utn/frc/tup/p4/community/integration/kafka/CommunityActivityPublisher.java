package ar.edu.utn.frc.tup.p4.community.integration.kafka;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortModeratorAssignmentEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Records lifecycle notices in the transaction that changes domain state.
 */
@Component
public class CommunityActivityPublisher {

    /** Local context and navigation resolver. */
    private final CommunityNotificationContext context;

    /** Transactional writer, including organization ownership. */
    private final OutboxWriter outbox;

    /**
     * Creates the lifecycle publisher.
     * @param pContext local thread and navigation resolver
     * @param pOutbox transactional event writer
     */
    public CommunityActivityPublisher(final OutboxWriter pOutbox, final CommunityNotificationContext pContext) {
        this.outbox = pOutbox;
        this.context = pContext;
    }

    /**
     * Notifies the author of a real teacher seal transition.
     * @param target validated content and original author
     * @param validated resulting seal
     * @param actor teacher who changed the seal
     */
    public void validationChanged(final CommunityEventTarget target, final boolean validated, final UUID actor) {
        final Map<String, Object> payload = contentPayload(target);
        payload.put("validated", validated);
        payload.put("validation_label", validated ? "Validación docente otorgada" : "Validación docente retirada");
        publish(target.cohortId(), target.authorUserId(), actor, "COMMUNITY_TEACHER_VALIDATION_CHANGED", payload);
    }

    /**
     * Reports only the public outcome, excluding review notes and moderator identity.
     * @param report report that just left PENDING
     * @param actor user who reviewed the report, used only to suppress self notices
     */
    public void reportReviewed(final ContentReportEntity report, final UUID actor) {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("report_id", report.getId());
        payload.put("target_type", report.getTargetType());
        payload.put("target_id", report.getTargetId());
        payload.put("status", report.getStatus());
        payload.put("status_label", "RESOLVED".equals(report.getStatus()) ? "resuelto" : "descartado");
        // The reviewer stays anonymous: the actor only suppresses self notices.
        deliver(report.getCohortId(), report.getReporterUserId(), actor, "COMMUNITY_REPORT_REVIEWED", payload, false);
    }

    /**
     * Notifies a student of a designation change without exposing audit reasons.
     * @param assignment affected designation
     * @param action ASSIGNED, REVOKED or EXPIRATION_CHANGED
     * @param previousExpiresAt expiration before a date change
     * @param actor person who changed the designation
     */
    public void moderatorChanged(final CohortModeratorAssignmentEntity assignment, final String action,
                                 final Instant previousExpiresAt, final UUID actor) {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("assignment_id", assignment.getId());
        payload.put("link", CommunityNotificationContext.cohortLink(assignment.getCohortId()));
        payload.put("action", action);
        payload.put("action_label", switch (action) {
            case "ASSIGNED" -> "Te designaron como moderador";
            case "REVOKED" -> "Revocaron tu designación como moderador";
            case "EXPIRATION_CHANGED" -> "Cambió el vencimiento de tu designación";
            default -> throw new IllegalArgumentException("Unknown designation action");
        });
        payload.put("previous_expires_at", previousExpiresAt);
        payload.put("expires_at", assignment.getExpiresAt());
        publish(assignment.getCohortId(), assignment.getStudentUserId(), actor,
                "COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED", payload);
    }

    /**
     * Combines all fields changed by one edit into one author notice.
     * @param target edited content and original author
     * @param changedFields actual changes, in title/body/tags order
     * @param actor authorized editor
     */
    public void contentEdited(final CommunityEventTarget target, final List<String> changedFields, final UUID actor) {
        if (changedFields.isEmpty()) {
            return;
        }
        final Map<String, Object> payload = contentPayload(target);
        payload.put("changed_fields", changedFields);
        publish(target.cohortId(), target.authorUserId(), actor, "COMMUNITY_CONTENT_EDITED", payload);
    }

    /**
     * Announces a global resolution release to a student who completed the challenge.
     * @param cohortId released cohort
     * @param challengeId released challenge
     * @param recipient completed student
     * @param postId public resolution destination, or null for the community landing
     */
    public void resolutionsReleased(final UUID cohortId, final UUID challengeId,
                                    final UUID recipient, final UUID postId) {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("recipient_user_id", recipient);
        payload.put("cohort_id", cohortId);
        payload.put("challenge_id", challengeId);
        if (postId != null) {
            payload.put("post_id", postId);
        }
        context.enrich(cohortId, payload);
        outbox.append("community.events", recipient.toString(), "COMMUNITY_CHALLENGE_RESOLUTIONS_RELEASED", payload, cohortId);
    }

    private static Map<String, Object> contentPayload(final CommunityEventTarget target) {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("target_type", target.targetType().name());
        payload.put("target_id", target.targetId());
        return payload;
    }

    private void publish(final UUID cohort, final UUID recipient, final UUID actor,
                         final String type, final Map<String, Object> details) {
        deliver(cohort, recipient, actor, type, details, true);
    }

    private void deliver(final UUID cohort, final UUID recipient, final UUID actor,
                         final String type, final Map<String, Object> details, final boolean includeActor) {
        if (recipient == null || recipient.equals(actor)) {
            return;
        }
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("recipient_user_id", recipient);
        payload.put("cohort_id", cohort);
        payload.putAll(details);
        if (includeActor) {
            payload.put("actor_user_id", actor);
        }
        context.enrich(cohort, payload);
        outbox.append("community.events", recipient.toString(), type, payload, cohort);
    }
}
