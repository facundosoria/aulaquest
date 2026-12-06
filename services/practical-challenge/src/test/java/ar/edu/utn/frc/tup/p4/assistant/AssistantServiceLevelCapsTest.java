package ar.edu.utn.frc.tup.p4.assistant;

import ar.edu.utn.frc.tup.p4.assistant.application.AiBudget;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantException;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepResult;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore;
import ar.edu.utn.frc.tup.p4.assistant.infrastructure.AssistantProperties;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ASSISTED and AGENT apply their own turn caps (tokens and time) and request size; both end the turn at their own
 * cap (AGENT answers the cap step lowered to ASSISTED first). The steps of a turn are counted but never capped.
 */
class AssistantServiceLevelCapsTest {

    private static final String READ_FILE = "read_file";

    /** Far more steps than any step cap the endpoint used to have (12 shared, 8 ASSISTED, 20 AGENT). */
    private static final int CONTINUATION_STEPS = 30;

    private static AssistantProperties levelled() {
        return AssistantKit.levelled(false, false);
    }

    private static long count(AssistantKit kit, String type) {
        return kit.events.stream().filter(event -> event.type().equals(type)).count();
    }

    @Test
    void assistedStopsAtItsOwnTokenCapWithAReasonAndANewTurnStillWorks() {
        AssistantKit kit = new AssistantKit("ASSISTED", true, levelled());
        UUID turn = UUID.randomUUID();
        kit.llm.result = new AssistantStepResult("step_1", "ok", List.of(), List.of(), "other", "stop", new AssistantStepResult.Usage(700, 300, 0));

        kit.service.complete(kit.principal, UUID.randomUUID(), turn, AssistantKit.body("a"));
        kit.service.complete(kit.principal, UUID.randomUUID(), turn, AssistantKit.body("b"));
        AssistantException capped = AssistantKit.expect(() ->
                kit.service.complete(kit.principal, UUID.randomUUID(), turn, AssistantKit.body("c")));

        assertThat(capped.status()).isEqualTo(403);
        assertThat(capped.slug()).isEqualTo("ai-policy-denied");
        assertThat(capped.reason()).isEqualTo("TURN_CAP");
        assertThat(capped.getMessage()).contains("turn reached its limit").contains("new question");
        assertThat(kit.llm.calls).isEqualTo(2);
        assertThat(kit.first("AI_TURN_FINISHED").payload().get("reason").asString()).isEqualTo("cap");
        assertThat(kit.events.stream().anyMatch(event -> event.type().equals("AI_POLICY_DENIED")
                && "TURN_CAP".equals(event.payload().get("reason").asString()))).isTrue();

        AssistantKit.expect(() -> kit.service.complete(kit.principal, UUID.randomUUID(), turn, AssistantKit.body("d")));
        assertThat(count(kit, "AI_TURN_FINISHED")).isEqualTo(1);
        kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(), AssistantKit.body("e"));
        assertThat(kit.llm.calls).isEqualTo(3);
    }

    @Test
    void assistedStopsAtItsOwnTokenCap() {
        AssistantKit kit = new AssistantKit("ASSISTED", true, levelled());
        UUID turn = UUID.randomUUID();
        kit.llm.result = new AssistantStepResult("step_1", "ok", List.of(), List.of(), "other", "stop", new AssistantStepResult.Usage(1500, 600, 0));

        kit.service.complete(kit.principal, UUID.randomUUID(), turn, AssistantKit.body("a"));
        AssistantException capped = AssistantKit.expect(() ->
                kit.service.complete(kit.principal, UUID.randomUUID(), turn, AssistantKit.body("b")));

        assertThat(capped.reason()).isEqualTo("TURN_CAP");
        assertThat(kit.llm.calls).isEqualTo(1);
    }

    @Test
    void anAgentTurnAtItsTokenCapAnswersTheCapStepLoweredAndThenRejectsEveryOtherStep() {
        // Over the AGENT token cap (5000), started now: only the token cap is reached.
        theAgentTurnEndsAtItsCap(5000, AssistantKit.NOW);
    }

    @Test
    void anAgentTurnAtItsTimeCapAnswersTheCapStepLoweredAndThenRejectsEveryOtherStep() {
        // Started 11 minutes ago, over the AGENT time cap (10 minutes), with almost no tokens.
        theAgentTurnEndsAtItsCap(10, AssistantKit.NOW.minus(Duration.ofMinutes(11)));
    }

    // The step that reaches the AGENT cap is still answered, lowered to ASSISTED, and ends the turn with cap. Every
    // later tool-bearing step of that turn is rejected before the model and before its key is reserved; a replay of
    // the cap step still answers what it stored; a new turn is accepted and counted as one more turn.
    private static void theAgentTurnEndsAtItsCap(long tokens, Instant startedAt) {
        AssistantKit kit = new AssistantKit("AGENT", true, levelled());
        kit.useAttempt(2);
        UUID turn = UUID.randomUUID();
        kit.llm.toolCall(READ_FILE, "{\"filePath\":\"README.md\"}");
        seedTurn(kit, turn, tokens, startedAt);
        UUID capKey = UUID.randomUUID();
        String capBody = AssistantKit.body("cap step", READ_FILE);

        String capAnswer = kit.service.complete(kit.principal, capKey, turn, capBody);
        assertThat(kit.llm.lastCall.assistance()).isEqualTo("ASSISTED");
        assertThat(kit.store.turn(AssistantKit.SESSION, turn).orElseThrow().finishedReason()).isEqualTo("cap");

        for (int step = 0; step < CONTINUATION_STEPS; step++) {
            UUID rejectedKey = UUID.randomUUID();
            String body = AssistantKit.body("step " + step, READ_FILE);
            AssistantException rejected = AssistantKit.expect(() -> kit.service.complete(kit.principal, rejectedKey,
                    turn, body));
            assertThat(rejected.status()).isEqualTo(403);
            assertThat(rejected.slug()).isEqualTo("ai-policy-denied");
            assertThat(rejected.reason()).isEqualTo("TURN_CAP");
            assertThat(rejected.getMessage()).contains("new question");
            assertThat(kit.store.find(AssistantKit.SESSION, rejectedKey)).isEmpty();
        }
        assertThat(kit.llm.calls).isEqualTo(1);

        assertThat(kit.service.complete(kit.principal, capKey, turn, capBody)).isEqualTo(capAnswer);
        assertThat(kit.llm.calls).isEqualTo(1);

        kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(),
                AssistantKit.body("a new question", READ_FILE));
        assertThat(kit.llm.lastCall.assistance()).isEqualTo("AGENT");
        assertThat(kit.llm.calls).isEqualTo(2);
        assertThat(kit.service.budgetAfter(kit.principal)).isEqualTo(new AiBudget(2, 2, 2));

        assertThat(kit.events.stream().filter(event -> event.type().equals("AI_POLICY_DENIED")
                && "TURN_CAP".equals(event.payload().get("reason").asString())).count()).isEqualTo(1);
        assertThat(count(kit, "AI_TURN_FINISHED")).isEqualTo(1);
    }

    @Test
    void manyContinuationStepsOfOneAssistedTurnUnderItsCapsAreNeverRejected() {
        AssistantKit kit = new AssistantKit("ASSISTED", true, AssistantKit.properties(false, false, 524288));
        UUID turn = UUID.randomUUID();

        for (int step = 0; step < CONTINUATION_STEPS; step++) {
            kit.service.complete(kit.principal, UUID.randomUUID(), turn, AssistantKit.body("step " + step));
            assertThat(kit.llm.lastCall.assistance()).isEqualTo("ASSISTED");
        }

        assertThat(kit.llm.calls).isEqualTo(CONTINUATION_STEPS);
        assertThat(kit.store.turn(AssistantKit.SESSION, turn).orElseThrow().steps()).isEqualTo(CONTINUATION_STEPS);
        assertThat(count(kit, "AI_POLICY_DENIED")).isZero();
        assertThat(count(kit, "AI_TURN_FINISHED")).isZero();
    }

    @Test
    void manyContinuationStepsOfOneAgentTurnUnderItsCapsAreNeverLowered() {
        AssistantKit kit = new AssistantKit("AGENT", true, AssistantKit.properties(false, false, 524288));
        UUID turn = UUID.randomUUID();
        kit.llm.toolCall(READ_FILE, "{\"filePath\":\"README.md\"}");

        for (int step = 0; step < CONTINUATION_STEPS; step++) {
            kit.service.complete(kit.principal, UUID.randomUUID(), turn,
                    AssistantKit.body("step " + step, READ_FILE));
            assertThat(kit.llm.lastCall.assistance()).isEqualTo("AGENT");
        }

        assertThat(kit.llm.calls).isEqualTo(CONTINUATION_STEPS);
        assertThat(kit.store.turn(AssistantKit.SESSION, turn).orElseThrow().steps()).isEqualTo(CONTINUATION_STEPS);
        assertThat(count(kit, "AI_POLICY_DENIED")).isZero();
        assertThat(count(kit, "AI_TURN_FINISHED")).isZero();
    }

    @Test
    void theRequestSizeFollowsTheLevel() {
        String big = AssistantKit.body("x".repeat(1000));
        AssistantKit assisted = new AssistantKit("ASSISTED", true, levelled());
        AssistantKit agent = new AssistantKit("AGENT", true, levelled());

        AssistantException tooLarge = AssistantKit.expect(() ->
                assisted.service.complete(assisted.principal, UUID.randomUUID(), UUID.randomUUID(), big));
        agent.service.complete(agent.principal, UUID.randomUUID(), UUID.randomUUID(), big);

        assertThat(tooLarge.status()).isEqualTo(413);
        assertThat(tooLarge.slug()).isEqualTo("ai-request-too-large");
        assertThat(assisted.llm.calls).isZero();
        assertThat(agent.llm.calls).isEqualTo(1);
    }

    @Test
    void withoutOwnCapsTheSharedOnesStillApplyToAssisted() {
        AssistantKit kit = new AssistantKit("ASSISTED", true, AssistantKit.properties(false, false, 524288, 900));
        UUID turn = UUID.randomUUID();

        // One step of the fake model uses 908 tokens, over the shared cap of 900.
        kit.service.complete(kit.principal, UUID.randomUUID(), turn, AssistantKit.body("a"));
        AssistantException capped = AssistantKit.expect(() ->
                kit.service.complete(kit.principal, UUID.randomUUID(), turn, AssistantKit.body("b")));

        assertThat(capped.reason()).isEqualTo("TURN_CAP");
    }

    // A turn that already ran one step with these tokens, started at that moment.
    private static void seedTurn(AssistantKit kit, UUID turn, long tokens, Instant startedAt) {
        kit.store.addToTurn(AssistantKit.SESSION, turn, AssistantKit.ATTEMPT, AssistantKit.ORGANIZATION,
                new AssistantStepStore.StepUsage(tokens, 0, 0, 0), startedAt, startedAt);
    }

    @Test
    void aRetryOfTheRejectedStepGetsTheSame403AndTheEventsAreWrittenOnce() {
        AssistantKit kit = new AssistantKit("ASSISTED", true, levelled());
        UUID turn = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID rejected = UUID.randomUUID();
        kit.service.complete(kit.principal, first, turn, AssistantKit.body("a"));
        // The turn reaches the ASSISTED token cap (2000).
        seedTurn(kit, turn, 2000, AssistantKit.NOW);

        for (int attempt = 0; attempt < 3; attempt++) {
            AssistantException again = AssistantKit.expect(() ->
                    kit.service.complete(kit.principal, rejected, turn, AssistantKit.body("c")));
            assertThat(again.status()).isEqualTo(403);
            assertThat(again.reason()).isEqualTo("TURN_CAP");
        }
        String replay = kit.service.complete(kit.principal, first, turn, AssistantKit.body("a"));

        assertThat(kit.store.find(AssistantKit.SESSION, rejected)).isEmpty();
        assertThat(replay).contains("Use entrySet().");
        assertThat(count(kit, "AI_POLICY_DENIED")).isEqualTo(1);
        assertThat(count(kit, "AI_TURN_FINISHED")).isEqualTo(1);
        assertThat(kit.llm.calls).isEqualTo(1);
    }

    @Test
    void assistedStopsAtItsDurationCap() {
        AssistantKit kit = new AssistantKit("ASSISTED", true, levelled());
        UUID fresh = UUID.randomUUID();
        UUID old = UUID.randomUUID();
        seedTurn(kit, fresh, 10, AssistantKit.NOW.minus(Duration.ofMinutes(4)));
        seedTurn(kit, old, 10, AssistantKit.NOW.minus(Duration.ofMinutes(5)));

        kit.service.complete(kit.principal, UUID.randomUUID(), fresh, AssistantKit.body("a"));
        AssistantException capped = AssistantKit.expect(() ->
                kit.service.complete(kit.principal, UUID.randomUUID(), old, AssistantKit.body("b")));

        assertThat(capped.reason()).isEqualTo("TURN_CAP");
        assertThat(kit.llm.calls).isEqualTo(1);
    }

    @Test
    void agentUsesItsOwnDurationCapLongerThanTheSharedOne() {
        AssistantKit kit = new AssistantKit("AGENT", true, levelled());
        kit.llm.toolCall(READ_FILE, "{\"filePath\":\"README.md\"}");
        UUID sixMinutes = UUID.randomUUID();
        UUID elevenMinutes = UUID.randomUUID();
        seedTurn(kit, sixMinutes, 10, AssistantKit.NOW.minus(Duration.ofMinutes(6)));
        seedTurn(kit, elevenMinutes, 10, AssistantKit.NOW.minus(Duration.ofMinutes(11)));

        kit.service.complete(kit.principal, UUID.randomUUID(), sixMinutes, AssistantKit.body("a", READ_FILE));
        assertThat(kit.llm.lastCall.assistance()).isEqualTo("AGENT");
        kit.service.complete(kit.principal, UUID.randomUUID(), elevenMinutes, AssistantKit.body("b", READ_FILE));
        assertThat(kit.llm.lastCall.assistance()).isEqualTo("ASSISTED");
    }

    @Test
    void agentUsesItsOwnTokenCap() {
        AssistantKit kit = new AssistantKit("AGENT", true, levelled());
        kit.llm.toolCall(READ_FILE, "{\"filePath\":\"README.md\"}");
        UUID below = UUID.randomUUID();
        UUID reached = UUID.randomUUID();
        seedTurn(kit, below, 4999, AssistantKit.NOW);
        seedTurn(kit, reached, 5000, AssistantKit.NOW);

        kit.service.complete(kit.principal, UUID.randomUUID(), below, AssistantKit.body("a", READ_FILE));
        assertThat(kit.llm.lastCall.assistance()).isEqualTo("AGENT");
        kit.service.complete(kit.principal, UUID.randomUUID(), reached, AssistantKit.body("b", READ_FILE));
        assertThat(kit.llm.lastCall.assistance()).isEqualTo("ASSISTED");
    }

    @Test
    void socraticKeepsTheSharedRequestSizeAndHasNoTurnCap() {
        AssistantKit kit = new AssistantKit("SOCRATIC_TUTOR", true, AssistantKit.levelled(true, false));
        UUID turn = UUID.randomUUID();
        for (int step = 0; step < 20; step++) {
            seedTurn(kit, turn, 10_000, AssistantKit.NOW.minus(Duration.ofHours(1)));
        }

        kit.service.complete(kit.principal, UUID.randomUUID(), turn, AssistantKit.body("x".repeat(5000)));

        assertThat(kit.llm.calls).isEqualTo(1);
        assertThat(kit.llm.lastCall.assistance()).isEqualTo("SOCRATIC_TUTOR");
        assertThat(count(kit, "AI_POLICY_DENIED")).isZero();
    }
}
