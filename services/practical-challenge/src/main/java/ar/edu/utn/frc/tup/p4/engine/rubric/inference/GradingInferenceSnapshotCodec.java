package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.UUID;

/** Internal storage codec; these JSON members are not an HTTP contract or student-facing projection. */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "PMD.PreserveStackTrace"})
public final class GradingInferenceSnapshotCodec {

    /** Closed storage schema, with duplicate and trailing JSON rejection before record conversion. */
    private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
            DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    /**
     * Encodes complete input without relying on Lombok source-file deserialization.
     * @param request validated immutable input
     * @return private storage JSON
     */
    public String encode(GradingInferenceRequest request) {
        var source = request.submission();
        var submission = new StoredSubmission(source.attemptId(), source.challengeId(), source.courseCohortId(), source.submittedSha(),
                source.language(), source.statement(), source.files().stream()
                .map(file -> new StoredFile(file.getPath(), file.getContent())).toList());
        return JSON.writeValueAsString(new StoredInput(1, request.inferenceId(), request.selection(), submission,
                request.execution(), request.refactoringEvidence(), request.feedbackLanguage()));
    }

    /**
     * Restores and validates immutable domain objects; storage corruption never becomes a different request.
     * @param snapshot original private storage JSON
     * @return original input
     */
    public GradingInferenceRequest decode(String snapshot) {
        try {
            var input = JSON.treeToValue(JSON.readTree(snapshot), StoredInput.class);
            if (input == null || input.formatVersion() != 1 || input.submission() == null) {
                throw new IllegalArgumentException();
            }
            var source = input.submission();
            var submission = new GradingInferenceRequest.Submission(source.attemptId(), source.challengeId(), source.courseCohortId(),
                    source.submittedSha(), source.language(), source.statement(), source.files().stream()
                    .map(file -> SourceFile.builder().path(file.path()).content(file.content()).build()).toList());
            return new GradingInferenceRequest(input.inferenceId(), input.selection(), submission, input.execution(),
                    input.refactoringEvidence(), input.feedbackLanguage());
        } catch (RuntimeException invalidSnapshot) {
            throw new IllegalStateException("The retained grading inference input is invalid");
        }
    }

    /**
     * Retains validated but still private model output.
     * @param completed correlated output
     * @return private storage JSON
     */
    public String encodeOutcome(GradingInferencePort.Completed completed) {
        return JSON.writeValueAsString(completed);
    }

    /**
     * Restores a retained outcome without exposing parser causes containing model text.
     * @param snapshot private output JSON
     * @return retained output
     */
    public GradingInferencePort.Completed decodeOutcome(String snapshot) {
        try {
            var tree = JSON.readTree(snapshot);
            if (tree instanceof ObjectNode object && !object.has("comments") && !object.has("discardedCommentCount")) {
                // Explicit score-only historical storage adapter, never applied to model-output JSON.
                object.putArray("comments");
                object.put("discardedCommentCount", 0);
            }
            if (tree == null || !tree.path("comments").isArray() || !tree.path("discardedCommentCount").isIntegralNumber()) {
                throw new IllegalArgumentException();
            }
            var result = JSON.treeToValue(tree, GradingInferencePort.Completed.class);
            if (result == null) {
                throw new IllegalArgumentException();
            }
            return result;
        } catch (RuntimeException invalidSnapshot) {
            throw new IllegalStateException("The retained grading inference outcome is invalid");
        }
    }

    private record StoredInput(int formatVersion, UUID inferenceId, RepositoryGradingSelection selection,
                               StoredSubmission submission, GradingInferenceRequest.ExecutionEvidence execution,
                               String refactoringEvidence, String feedbackLanguage) {
    }

    private record StoredSubmission(String attemptId, String challengeId, String courseCohortId, String submittedSha,
                                    ProgrammingLanguage language, String statement, List<StoredFile> files) {
    }

    private record StoredFile(String path, String content) {
    }
}
