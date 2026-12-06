package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackLanguageResolver;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Versioned length-prefixed encoding, independent of JSON naming strategies and ambiguous text delimiters. */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidMessageDigestField", "PMD.PreserveStackTrace"})
final class GradingInferenceFingerprint {

    /** Digest of the complete retained input, with no secrets written to logs or error messages. */
    private final MessageDigest digest;

    private GradingInferenceFingerprint() {
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is required for inference input identity", unavailable);
        }
    }

    static String of(GradingInferenceRequest request) {
        var hash = new GradingInferenceFingerprint();
        hash.add("practical-grading-input-v1");
        hash.add(request.inferenceId().toString());
        var selection = request.selection();
        hash.add(selection.attemptId());
        hash.add(selection.challengeId());
        hash.add(selection.mode().name());
        var version = selection.rubric();
        hash.add(version.versionId().toString());
        hash.add(Integer.toString(version.version()));
        hash.add(version.promptTemplateVersion());
        hash.add(Integer.toString(version.rubric().criteria().size()));
        for (var criterion : version.rubric().criteria()) {
            hash.add(criterion.id());
            hash.add(criterion.label());
            hash.add(criterion.description());
            hash.add(criterion.weight().stripTrailingZeros().toPlainString());
        }
        hash.add(Integer.toString(version.rubric().instructionSections().size()));
        for (var section : version.rubric().instructionSections()) {
            hash.add(section.id());
            hash.add(section.title());
            hash.add(section.content());
        }
        var submission = request.submission();
        hash.add(submission.courseCohortId());
        hash.add(submission.submittedSha());
        hash.add(submission.language().name());
        hash.add(submission.statement());
        hash.add(Integer.toString(submission.files().size()));
        for (var file : submission.files()) {
            hash.add(file.getPath());
            hash.add(file.getContent());
        }
        var execution = request.execution();
        hash.add(execution.sandboxExecutionId());
        hash.add(Integer.toString(execution.testsTotal()));
        hash.add(Integer.toString(execution.caseOutcomesReported()));
        hash.add(Integer.toString(execution.caseOutcomesPassed()));
        hash.add(Integer.toString(execution.caseOutcomesTimedOut()));
        if (request.refactoringEvidence() != null) {
            hash.add("refactoring-evidence");
            hash.add(request.refactoringEvidence());
        }
        String feedbackLanguage = GradingPromptRenderer.withScoringGuidance(version.promptTemplateVersion())
                ? FeedbackLanguageResolver.effectiveForGeneration(true, request.feedbackLanguage())
                : request.feedbackLanguage();
        if (feedbackLanguage != null) {
            hash.add("feedback-language");
            hash.add(feedbackLanguage);
        }
        return HexFormat.of().formatHex(hash.digest.digest());
    }

    private void add(String text) {
        try {
            ByteBuffer bytes = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(text));
            digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.remaining()).array());
            digest.update(bytes);
        } catch (CharacterCodingException invalidText) {
            throw new IllegalArgumentException("Inference input must contain well-formed Unicode text");
        }
    }
}
