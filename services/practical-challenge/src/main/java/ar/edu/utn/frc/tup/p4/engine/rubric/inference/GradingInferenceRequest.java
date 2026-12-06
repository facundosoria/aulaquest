package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/**
 * Immutable internal inference input, not an HTTP contract or permission to invoke a model.
 * Retain this complete input and identity before dispatch; transport retries must not reconstruct it.
 * @param inferenceId caller-allocated identity retained across transport retries
 * @param selection original LLM evaluator and immutable rubric
 * @param submission exact delivered content, separate from trusted instructions
 * @param execution aggregate execution facts without protected test text
 * @param refactoringEvidence deterministic refactoring evidence, null for other modalities
 * @param feedbackLanguage normalized human feedback language ({@code es|en|pt}) for v5+, null for legacy/v1-v4
 */
@SuppressWarnings("PMD.CommentSize")
public record GradingInferenceRequest(UUID inferenceId, RepositoryGradingSelection selection,
                                     Submission submission, ExecutionEvidence execution,
                                     String refactoringEvidence, String feedbackLanguage) {

    /**
     * Builds an inference for a challenge that carries no refactoring evidence or explicit feedback language.
     * @param requestId caller-allocated identity
     * @param gradingSelection pinned evaluator selection
     * @param content frozen content
     * @param facts trusted aggregate facts
     */
    public GradingInferenceRequest(UUID requestId, RepositoryGradingSelection gradingSelection,
                                   Submission content, ExecutionEvidence facts) {
        this(requestId, gradingSelection, content, facts, null, null);
    }

    /**
     * Builds an inference with optional refactoring evidence and no explicit feedback language.
     * @param requestId caller-allocated identity
     * @param gradingSelection pinned evaluator selection
     * @param content frozen content
     * @param facts trusted aggregate facts
     * @param refactoring deterministic refactoring evidence, or null
     */
    public GradingInferenceRequest(UUID requestId, RepositoryGradingSelection gradingSelection,
                                   Submission content, ExecutionEvidence facts, String refactoring) {
        this(requestId, gradingSelection, content, facts, refactoring, null);
    }

    /**
     * Checks complete identity binding without pretending that domain values authenticate their producer.
     * @param inferenceId retained request identity
     * @param selection pinned evaluator selection
     * @param submission frozen content
     * @param execution trusted aggregate facts
     */
    public GradingInferenceRequest {
        if (inferenceId == null || selection == null || submission == null || execution == null
                || selection.mode() != RepositoryGradingSelection.Mode.LLM) {
            throw new IllegalArgumentException("An inference requires an identity, LLM selection, submission and execution evidence");
        }
        if (!selection.attemptId().equals(submission.attemptId()) || !selection.challengeId().equals(submission.challengeId())) {
            throw new IllegalArgumentException("Inference content must belong to the selected attempt and challenge");
        }
        if (refactoringEvidence != null && refactoringEvidence.isBlank()) {
            throw new IllegalArgumentException("Refactoring evidence must be present when supplied");
        }
    }

    /**
     * Hashes all retained input using a versioned internal encoding, not a hypothetical remote HTTP body.
     * This detects content changes; it does not enforce uniqueness or authenticate model responses.
     * @return lowercase SHA-256 fingerprint
     */
    public String payloadHash() {
        return GradingInferenceFingerprint.of(this);
    }

    @Override
    public String toString() {
        return "GradingInferenceRequest[inferenceId=" + inferenceId + ", payloadHash=" + payloadHash() + "]";
    }

    /**
     * Source content fetched at the frozen commit, never from a mutable branch or workspace head.
     * The loader remains responsible for provenance, allowed files and secret exclusion.
     * @param attemptId original attempt
     * @param challengeId owning challenge
     * @param courseCohortId retained course context for controlled inference
     * @param submittedSha exact lowercase Git SHA-1 used by this repository
     * @param language pinned submission language
     * @param statement retained requirements, not current editable challenge text; empty when the
     *                  challenge has no statement, never null
     * @param files allowed delivered text files, copied and sorted by path without changing contents
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public record Submission(String attemptId, String challengeId, String courseCohortId, String submittedSha,
                             ProgrammingLanguage language, String statement, List<SourceFile> files) {

        /**
         * Rejects incomplete snapshots and ambiguous file identities.
         *
         * <p>The statement is optional: a statement-less challenge freezes an empty text, so an empty
         * or whitespace-only value is accepted verbatim. A null statement is still rejected because it
         * means the frozen snapshot was never loaded, not that the challenge had no statement.
         * @param attemptId attempt identity
         * @param challengeId challenge identity
         * @param courseCohortId course identity
         * @param submittedSha frozen commit
         * @param language retained language
         * @param statement retained requirements, empty for a statement-less challenge
         * @param files allowed source snapshot
         */
        public Submission {
            requireText(attemptId);
            requireText(challengeId);
            requireText(courseCohortId);
            if (statement == null) {
                throw new IllegalArgumentException("The retained requirements must be present, even when empty");
            }
            if (submittedSha == null || !submittedSha.matches("[a-f0-9]{40}") || language == null || files == null || files.isEmpty()) {
                throw new IllegalArgumentException("A frozen commit, language and source files are required");
            }
            var paths = new HashSet<String>();
            for (SourceFile file : files) {
                if (file == null || file.getContent() == null) {
                    throw new IllegalArgumentException("Source files and their contents must be present");
                }
                requirePath(file.getPath());
                if (!paths.add(file.getPath())) {
                    throw new IllegalArgumentException("Source paths must be unique");
                }
            }
            files = files.stream().sorted(Comparator.comparing(SourceFile::getPath)).toList();
        }

        @Override
        public String toString() {
            return "Submission[submittedSha=" + submittedSha + ", fileCount=" + files.size() + "]";
        }
    }

    /**
     * Aggregate facts only. The adapter's total and case outcomes stay distinct: an aborted run may carry
     * a synthetic timeout outcome with a zero test total. These counters do not claim how many tests were requested.
     * @param sandboxExecutionId exact sandbox run associated by the execution ledger
     * @param testsTotal test total supplied by the trusted sandbox adapter
     * @param caseOutcomesReported number of reported case outcomes, possibly including synthetic outcomes
     * @param caseOutcomesPassed reported passing outcomes
     * @param caseOutcomesTimedOut reported timeout outcomes
     */
    public record ExecutionEvidence(String sandboxExecutionId, int testsTotal, int caseOutcomesReported,
                                    int caseOutcomesPassed, int caseOutcomesTimedOut) {

        /**
         * Rejects contradictory counts without turning infrastructure anomalies into student zeros.
         * @param sandboxExecutionId exact execution identity
         * @param testsTotal adapter test total
         * @param caseOutcomesReported reported case outcomes
         * @param caseOutcomesPassed passed outcomes
         * @param caseOutcomesTimedOut timeout outcomes
         */
        public ExecutionEvidence {
            requireText(sandboxExecutionId);
            if (testsTotal < 0 || caseOutcomesReported < 0 || caseOutcomesPassed < 0 || caseOutcomesTimedOut < 0
                    || caseOutcomesPassed > caseOutcomesReported || caseOutcomesTimedOut > caseOutcomesReported - caseOutcomesPassed) {
                throw new IllegalArgumentException("Execution evidence counts are inconsistent");
            }
        }
    }

    private static void requireText(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Inference context must be present");
        }
    }

    private static void requirePath(String path) {
        requireText(path);
        if (path.startsWith("/") || path.contains("\\") || path.contains(":") || path.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Source paths must be unambiguous relative paths");
        }
        for (String segment : path.split("/", -1)) {
            if (segment.isBlank() || ".".equals(segment) || "..".equals(segment)) {
                throw new IllegalArgumentException("Source paths must not contain empty or traversal segments");
            }
        }
    }
}
