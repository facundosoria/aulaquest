package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Settings of the AI evidence of the levelled assistance: how an agent edit is recognised, how the usage read counts
 * and the signals about AI use. Every signal is off until a team turns it on, because none has been calibrated.
 *
 * @param agentEdit how an editor insertion is matched with the patch an agent applied
 * @param fragments how the fingerprints of returned code are compared
 * @param usage how the usage read counts interleaving and repeated questions
 * @param signals the signals about AI use
 */
@ConfigurationProperties(prefix = "app.assessment.evidence.ai")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public record AiEvidenceProperties(
        @DefaultValue AgentEdit agentEdit,
        @DefaultValue Fragments fragments,
        @DefaultValue Usage usage,
        @DefaultValue Signals signals) {

    /** Smallest accepted count. */
    private static final int FLOOR = 1;

    /**
     * Matching of agent edits.
     *
     * @param window how long after a tool call the editor may report the edit
     * @param tolerance how much earlier than the tool call the editor may report it, for batch timing
     * @param burst events on the same file this close to the matched edit belong to the same application
     */
    public record AgentEdit(
            @DefaultValue("PT5M") Duration window,
            @DefaultValue("PT5S") Duration tolerance,
            @DefaultValue("PT10S") Duration burst) {

        /** Validates the durations at startup. */
        public AgentEdit {
            requirePositive(window, "app.assessment.evidence.ai.agent-edit.window");
            requirePositive(burst, "app.assessment.evidence.ai.agent-edit.burst");
            if (tolerance == null || tolerance.isNegative()) {
                throw new IllegalArgumentException("app.assessment.evidence.ai.agent-edit.tolerance is invalid");
            }
        }
    }

    /**
     * Comparison against returned code.
     *
     * @param minLines fewest lines a returned fragment needs to explain a paste by fingerprint alone
     */
    public record Fragments(@DefaultValue("3") int minLines) {

        /** Validates the setting at startup. */
        public Fragments {
            requireCount(minLines, "app.assessment.evidence.ai.fragments.min-lines");
        }
    }

    /**
     * Counting of the usage read.
     *
     * @param interleavingWindow how long after a request an edit or a run still counts as its follow-up
     * @param reAskSimilarity word overlap from which a question repeats the previous one
     */
    public record Usage(
            @DefaultValue("PT10M") Duration interleavingWindow,
            @DefaultValue("0.7") double reAskSimilarity) {

        /** Validates the settings at startup. */
        public Usage {
            requirePositive(interleavingWindow, "app.assessment.evidence.ai.usage.interleaving-window");
            if (reAskSimilarity <= 0 || reAskSimilarity > 1) {
                throw new IllegalArgumentException("app.assessment.evidence.ai.usage.re-ask-similarity is invalid");
            }
        }
    }

    /**
     * The signals about AI use.
     *
     * @param delegatedStatement a long question that asks for the solution
     * @param unrecognizedClient a request from a client that is not a known one
     * @param copilotCustomization Copilot configuration files written in the workspace
     * @param revertThenPaste an agent edit undone and replaced by outside text
     * @param lateAgentCompletion an agent edit right before the delivery
     * @param agentTestLoop many runs launched by the agent
     * @param sharedPrompt the same question asked by two students of the course
     */
    public record Signals(
            @DefaultValue DelegatedStatement delegatedStatement,
            @DefaultValue UnrecognizedClient unrecognizedClient,
            @DefaultValue CopilotCustomization copilotCustomization,
            @DefaultValue RevertThenPaste revertThenPaste,
            @DefaultValue LateAgentCompletion lateAgentCompletion,
            @DefaultValue AgentTestLoop agentTestLoop,
            @DefaultValue SharedPrompt sharedPrompt) {
    }

    /**
     * Delegated statement.
     *
     * @param enabled whether the signal is evaluated
     * @param minChars shortest question that can be a pasted statement
     */
    public record DelegatedStatement(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("300") int minChars) {

        /** Validates the setting at startup. */
        public DelegatedStatement {
            requireCount(minChars, "app.assessment.evidence.ai.signals.delegated-statement.min-chars");
        }
    }

    /**
     * Unrecognized client.
     *
     * @param enabled whether the signal is evaluated
     * @param recognizedClients the clients that are expected
     */
    public record UnrecognizedClient(
            @DefaultValue("false") boolean enabled,
            @DefaultValue({"tpi-assistant", "tutor-extension", "tutor"}) List<String> recognizedClients) {

        /** Copies the list so the value stays immutable. */
        public UnrecognizedClient {
            recognizedClients = List.copyOf(recognizedClients);
        }
    }

    /**
     * Copilot customization in the workspace.
     *
     * @param enabled whether the signal is evaluated
     * @param paths files, or folders when they end in a slash, that customize Copilot
     */
    public record CopilotCustomization(
            @DefaultValue("false") boolean enabled,
            @DefaultValue({".github/copilot-instructions.md", ".github/instructions/", ".github/prompts/",
                    ".github/chatmodes/", ".github/agents/", ".vscode/mcp.json", "agents.md", ".copilot/"})
            List<String> paths) {

        /** Copies the list so the value stays immutable. */
        public CopilotCustomization {
            paths = List.copyOf(paths);
        }
    }

    /**
     * Revert then paste.
     *
     * @param enabled whether the signal is evaluated
     */
    public record RevertThenPaste(@DefaultValue("false") boolean enabled) {
    }

    /**
     * Late agent completion.
     *
     * @param enabled whether the signal is evaluated
     * @param window how close to the delivery an agent edit counts as late
     */
    public record LateAgentCompletion(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("PT2M") Duration window) {

        /** Validates the setting at startup. */
        public LateAgentCompletion {
            requirePositive(window, "app.assessment.evidence.ai.signals.late-agent-completion.window");
        }
    }

    /**
     * Agent test loop.
     *
     * @param enabled whether the signal is evaluated
     * @param minRuns fewest runs launched by the agent that make a loop
     */
    public record AgentTestLoop(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("5") int minRuns) {

        /** Validates the setting at startup. */
        public AgentTestLoop {
            requireCount(minRuns, "app.assessment.evidence.ai.signals.agent-test-loop.min-runs");
        }
    }

    /**
     * Shared prompt.
     *
     * @param enabled whether the signal is evaluated
     * @param minChars shortest question compared with the other students
     */
    public record SharedPrompt(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("80") int minChars) {

        /** Validates the setting at startup. */
        public SharedPrompt {
            requireCount(minChars, "app.assessment.evidence.ai.signals.shared-prompt.min-chars");
        }
    }

    private static void requirePositive(Duration value, String property) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(property + " must be positive");
        }
    }

    private static void requireCount(int value, String property) {
        if (value < FLOOR) {
            throw new IllegalArgumentException(property + " must be positive");
        }
    }
}
