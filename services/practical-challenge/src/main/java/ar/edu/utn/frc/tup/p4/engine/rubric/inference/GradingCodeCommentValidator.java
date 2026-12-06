package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** Local structural limits aligned with PR236; never claims to detect all solutions or establish semantic truth. */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class GradingCodeCommentValidator {

    /** A bounded optional-comment collection; exceeding it rejects the envelope rather than truncating text. */
    public static final int MAX_COMMENTS = 100;
    /** Same maximum explanatory body as the platform's teacher code-review contract. */
    public static final int MAX_BODY_LENGTH = 5000;
    /** Same inclusive line-range maximum as PR236. */
    public static final int MAX_RANGE_LINES = 200;

    /**
     * Validates a comment against only the exact retained source and criterion IDs.
     * @param request original prepared input
     * @param comment untrusted candidate
     * @return whether the anchor/text shape can proceed to independent semantic review
     */
    public boolean accepts(GradingInferenceRequest request, GradingCodeComment comment) {
        if (request == null || comment == null || comment.body() == null || comment.body().isBlank()
                || comment.body().length() > MAX_BODY_LENGTH || !StandardCharsets.UTF_8.newEncoder().canEncode(comment.body())
                || comment.startLine() < 1 || comment.endLine() < comment.startLine()
                || (long) comment.endLine() - comment.startLine() + 1 > MAX_RANGE_LINES
                || request.selection().rubric().rubric().criteria().stream()
                .noneMatch(value -> value.id().equals(comment.criterionId()))) {
            return false;
        }
        return request.submission().files().stream().filter(file -> file.getPath().equals(comment.path()))
                .anyMatch(file -> comment.endLine() <= lineCount(file.getContent()));
    }

    /**
     * Rechecks typed adapter/storage output, so bypassing the JSON reader cannot publish an invalid anchor.
     * @param request original prepared input
     * @param comments retained optional comments
     * @return only structurally valid comments in original order
     */
    public List<GradingCodeComment> accepted(GradingInferenceRequest request, List<GradingCodeComment> comments) {
        if (comments == null || comments.size() > MAX_COMMENTS) {
            throw new IllegalArgumentException("The grading comment collection is invalid");
        }
        return comments.stream().filter(comment -> accepts(request, comment)).distinct().toList();
    }

    /**
     * Filters typed adapter output before private persistence, independently of score validation.
     * @param request retained grading request
     * @param output correlated scores and optional observations
     * @return same scores/summary with only valid comment anchors and safe discard count
     */
    public GradingInferencePort.Completed filter(GradingInferenceRequest request, GradingInferencePort.Completed output) {
        String template = request.selection().rubric().promptTemplateVersion();
        var retained = (GradingPromptRenderer.COMMENT_TEMPLATE.equals(template)
                || GradingPromptRenderer.REFACTORING_TEMPLATE.equals(template)
                || GradingPromptRenderer.SCORING_GUIDANCE_TEMPLATE.equals(template))
                ? accepted(request, output.comments()) : List.<GradingCodeComment>of();
        return new GradingInferencePort.Completed(output.inferenceId(), output.payloadHash(), output.scores(), output.summary(),
                retained, output.discardedCommentCount() + output.comments().size() - retained.size(),
                output.notesForTeacher(), output.credential());
    }

    private static long lineCount(String content) {
        if (content.isEmpty()) {
            return 0;
        }
        long newlines = content.chars().filter(character -> character == '\n').count();
        return content.endsWith("\n") ? newlines : newlines + 1;
    }
}
