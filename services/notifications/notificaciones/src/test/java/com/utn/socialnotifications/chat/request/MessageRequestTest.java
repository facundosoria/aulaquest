package com.utn.socialnotifications.chat.request;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MessageRequestTest {

    private static final Instant AT = Instant.parse("2026-10-22T10:00:00Z");
    private static final Duration WEEK = Duration.ofDays(7);
    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();

    private MessageRequest pending() {
        return new MessageRequest(UUID.randomUUID(), UUID.randomUUID(), ana, bruno, MessageRequestFolder.INBOX, AT);
    }

    @Test
    void onlyTheRequesterWritesTheFirstMessageAndOnlyOnce() {
        final MessageRequest request = pending();

        assertTrue(request.awaitsFirstMessageFrom(ana));
        assertFalse(request.awaitsFirstMessageFrom(bruno));

        request.attachFirstMessage(UUID.randomUUID());

        assertFalse(request.awaitsFirstMessageFrom(ana));
    }

    @Test
    void aDeclinedRequestCoolsDownAfterTheConfiguredTime() {
        final MessageRequest request = pending();
        request.decline(AT.plusSeconds(60));

        assertFalse(request.cooledDown(AT.plus(WEEK), WEEK));
        assertTrue(request.cooledDown(AT.plusSeconds(60).plus(WEEK), WEEK));
    }

    @Test
    void onlyADeclinedRequestCoolsDown() {
        assertFalse(pending().cooledDown(AT.plus(Duration.ofDays(365)), WEEK));
    }

    @Test
    void renewingStartsAFreshPendingRequest() {
        final MessageRequest request = pending();
        request.attachFirstMessage(UUID.randomUUID());
        request.decline(AT.plusSeconds(60));

        request.renew(MessageRequestFolder.SPAM, AT.plus(WEEK));

        assertEquals(MessageRequestStatus.PENDING, request.getStatus());
        assertEquals(MessageRequestFolder.SPAM, request.getFolder());
        assertNull(request.getFirstMessageId());
        assertNull(request.getDecidedAt());
        assertTrue(request.awaitsFirstMessageFrom(ana));
    }

    @Test
    void theOutcomeShowsADeclinedRequestAsDeclined() {
        final MessageRequest request = pending();
        request.decline(AT.plusSeconds(1));

        assertEquals(MessageRequestStatus.DECLINED, MessageRequestOutcome.of(request, null).status());
    }
}
