package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AuthorizationChainTest {

    private static final UUID SENDER = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    private final SendContext context = new SendContext(SENDER, new ConversationResponse(
            UUID.randomUUID(), RoomKind.GROUP, UUID.randomUUID(), RoomAccess.OPEN, true, null, List.of(SENDER)));

    @Test
    void anEmptyChainDeniesEverything() {
        SendDeniedException denied = assertThrows(SendDeniedException.class,
                () -> new AuthorizationChain(List.of()).require(context));

        assertEquals(DenialReason.NO_RULES, denied.reason());
    }

    @Test
    void everyRuleMustPass() {
        AuthorizationChain chain = new AuthorizationChain(List.of(ctx -> Optional.empty(), ctx -> Optional.empty()));

        assertDoesNotThrow(() -> chain.require(context));
    }

    @Test
    void theFirstRefusalWinsAndLaterRulesDoNotRun() {
        List<String> calls = new ArrayList<>();
        AuthorizationChain chain = new AuthorizationChain(List.of(
                ctx -> {
                    calls.add("first");
                    return Optional.of(DenialReason.NOT_A_MEMBER);
                },
                ctx -> {
                    calls.add("second");
                    return Optional.empty();
                }));

        SendDeniedException denied = assertThrows(SendDeniedException.class, () -> chain.require(context));

        assertEquals(DenialReason.NOT_A_MEMBER, denied.reason());
        assertEquals(List.of("first"), calls);
    }
}
