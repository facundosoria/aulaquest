package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiCodeFragmentRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.similarity.application.SubmittedSourcePort;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.SourceText;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * How much of the final code of an attempt reads like what the AI answered: the share of the five-token shingles of the
 * submitted files that also appear in the completed answers of the AI, with the same shingling and normalization the
 * paste correlation uses. It is a similarity of text, not a statement about who wrote the code.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class FinalCodeAiSimilarityService {

    /** Scale of the rounded ratio. */
    private static final double SCALE = 100.0;

    /** Read access to the stored evidence. */
    private final AssessmentEventReadRepository events;

    /** The text of the frozen submission, when it can be read. */
    private final ObjectProvider<SubmittedSourcePort> sources;

    /** The organization of the attempt. */
    private final AiCodeFragmentRepository attempts;

    /** JSON codec of the stored payloads. */
    private final JsonMapper json;

    /**
     * Creates the service.
     * @param eventReadRepository read access to the stored evidence
     * @param submittedSources the text of the frozen submission
     * @param fragmentRepository reads the organization of the attempt
     * @param jsonMapper the shared JSON mapper
     */
    public FinalCodeAiSimilarityService(AssessmentEventReadRepository eventReadRepository,
            ObjectProvider<SubmittedSourcePort> submittedSources, AiCodeFragmentRepository fragmentRepository,
            JsonMapper jsonMapper) {
        this.events = eventReadRepository;
        this.sources = submittedSources;
        this.attempts = fragmentRepository;
        this.json = jsonMapper;
    }

    /**
     * Measures the similarity of the final code to the answers of the AI.
     * @param attemptId the attempt
     * @return the share of the final code found in the answers, from 0 to 1, or empty when the attempt has no
     *         readable submission or no answer
     */
    public Optional<Double> similarity(String attemptId) {
        SubmittedSourcePort port = sources.getIfAvailable();
        if (port == null) {
            return Optional.empty();
        }
        Set<String> answers = new HashSet<>();
        for (AssessmentEventReadRepository.AttemptEvent event : events.findAiServerEvents(attemptId)) {
            if (AiEvidenceTypes.AI_RESPONSE.equals(event.type())) {
                JsonNode payload = read(event.payload());
                if (payload != null && PasteAiCorrelationService.isAnswered(payload.path("state").asString(""))) {
                    answers.addAll(TextShingles.shingles(payload.path("message").asString("")));
                }
            }
        }
        if (answers.isEmpty()) {
            return Optional.empty();
        }
        Optional<UUID> organization = attempts.organizationOf(attemptId);
        if (organization.isEmpty()) {
            return Optional.empty();
        }
        return port.read(attemptId, organization.get()).flatMap(read -> ratio(read.files(), answers));
    }

    private Optional<Double> ratio(Iterable<SourceText> files, Set<String> answers) {
        Set<String> finalShingles = new HashSet<>();
        for (SourceText file : files) {
            finalShingles.addAll(TextShingles.shingles(file.content()));
        }
        if (finalShingles.isEmpty()) {
            return Optional.empty();
        }
        long shared = finalShingles.stream().filter(answers::contains).count();
        return Optional.of(Math.round((double) shared / finalShingles.size() * SCALE) / SCALE);
    }

    private JsonNode read(String payload) {
        try {
            return json.readTree(payload);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }
}
