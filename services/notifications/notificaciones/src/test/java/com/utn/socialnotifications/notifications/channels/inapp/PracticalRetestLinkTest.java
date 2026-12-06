package com.utn.socialnotifications.notifications.channels.inapp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class PracticalRetestLinkTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static String link(final String json) throws Exception {
        return PracticalRetestLink.of(MAPPER.readTree(json));
    }

    @Test
    void linksToTheRetestReviewOfTheBatch() throws Exception {
        assertEquals("/challenges/practical/retest/c1?batch=0b9f6f3e-1111-4222-8333-444455556666",
                link("{\"challengeId\":\"c1\",\"batchId\":\"0b9f6f3e-1111-4222-8333-444455556666\"}"));
    }

    @Test
    void missingOrUnsafeIdsYieldNoLink() throws Exception {
        assertNull(link("{\"challengeId\":\"c1\"}"));
        assertNull(link("{\"batchId\":\"b1\"}"));
        assertNull(link("{\"challengeId\":\"../admin\",\"batchId\":\"b1\"}"));
        assertNull(link("{\"challengeId\":\"c1\",\"batchId\":\"b1&x=1\"}"));
        assertNull(link("{\"challengeId\":null,\"batchId\":\"b1\"}"));
        assertNull(PracticalRetestLink.of(null));
    }
}
