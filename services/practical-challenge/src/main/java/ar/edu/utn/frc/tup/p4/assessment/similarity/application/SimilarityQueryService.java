package ar.edu.utn.frc.tup.p4.assessment.similarity.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptSimilarityResponse;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.MatchedFragment;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.SimilarityQueryRepository;

import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads the stored similarity of an attempt for the teacher panels. It never computes anything: the comparison runs
 * after the attempt freezes, so a read only returns what the job already stored, and says when the job has not
 * finished.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class SimilarityQueryService {

    /** Status of an attempt whose comparison was never registered. */
    public static final String NOT_REGISTERED = "NOT_REGISTERED";

    /** Reads the stored pairs. */
    private final SimilarityQueryRepository repository;

    /** JSON codec of the stored fragments. */
    private final JsonMapper json;

    /** Attention each score asks for. */
    private final SimilarityReadPolicy levels;

    /**
     * Creates the service.
     * @param queryRepository reads the stored pairs
     * @param jsonMapper the shared JSON mapper
     * @param levelPolicy attention each score asks for
     */
    public SimilarityQueryService(SimilarityQueryRepository queryRepository, JsonMapper jsonMapper,
            SimilarityReadPolicy levelPolicy) {
        this.repository = queryRepository;
        this.json = jsonMapper;
        this.levels = levelPolicy;
    }

    /**
     * Reads the pairs of an attempt.
     * @param attemptId the attempt
     * @return the pairs, highest score first, each written from the side of the attempt read
     */
    public AttemptSimilarityResponse read(String attemptId) {
        String status = repository.findOrganization(attemptId)
                .flatMap(organization -> repository.findJobStatus(attemptId, organization)).orElse(NOT_REGISTERED);
        List<AttemptSimilarityResponse.Pair> pairs = repository.findPairs(attemptId,
                levels.algorithmVersion()).stream()
                .map(pair -> new AttemptSimilarityResponse.Pair(pair.otherAttemptId(), pair.otherStudentId(),
                        pair.score(), levels.levelOf(pair.score()), pair.computedAt(), fragments(pair),
                        pair.otherAttemptOrdinal(), pair.otherSubmittedAt()))
                .toList();
        return new AttemptSimilarityResponse(attemptId, status, levels.algorithmVersion(), pairs);
    }

    private List<MatchedFragment> fragments(SimilarityQueryRepository.StoredPair pair) {
        List<MatchedFragment> fragments = new ArrayList<>();
        JsonNode stored = json.readTree(pair.fragmentsJson());
        for (JsonNode node : stored) {
            MatchedFragment fragment = json.treeToValue(node, MatchedFragment.class);
            fragments.add(pair.requestedIsFirst() ? fragment : fragment.swapped());
        }
        return List.copyOf(fragments);
    }
}
