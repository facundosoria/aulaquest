package com.utn.socialnotifications.notifications.channels.inapp;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.regex.Pattern;

/**
 * Where a {@code PRACTICAL_RETEST_FINISHED} notification takes the professor: the retest review screen of
 * the practical challenge. The webapp adds the organization prefix itself.
 *
 * <p>The ids come from the payload, so they only go into the link when they are plain tokens: a payload
 * cannot inject a route or a query. Anything else leaves the notification without a link.</p>
 */
@SuppressWarnings("PMD.CommentSize")
final class PracticalRetestLink {

    /** Event type whose notification gets the link. */
    static final String EVENT_TYPE = "PRACTICAL_RETEST_FINISHED";

    /** Characters an id may have to be placed in the link. */
    private static final Pattern SAFE_TOKEN = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private PracticalRetestLink() {
    }

    /**
     * Builds the retest review link.
     *
     * @param payload {@code PRACTICAL_RETEST_FINISHED} payload.
     * @return {@code /challenges/practical/retest/{challengeId}?batch={batchId}}, or null when an id is
     *         missing or not a plain token.
     */
    static String of(final JsonNode payload) {
        if (payload == null) {
            return null;
        }
        final String challenge = token(payload, "challengeId");
        final String batch = token(payload, "batchId");
        if (challenge == null || batch == null) {
            return null;
        }
        return "/challenges/practical/retest/" + challenge + "?batch=" + batch;
    }

    private static String token(final JsonNode payload, final String field) {
        final JsonNode value = payload.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        final String text = value.asText().trim();
        return SAFE_TOKEN.matcher(text).matches() ? text : null;
    }
}
