package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.util.Set;

/**
 * Names of the AI evidence events of contract 08 (levelled AI assistance) and the groups the evidence read model needs
 * to treat them alike. The SERVER types are written by the assistant and tutor modules; the CLIENT types are validated
 * by {@link AssessmentClientEventCatalog}. Payload keys keep the camelCase event convention.
 */
@SuppressWarnings({"PMD.CommentSize"})
public final class AiEvidenceTypes {

    /** Server event: a tutor or assistant question (version 2 carries policy, mode and initiator). */
    public static final String AI_REQUEST = "AI_REQUEST";

    /** Server event: the answer of a tutor or assistant step. */
    public static final String AI_RESPONSE = "AI_RESPONSE";

    /** Server event: the policy refused a request, a tool or an argument. */
    public static final String AI_POLICY_DENIED = "AI_POLICY_DENIED";

    /** Client event: the student changed an AI-related setting of the IDE. */
    public static final String IDE_AI_SETTINGS_CHANGED = "IDE_AI_SETTINGS_CHANGED";

    /** Server event: the agent asked for a tool. */
    public static final String AI_TOOL_CALL = "AI_TOOL_CALL";

    /** Server event: an agent turn ended. */
    public static final String AI_TURN_FINISHED = "AI_TURN_FINISHED";

    /** Server event derived by the evidence store: an editor insertion that an agent patch explains. */
    public static final String AGENT_EDIT_APPLIED = "AGENT_EDIT_APPLIED";

    /** Client event: the student undid or removed an agent edit. */
    public static final String AGENT_EDIT_REVERTED = "AGENT_EDIT_REVERTED";

    /** Client event (plan B): the extension showed the student the diff of an agent edit. */
    public static final String AGENT_EDIT_PROPOSED = "AGENT_EDIT_PROPOSED";

    /** Client event (plan B): the student accepted, rejected or modified a proposed agent edit. */
    public static final String AGENT_EDIT_RESOLVED = "AGENT_EDIT_RESOLVED";

    /** The only tool whose calls change a file the evidence correlates with an insertion. */
    public static final String APPLY_PATCH = "apply_patch";

    /** Kind of a tool that reads a file. */
    public static final String KIND_READ = "READ";

    /** Kind of a tool that lists a folder. */
    public static final String KIND_LIST = "LIST";

    /** Kind of a tool that writes a file. */
    public static final String KIND_EDIT = "EDIT";

    /** Kind of a tool that runs a command. */
    public static final String KIND_COMMAND = "COMMAND";

    /** Kind of every other tool. */
    public static final String KIND_OTHER = "OTHER";

    /** Consent version whose text discloses the client events of the AI phases (version 5 does not). */
    public static final int AI_CONSENT_VERSION = 6;

    /** Server types that exist only because of the AI phases and may carry content. */
    public static final Set<String> NEW_SERVER_TYPES = Set.of(AI_POLICY_DENIED, AI_TOOL_CALL, AI_TURN_FINISHED,
            AGENT_EDIT_APPLIED);

    /** Client types that exist only because of the AI phases. */
    public static final Set<String> NEW_CLIENT_TYPES = Set.of(IDE_AI_SETTINGS_CHANGED, AGENT_EDIT_REVERTED,
            AGENT_EDIT_PROPOSED, AGENT_EDIT_RESOLVED);

    /** Every AI evidence type the read model groups under AI, including the two that already existed. */
    public static final Set<String> ALL_AI_TYPES = Set.of(AI_REQUEST, AI_RESPONSE, AI_POLICY_DENIED,
            IDE_AI_SETTINGS_CHANGED, AI_TOOL_CALL, AI_TURN_FINISHED, AGENT_EDIT_APPLIED, AGENT_EDIT_REVERTED,
            AGENT_EDIT_PROPOSED, AGENT_EDIT_RESOLVED);

    private AiEvidenceTypes() {
    }

    /**
     * What a tool does, from its name; the events written before the kind existed are read with it.
     * @param toolName name the model used, may be null
     * @return {@code READ}, {@code LIST}, {@code EDIT}, {@code COMMAND} or {@code OTHER}
     */
    public static String kindOf(String toolName) {
        return switch (toolName == null ? "" : toolName) {
            case "read_file" -> KIND_READ;
            case "list_dir" -> KIND_LIST;
            case "apply_patch", "create_file" -> KIND_EDIT;
            case "run_in_terminal" -> KIND_COMMAND;
            default -> KIND_OTHER;
        };
    }
}
