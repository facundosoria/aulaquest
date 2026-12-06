package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.Basis;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.ClientEvent;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.Match;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.Provenance;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.ToolCall;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Deterministic classification of the edits an agent made. For every write tool call it looks, in this order, at the
 * resolution the extension reported for the proposal (accepted, modified or rejected) and, when there is none, at the
 * editor events that the call explains: an insertion or an edit of the same file inside the time window, whose
 * fingerprint agrees when both sides carry one. Whatever follows the application decides the rest: an undo makes the
 * edit discarded, and outside text that enters the file after the undo is reported as such; a later change by the
 * student makes it applied-then-edited. The same input always gives the same answer.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.CognitiveComplexity", "PMD.TooManyMethods"})
public final class AgentEditAnalyzer {

    /** Edit event type. */
    private static final String FILE_CHANGED = "FILE_CHANGED";

    /** Insertion event type. */
    private static final String INSERTION = "EDITOR_INSERTION";

    /** Paste event type. */
    private static final String PASTE = "EDITOR_PASTE";

    /** Edit of an existing file. */
    private static final String MODIFY = "MODIFY";

    /** Resolution that rejects a proposal. */
    private static final String REJECTED = "REJECTED";

    /** Resolution that accepts a proposal untouched. */
    private static final String ACCEPTED = "ACCEPTED";

    /** Tools whose calls write a file. */
    private static final Set<String> WRITE_TOOLS = Set.of(AiEvidenceTypes.APPLY_PATCH, "create_file");

    private AgentEditAnalyzer() {
    }

    /**
     * Whether a tool writes a file.
     * @param toolName the tool
     * @return true for the tools whose calls the evidence correlates with editor events
     */
    public static boolean isWriteTool(String toolName) {
        return toolName != null && WRITE_TOOLS.contains(toolName);
    }

    /**
     * Classifies the agent edits of an attempt.
     *
     * <p>The calls the editor proposed or resolved are matched first: their resolution says which file change
     * they wrote. Only then are the other calls correlated by content, so a call the editor never proposed (a
     * patch it could not apply) does not take the change a later accepted proposal of the same file wrote.
     *
     * @param toolCalls the tool calls, oldest first
     * @param events the client events, oldest first by batch time and sequence
     * @param properties the matching windows
     * @return the classification of every write tool call, in the order of the calls, and the events that were
     *         the agent's own work
     */
    public static AgentEditAnalysis analyze(List<ToolCall> toolCalls, List<ClientEvent> events,
            AiEvidenceProperties.AgentEdit properties) {
        Set<UUID> consumed = new HashSet<>();
        List<ToolCall> writes = toolCalls.stream().filter(call -> isWriteTool(call.toolName())).toList();
        Map<UUID, Match> byCall = new HashMap<>();
        for (ToolCall call : writes) {
            if (hasEditorEvents(call, events)) {
                byCall.put(call.eventId(), match(call, writes, events, properties, consumed));
            }
        }
        for (ToolCall call : writes) {
            byCall.computeIfAbsent(call.eventId(), id -> match(call, writes, events, properties, consumed));
        }
        List<Match> matches = new ArrayList<>();
        writes.forEach(call -> matches.add(byCall.get(call.eventId())));
        return new AgentEditAnalysis(matches, consumed);
    }

    private static boolean hasEditorEvents(ToolCall call, List<ClientEvent> events) {
        return events.stream().anyMatch(event -> isProposalOf(event, call) || isResolutionOf(event, call));
    }

    private static Match match(ToolCall call, List<ToolCall> writes, List<ClientEvent> events,
            AiEvidenceProperties.AgentEdit properties, Set<UUID> consumed) {
        if (!call.allowed()) {
            return new Match(call, Provenance.DISCARDED, Basis.NONE, null, null, null, false, null);
        }
        String path = normalize(call.path());
        ClientEvent proposed = events.stream().filter(event -> isProposalOf(event, call)).findFirst().orElse(null);
        ClientEvent resolved = events.stream().filter(event -> isResolutionOf(event, call)).findFirst().orElse(null);
        Provenance classification;
        Basis basis;
        ClientEvent anchor = null;
        ClientEvent applied = null;
        if (resolved != null) {
            basis = Basis.RESOLUTION_EVENTS;
            classification = switch (resolved.resolution() == null ? "" : resolved.resolution()) {
                case REJECTED -> Provenance.DISCARDED;
                case ACCEPTED -> Provenance.AGENT_APPLIED;
                default -> Provenance.AGENT_APPLIED_THEN_EDITED;
            };
            if (classification != Provenance.DISCARDED) {
                anchor = resolved;
                applied = firstApplication(events, path, resolved, properties, consumed);
            }
        } else if (proposed != null) {
            basis = Basis.RESOLUTION_EVENTS;
            classification = Provenance.UNKNOWN;
        } else {
            applied = correlate(call, events, path, properties, consumed);
            anchor = applied;
            basis = applied == null ? Basis.NONE : Basis.CONTENT_CORRELATION;
            classification = applied == null ? Provenance.UNKNOWN : Provenance.AGENT_APPLIED;
        }
        if (applied != null) {
            consumed.add(applied.eventId());
            burst(events, path, applied, properties, consumed);
        }
        if (anchor == null) {
            return new Match(call, classification, basis, null, null, null, false, null);
        }
        return afterApplication(new Scope(call, writes, events, path, properties, consumed),
                new Application(classification, basis, anchor, applied));
    }

    /**
     * What the look at the events after an application needs to know about the call.
     *
     * @param call the write tool call
     * @param writes every write tool call of the attempt
     * @param events the client events
     * @param path the normalized file of the call
     * @param properties the matching windows
     * @param consumed the events already explained
     */
    private record Scope(ToolCall call, List<ToolCall> writes, List<ClientEvent> events, String path,
            AiEvidenceProperties.AgentEdit properties, Set<UUID> consumed) {
    }

    /**
     * How an edit was applied.
     *
     * @param first the classification before the later events are read
     * @param basis how the application was established
     * @param anchor the event after which later events count
     * @param applied the editor event that applied the edit, or null
     */
    private record Application(Provenance first, Basis basis, ClientEvent anchor, ClientEvent applied) {
    }

    private static Match afterApplication(Scope scope, Application application) {
        ToolCall call = scope.call();
        List<ToolCall> writes = scope.writes();
        List<ClientEvent> events = scope.events();
        String path = scope.path();
        AiEvidenceProperties.AgentEdit properties = scope.properties();
        Set<UUID> consumed = scope.consumed();
        Provenance first = application.first();
        Basis basis = application.basis();
        ClientEvent anchor = application.anchor();
        ClientEvent applied = application.applied();
        java.time.Instant until = writes.stream().filter(other -> !other.eventId().equals(call.eventId()) && !other.at().isBefore(call.at())
                && path.equals(normalize(other.path())) && other.at().isAfter(call.at()))
                .map(ToolCall::at).findFirst().orElse(java.time.Instant.MAX);
        ClientEvent revert = null;
        ClientEvent pasted = null;
        boolean modified = false;
        for (ClientEvent event : events) {
            if (!after(event, anchor, properties) || !event.at().isBefore(until)
                    || !path.equals(normalize(event.path())) || consumed.contains(event.eventId())) {
                continue;
            }
            if (revert == null && AiEvidenceTypes.AGENT_EDIT_REVERTED.equals(event.type())
                    && sameFingerprint(call, event)) {
                revert = event;
            } else if (revert != null && pasted == null && (PASTE.equals(event.type())
                    || INSERTION.equals(event.type()))) {
                pasted = event;
            } else if (revert == null && FILE_CHANGED.equals(event.type()) && MODIFY.equals(event.op())
                    && event.linesAdded() + event.linesRemoved() > 0) {
                modified = true;
            }
        }
        Provenance result = revert != null ? Provenance.DISCARDED
                : modified && first == Provenance.AGENT_APPLIED ? Provenance.AGENT_APPLIED_THEN_EDITED : first;
        Long insertionSeq = applied != null && INSERTION.equals(applied.type()) ? applied.seq() : null;
        return new Match(call, result, basis, applied == null ? null : applied.eventId(), insertionSeq,
                revert == null ? null : revert.eventId(), pasted != null, pasted == null ? null : pasted.eventId());
    }

    private static boolean after(ClientEvent event, ClientEvent anchor, AiEvidenceProperties.AgentEdit properties) {
        return event.at().isAfter(anchor.at().plus(properties.burst()))
                || event.at().equals(anchor.at().plus(properties.burst()))
                || event.at().isAfter(anchor.at()) && AiEvidenceTypes.AGENT_EDIT_REVERTED.equals(event.type());
    }

    private static boolean isProposalOf(ClientEvent event, ToolCall call) {
        if (!AiEvidenceTypes.AGENT_EDIT_PROPOSED.equals(event.type())) {
            return false;
        }
        return sameId(event.toolCallId(), call.toolCallId()) && sameTurn(event, call)
                || sameTurn(event, call) && event.patchSha256() != null
                && event.patchSha256().equals(call.patchSha256())
                && normalize(event.path()).equals(normalize(call.path()));
    }

    private static boolean isResolutionOf(ClientEvent event, ToolCall call) {
        return AiEvidenceTypes.AGENT_EDIT_RESOLVED.equals(event.type()) && sameId(event.toolCallId(), call.toolCallId())
                && sameTurn(event, call);
    }

    private static boolean sameTurn(ClientEvent event, ToolCall call) {
        return event.turnId() == null || call.turnId() == null || event.turnId().equals(call.turnId());
    }

    private static boolean sameId(String left, String right) {
        return left != null && !left.isBlank() && left.equals(right);
    }

    private static boolean sameFingerprint(ToolCall call, ClientEvent revert) {
        String hash = AiFragmentFingerprints.canonical(revert.hash());
        if (hash.isEmpty() || call.fingerprints().isEmpty()) {
            return true;
        }
        return call.fingerprints().stream().map(AiFragmentFingerprints::canonical).anyMatch(hash::equals);
    }

    private static ClientEvent firstApplication(List<ClientEvent> events, String path, ClientEvent resolved,
            AiEvidenceProperties.AgentEdit properties, Set<UUID> consumed) {
        for (ClientEvent event : events) {
            if (isApplication(event) && path.equals(normalize(event.path())) && !consumed.contains(event.eventId())
                    && within(event, resolved.at().minus(properties.tolerance()), resolved.at().plus(properties.burst()))) {
                return event;
            }
        }
        return null;
    }

    private static ClientEvent correlate(ToolCall call, List<ClientEvent> events, String path,
            AiEvidenceProperties.AgentEdit properties, Set<UUID> consumed) {
        java.time.Instant from = call.at().minus(properties.tolerance());
        java.time.Instant to = call.at().plus(properties.window());
        Set<String> fingerprints = new HashSet<>();
        call.fingerprints().forEach(fingerprint -> fingerprints.add(AiFragmentFingerprints.canonical(fingerprint)));
        ClientEvent fallback = null;
        for (ClientEvent event : events) {
            if (!isApplication(event) || !path.equals(normalize(event.path())) || consumed.contains(event.eventId())
                    || !within(event, from, to)) {
                continue;
            }
            if (INSERTION.equals(event.type())) {
                String hash = AiFragmentFingerprints.canonical(event.hash());
                if (fingerprints.isEmpty() || hash.isEmpty() || fingerprints.contains(hash)) {
                    return event;
                }
            } else if (fallback == null && event.linesAdded() > 0
                    && (call.linesAdded() == 0 || event.linesAdded() <= call.linesAdded())) {
                fallback = event;
            }
        }
        return fallback;
    }

    private static void burst(List<ClientEvent> events, String path, ClientEvent applied,
            AiEvidenceProperties.AgentEdit properties, Set<UUID> consumed) {
        Duration width = properties.burst();
        for (ClientEvent event : events) {
            if (isApplication(event) && path.equals(normalize(event.path())) && !consumed.contains(event.eventId())
                    && within(event, applied.at().minus(width), applied.at().plus(width))) {
                consumed.add(event.eventId());
            }
        }
    }

    private static boolean isApplication(ClientEvent event) {
        return INSERTION.equals(event.type()) || FILE_CHANGED.equals(event.type());
    }

    private static boolean within(ClientEvent event, java.time.Instant from, java.time.Instant to) {
        return !event.at().isBefore(from) && !event.at().isAfter(to);
    }

    /**
     * Brings a path to the form used for comparison.
     * @param path a relative path, or null
     * @return the path with forward slashes, without a leading dot-slash, in lowercase
     */
    public static String normalize(String path) {
        if (path == null) {
            return "";
        }
        String slashed = path.strip().replace('\\', '/');
        while (slashed.startsWith("./")) {
            slashed = slashed.substring(2);
        }
        return slashed.toLowerCase(Locale.ROOT);
    }
}
