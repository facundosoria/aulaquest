package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.models.Roadmap;
import com.utn.tpi.roadmap.models.Section;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSource;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Maps an incoming challenge result to the roadmap node it belongs to. The node hint sent
 * by the engine is only trusted when it agrees with the challenge id; otherwise the lookup
 * falls back to the challenge id, which must identify exactly one node.
 */
class ChallengeNodeResolverTest {

    private static final UUID COHORT = UUID.randomUUID();

    private static final UUID CHALLENGE = UUID.randomUUID();

    private final MessageSource messages = echoingMessages();

    private final ChallengeNodeResolver resolver = new ChallengeNodeResolver(messages);

    private static MessageSource echoingMessages() {
        MessageSource source = mock(MessageSource.class);
        when(source.getMessage(anyString(), any(Object[].class), any(Locale.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        return source;
    }

    private static Node node(UUID challengeId) {
        return Node.builder().id(UUID.randomUUID()).challengeId(challengeId).build();
    }

    private static Roadmap roadmapWith(Node... nodes) {
        Section section = Section.builder().id(UUID.randomUUID()).nodes(List.of(nodes)).build();
        return Roadmap.builder().id(UUID.randomUUID()).courseCohortId(COHORT).sections(List.of(section)).build();
    }

    private static ChallengeResult result(UUID nodeIdHint) {
        return new ChallengeResult(COHORT, UUID.randomUUID(), CHALLENGE, 10, false, true, nodeIdHint, null, null);
    }

    @Test
    @DisplayName("a hint that matches the challenge id wins, even if another node shares the challenge")
    void trustsConsistentHint() {
        Node hinted = node(CHALLENGE);
        Node twin = node(CHALLENGE);

        assertSame(hinted, resolver.resolve(roadmapWith(twin, hinted), result(hinted.getId())));
    }

    @Test
    @DisplayName("without a hint the challenge id alone identifies the node")
    void resolvesByChallengeId() {
        Node target = node(CHALLENGE);

        assertSame(target, resolver.resolve(roadmapWith(node(UUID.randomUUID()), target), result(null)));
    }

    @Test
    @DisplayName("a hint pointing to a node of another challenge is ignored in favour of the challenge id")
    void ignoresMismatchedHint() {
        Node wrong = node(UUID.randomUUID());
        Node target = node(CHALLENGE);

        assertSame(target, resolver.resolve(roadmapWith(wrong, target), result(wrong.getId())));
    }

    @Test
    @DisplayName("a hint for a node that does not exist falls back to the challenge id")
    void ignoresUnknownHint() {
        Node target = node(CHALLENGE);

        assertSame(target, resolver.resolve(roadmapWith(target), result(UUID.randomUUID())));
    }

    @Test
    @DisplayName("no node for the challenge is a non-retryable error")
    void missingNode() {
        NonRetryableEventException failure = assertThrows(NonRetryableEventException.class,
                () -> resolver.resolve(roadmapWith(node(UUID.randomUUID())), result(null)));

        assertEquals("error.node.not-found", failure.getMessage());
    }

    @Test
    @DisplayName("two nodes for the same challenge without a usable hint is ambiguous, not a silent pick")
    void ambiguousChallenge() {
        NonRetryableEventException failure = assertThrows(NonRetryableEventException.class,
                () -> resolver.resolve(roadmapWith(node(CHALLENGE), node(CHALLENGE)), result(null)));

        assertEquals("error.node.challenge-ambiguous", failure.getMessage());
    }
}
