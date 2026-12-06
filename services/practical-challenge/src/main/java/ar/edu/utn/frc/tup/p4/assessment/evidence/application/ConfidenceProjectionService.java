package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.ConfidenceLabel;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.ConfidenceProjection;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Presents the confidence label of each read item without altering the stored event
 * (CON-500, TML-002). A server-observed fact stays {@code ATTESTED}; a client-declared
 * fact stays {@code CLIENT_REPORTED} unless an implemented rule matches it with related
 * server evidence, and only then it is presented as {@code CORROBORATED} with the server
 * references and a rule-named explanation. The stored row is never rewritten.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ConfidenceProjectionService {

    /** Explanation of a fact the server observed itself. */
    private static final String ATTESTED_EXPLANATION =
            "Observed by the server from its own operation (CON-500).";

    /** Explanation of a fact only the client machine declared. */
    private static final String CLIENT_REPORTED_EXPLANATION =
            "Declared by the client machine; the server did not observe it (CON-500).";

    /** Explanation template of a client fact matched by an implemented rule. */
    private static final String CORROBORATED_EXPLANATION =
            "Declared by the client machine and matched with server evidence by rule %s (CON-500, TML-003).";

    /**
     * Explanation of a run match (TML-003): both paths come from the same client machine, so the
     * fact stays client-reported; the server observed neither the run nor an independent source.
     */
    private static final String RUN_OBSERVED_EXPLANATION =
            "Declared by the client machine; the trusted desktop app repeated the same runId through a second "
            + "path. The server observes that registration, not the execution, and both paths come from the "
            + "same client (CON-500, TML-003).";

    /** Explanation of a stored label this read model does not define. */
    private static final String UNDEFINED_EXPLANATION =
            "Stored label as recorded; no read-time projection applies (CON-500).";

    /** The rule port; its default implementation matches nothing. */
    private final CorroborationPort corroboration;

    /**
     * Creates the projection service.
     * @param corroborationPort read-time rules
     */
    public ConfidenceProjectionService(CorroborationPort corroborationPort) {
        this.corroboration = corroborationPort;
    }

    /**
     * Projects the confidence label of one stored fact.
     * @param fact the stored fact, payload not required
     * @return the label, its explanation and the server references, if any
     */
    public ConfidenceProjection project(CorroborationPort.EvidenceFact fact) {
        CorroborationPort.Corroboration match = null;
        if (ConfidenceLabel.CLIENT_REPORTED.name().equals(fact.confidence())) {
            match = corroboration.corroborate(fact).orElse(null);
        }
        return project(fact, match);
    }

    /**
     * Projects a group of facts with one batch corroboration lookup.
     * @param facts the stored facts
     * @return projections keyed by event id
     */
    public Map<UUID, ConfidenceProjection> projectAll(List<CorroborationPort.EvidenceFact> facts) {
        List<CorroborationPort.EvidenceFact> clientFacts = facts.stream()
                .filter(fact -> ConfidenceLabel.CLIENT_REPORTED.name().equals(fact.confidence()))
                .toList();
        Map<UUID, CorroborationPort.Corroboration> matches = clientFacts.isEmpty()
                ? Map.of() : corroboration.corroborateAll(clientFacts);
        return projectAll(facts, matches);
    }

    /**
     * Projects facts from corroborations already loaded for the attempt.
     * @param facts the stored facts
     * @param matches attempt corroborations keyed by client event id
     * @return projections keyed by event id
     */
    public Map<UUID, ConfidenceProjection> projectAll(List<CorroborationPort.EvidenceFact> facts,
            Map<UUID, CorroborationPort.Corroboration> matches) {
        Map<UUID, ConfidenceProjection> projections = new LinkedHashMap<>();
        for (CorroborationPort.EvidenceFact fact : facts) {
            projections.put(fact.eventId(), project(fact, matches.get(fact.eventId())));
        }
        return Map.copyOf(projections);
    }

    private ConfidenceProjection project(CorroborationPort.EvidenceFact fact,
            CorroborationPort.Corroboration match) {
        if (ConfidenceLabel.ATTESTED.name().equals(fact.confidence())) {
            return projection(ConfidenceLabel.ATTESTED, ATTESTED_EXPLANATION, List.of());
        }
        if (ConfidenceLabel.CLIENT_REPORTED.name().equals(fact.confidence())) {
            if (match != null && !match.referenceEventIds().isEmpty()) {
                if (RunObservationCorrelationService.RULE.equals(match.rule())) {
                    return projection(ConfidenceLabel.CLIENT_REPORTED, RUN_OBSERVED_EXPLANATION, List.of());
                }
                return projection(ConfidenceLabel.CORROBORATED, explanationOf(match), match.referenceEventIds());
            }
            return projection(ConfidenceLabel.CLIENT_REPORTED, CLIENT_REPORTED_EXPLANATION, List.of());
        }
        return new ConfidenceProjection(fact.confidence(), UNDEFINED_EXPLANATION, List.of());
    }

    private String explanationOf(CorroborationPort.Corroboration match) {
        return CORROBORATED_EXPLANATION.formatted(match.rule());
    }

    /**
     * Counts the projected label of every fact, the three labels always present.
     * @param facts the stored facts of the attempt
     * @return the count per projected label
     */
    public Map<String, Integer> countsByLabel(List<CorroborationPort.EvidenceFact> facts) {
        List<CorroborationPort.EvidenceFact> clientFacts = facts.stream()
                .filter(fact -> ConfidenceLabel.CLIENT_REPORTED.name().equals(fact.confidence()))
                .toList();
        Map<UUID, CorroborationPort.Corroboration> matches = clientFacts.isEmpty()
                ? Map.of() : corroboration.corroborateAll(clientFacts);
        return countsByLabel(facts, matches);
    }

    /**
     * Counts projected labels from corroborations already loaded for the attempt.
     * @param facts all stored facts of the attempt
     * @param matches attempt corroborations keyed by client event id
     * @return the count per projected label
     */
    public Map<String, Integer> countsByLabel(List<CorroborationPort.EvidenceFact> facts,
            Map<UUID, CorroborationPort.Corroboration> matches) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ConfidenceLabel label : ConfidenceLabel.values()) {
            counts.put(label.name(), 0);
        }
        for (ConfidenceProjection projected : projectAll(facts, matches).values()) {
            counts.merge(projected.label(), 1, Integer::sum);
        }
        return Map.copyOf(counts);
    }

    private ConfidenceProjection projection(ConfidenceLabel label, String explanation, List<UUID> references) {
        return new ConfidenceProjection(label.name(), explanation, references);
    }
}
