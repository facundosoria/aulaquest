package ar.edu.utn.frc.tup.p4.assistant.infrastructure;

import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantLlmClient;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepResult;
import ar.edu.utn.frc.tup.p4.assistant.domain.CodeFragment;
import ar.edu.utn.frc.tup.p4.assistant.domain.ToolCall;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Stand-in of the LLM service for the {@code dev} profile and local runs ({@code app.tutor.client=fake}): a fixed
 * answer for every step and, when the declared tools include {@code read_file}, a fixed tool call, so the whole
 * route, including the stream, can be exercised without the real service.
 */
@Component
@ConditionalOnProperty(prefix = "app.tutor", name = "client", havingValue = "fake", matchIfMissing = true)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.CommentSize"})
public final class FakeAssistantLlmClient implements AssistantLlmClient {

    /** Characters of the key that name the step. */
    private static final int STEP_SUFFIX = 8;

    /** Fixed prompt tokens. */
    private static final int PROMPT_TOKENS = 10;

    /** Fixed completion tokens. */
    private static final int COMPLETION_TOKENS = 5;

    /** Fixed answer text. */
    static final String ANSWER = "This is a fixed answer of the development stand-in.";

    @Override
    public AssistantStepResult step(StepCall call) {
        boolean tool = call.tools().stream().anyMatch(declared -> "read_file".equals(declared.name()));
        List<ToolCall> calls = tool
                ? List.of(new ToolCall("call_1", "read_file", "{\"filePath\":\"README.md\"}")) : List.of();
        return new AssistantStepResult("step_" + call.idempotencyKey().toString().substring(0, STEP_SUFFIX), ANSWER,
                List.of(new CodeFragment("java", 1, "sha256:fake", "sha256:fake-normalized")), calls, "other",
                tool ? "tool_calls" : "stop", new AssistantStepResult.Usage(PROMPT_TOKENS, COMPLETION_TOKENS, 1));
    }

    @Override
    public void stream(StepCall call, Consumer<StreamEvent> events) {
        AssistantStepResult result = step(call);
        var factory = JsonNodeFactory.instance;
        events.accept(new StreamEvent("text_delta", factory.objectNode().put("step_id", result.stepId())
                .put("text", result.content())));
        for (ToolCall tool : result.toolCalls()) {
            var data = factory.objectNode().put("step_id", result.stepId());
            data.putObject("tool_call").put("id", tool.id()).put("name", tool.name())
                    .put("arguments", tool.arguments());
            events.accept(new StreamEvent("tool_call", data));
        }
        events.accept(new StreamEvent("usage", factory.objectNode().put("step_id", result.stepId())
                .put("prompt_tokens", result.promptTokens()).put("completion_tokens", result.completionTokens())));
        events.accept(new StreamEvent("end", factory.objectNode().put("step_id", result.stepId())
                .put("finish_reason", result.finishReason())));
    }

    @Override
    public void cancel(UUID organizationId, String stepId) {
        // Nothing runs remotely.
    }
}
