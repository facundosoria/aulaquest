package com.utn.socialnotifications.notifications.channels.inapp;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Locale;
import java.util.UUID;

/**
 * Where a {@code CHALLENGE_COMPLETED} notification takes the student: the review of the attempt that
 * just finished, on the same routes the webapp opens from "Mis intentos → Revisar". The webapp adds the
 * organization prefix itself.
 *
 * <p>Motor's v8 payload carries {@code id_attempt}, {@code challenge_id} and {@code content_type}. The ids
 * go into the path only when they are UUIDs, so a payload cannot inject a route. Anything else leaves
 * the notification without a link, as before.</p>
 */
@SuppressWarnings("PMD.CommentSize")
final class ChallengeResultLink {

    /** Event type whose notification gets the link. */
    static final String EVENT_TYPE = "CHALLENGE_COMPLETED";

    /** Content type of a practical challenge. */
    private static final String PRACTICAL = "PRACTICAL";

    /** Content type of a theoretical challenge. */
    private static final String THEORETICAL = "THEORETICAL";

    private ChallengeResultLink() {
    }

    /**
     * Builds the review link of the attempt the payload describes.
     *
     * @param payload {@code CHALLENGE_COMPLETED} payload.
     * @return {@code /attempts/{id}/review?challengeId={challenge}} for a practical challenge,
     *         {@code /challenges/theoretical/attempts/{id}/review} for a theoretical one, or null when
     *         the payload does not say which attempt or kind of challenge it was.
     */
    static String of(final JsonNode payload) {
        if (payload == null) {
            return null;
        }
        final UUID attempt = uuid(payload, "id_attempt");
        final String type = text(payload, "content_type");
        if (attempt == null || type == null) {
            return null;
        }
        return switch (type.toUpperCase(Locale.ROOT)) {
            case PRACTICAL -> practicalReview(attempt, uuid(payload, "challenge_id"));
            case THEORETICAL -> "/challenges/theoretical/attempts/" + attempt + "/review";
            default -> null;
        };
    }

    private static String practicalReview(final UUID attempt, final UUID challenge) {
        if (challenge == null) {
            return null;
        }
        return "/attempts/" + attempt + "/review?challengeId=" + challenge;
    }

    private static String text(final JsonNode payload, final String field) {
        final JsonNode value = payload.get(field);
        if (value == null || value.isNull() || value.asText().isBlank()) {
            return null;
        }
        return value.asText().trim();
    }

    private static UUID uuid(final JsonNode payload, final String field) {
        final String value = text(payload, field);
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
