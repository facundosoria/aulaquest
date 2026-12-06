package com.utn.socialnotifications.notifications.channels.inapp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ChallengeResultLinkTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final UUID ATTEMPT = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID CHALLENGE = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

    private static String link(final String json) throws Exception {
        return ChallengeResultLink.of(MAPPER.readTree(json));
    }

    @Test
    @DisplayName("Practical challenges link to the attempt review with the challenge id as query")
    void practical() throws Exception {
        assertEquals("/attempts/" + ATTEMPT + "/review?challengeId=" + CHALLENGE,
                link("{\"id_attempt\":\"" + ATTEMPT + "\",\"challenge_id\":\"" + CHALLENGE
                        + "\",\"content_type\":\"PRACTICAL\"}"));
    }

    @Test
    @DisplayName("Theoretical challenges link to the theoretical review and need no challenge id")
    void theoretical() throws Exception {
        assertEquals("/challenges/theoretical/attempts/" + ATTEMPT + "/review",
                link("{\"id_attempt\":\"" + ATTEMPT + "\",\"content_type\":\"theoretical\"}"));
    }

    @Test
    @DisplayName("Practical without a valid challenge id yields no link")
    void practicalWithoutChallenge() throws Exception {
        assertNull(link("{\"id_attempt\":\"" + ATTEMPT + "\",\"content_type\":\"PRACTICAL\"}"));
        assertNull(link("{\"id_attempt\":\"" + ATTEMPT
                + "\",\"challenge_id\":\"../x\",\"content_type\":\"PRACTICAL\"}"));
    }

    @Test
    @DisplayName("A non-UUID attempt id never reaches the path, so a payload cannot inject a route")
    void rejectsNonUuidAttempt() throws Exception {
        assertNull(link("{\"id_attempt\":\"../../admin\",\"content_type\":\"THEORETICAL\"}"));
    }

    @Test
    @DisplayName("Unknown, blank or missing content type yields no link")
    void unknownContentType() throws Exception {
        assertNull(link("{\"id_attempt\":\"" + ATTEMPT + "\",\"content_type\":\"QUIZ\"}"));
        assertNull(link("{\"id_attempt\":\"" + ATTEMPT + "\",\"content_type\":\"  \"}"));
        assertNull(link("{\"id_attempt\":\"" + ATTEMPT + "\"}"));
        assertNull(link("{\"content_type\":\"THEORETICAL\"}"));
    }

    @Test
    @DisplayName("A null payload yields no link")
    void nullPayload() {
        assertNull(ChallengeResultLink.of(null));
    }
}
