package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.engine.rubric.GradingScoreCalculator.CriterionScore;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Strict local model-output parsing, without repairing malformed output or approving feedback for publication. */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "PMD.GodClass", "PMD.CognitiveComplexity", "PMD.PreserveStackTrace",
        "PMD.AvoidDuplicateLiterals"})
public final class GradingModelOutputReader {

    /** Tree parsing rejects duplicate keys at every depth and any extra top-level JSON or text. */
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    /** Model output key of a criterion identity. */
    private static final String CRITERION_ID = "criterion_id";
    /** Upper bound of a criterion score on the platform scale. */
    private static final int MAX_SCORE = 100;
    /** Generic failure never carries provider output in its message or cause. */
    private static final String INVALID_OUTPUT = "Model output does not match the pinned grading response contract";

    /** Exact top-level model field allowlist. */
    private static final Set<String> OUTPUT_FIELDS = Set.of("criteria", "summary");

    /** Version two adds optional observations inside a required bounded collection. */
    private static final Set<String> COMMENT_OUTPUT_FIELDS = Set.of("criteria", "summary", "comments");

    /** No suggestion, patch or replacement code is accepted as a model comment field. */
    private static final Set<String> COMMENT_FIELDS = Set.of(CRITERION_ID, "path", "start_line", "end_line", "body");

    /** Exact criterion field allowlist; no model-supplied weights or final grade. */
    private static final Set<String> CRITERION_FIELDS = Set.of(CRITERION_ID, "score", "feedback");

    /** Members of the v6 root the reader understands; anything else is ignored. */
    private static final Set<String> STRUCTURED_OUTPUT_FIELDS = Set.of("criteria", "summary", "notes_for_teacher");

    /** Members of a v6 criterion the reader understands; anything else is ignored. */
    private static final Set<String> STRUCTURED_CRITERION_FIELDS = Set.of(CRITERION_ID, "score", "feedback",
            "scoring_guidance", "strengths", "improvements");

    /** Version five adds required {@code scoring_guidance} per criterion. */
    private static final Set<String> CRITERION_FIELDS_V5 = Set.of(CRITERION_ID, "score", "feedback", "scoring_guidance");

    /** Existing correlation and arithmetic boundary. */
    private final GradingInferenceResponseValidator validator = new GradingInferenceResponseValidator();

    /** File/line/criterion validation is independent for each optional comment. */
    private final GradingCodeCommentValidator commentsValidator = new GradingCodeCommentValidator();

    /**
     * Checks independently supplied transport correlation before parsing untrusted model text.
     * The adapter remains responsible for authenticating the peer and resolving that correlation.
     * @param request exact retained input
     * @param returnedInferenceId identity from trusted adapter correlation, never taken from model text
     * @param returnedPayloadHash fingerprint from adapter correlation, never taken from model text
     * @param body complete untrusted model output, not a partially extracted JSON fragment
     * @return structurally and arithmetically checked output, still requiring semantic/confidentiality checks
     */
    public GradingInferencePort.Completed read(GradingInferenceRequest request, UUID returnedInferenceId,
            String returnedPayloadHash, String body) {
        return read(request, returnedInferenceId, returnedPayloadHash, body, fix -> { });
    }

    /**
     * Same as {@link #read(GradingInferenceRequest, UUID, String, String)}, reporting every cosmetic fix the tolerant
     * v6 reader applied so it can be counted. Earlier templates never report anything.
     * @param request exact retained input
     * @param returnedInferenceId identity from trusted adapter correlation, never taken from model text
     * @param returnedPayloadHash fingerprint from adapter correlation, never taken from model text
     * @param body complete untrusted model output
     * @param onNormalized listener called once per fix, never with model text
     * @return structurally and arithmetically checked output, still requiring semantic/confidentiality checks
     */
    public GradingInferencePort.Completed read(GradingInferenceRequest request, UUID returnedInferenceId,
            String returnedPayloadHash, String body, Consumer<GradingOutputNormalizer.Normalization> onNormalized) {
        if (request != null && GradingPromptRenderer.STRUCTURED_FEEDBACK_TEMPLATE
                .equals(request.selection().rubric().promptTemplateVersion())
                && request.inferenceId().equals(returnedInferenceId)
                && request.payloadHash().equals(returnedPayloadHash)) {
            return readStructured(request, returnedInferenceId, returnedPayloadHash, body, onNormalized);
        }
        if (request == null || !request.inferenceId().equals(returnedInferenceId) || !request.payloadHash().equals(returnedPayloadHash)) {
            throw new IllegalArgumentException("Inference output must match the retained request identity and input");
        }
        String template = request.selection().rubric().promptTemplateVersion();
        boolean withScoringGuidance = GradingPromptRenderer.SCORING_GUIDANCE_TEMPLATE.equals(template);
        boolean withComments = GradingPromptRenderer.COMMENT_TEMPLATE.equals(template)
                || GradingPromptRenderer.REFACTORING_TEMPLATE.equals(template)
                || withScoringGuidance;
        if (!withComments && !withScoringGuidance && !"practical-grading-v1".equals(template)
                && !GradingPromptRenderer.READABLE_TEXT_TEMPLATE.equals(template)) {
            throw new IllegalArgumentException("The pinned grading response contract is not supported");
        }
        int minText = GradingPromptRenderer.minTextLength(template);
        Set<String> criterionFields = withScoringGuidance ? CRITERION_FIELDS_V5 : CRITERION_FIELDS;
        try {
            if (body == null || body.isBlank()) {
                throw invalid();
            }
            var root = JSON.readTree(body);
            requireFields(root, withComments ? COMMENT_OUTPUT_FIELDS : OUTPUT_FIELDS);
            var criteria = root.get("criteria");
            if (!criteria.isArray() || criteria.size() != request.selection().rubric().rubric().criteria().size()) {
                throw invalid();
            }
            var scores = new ArrayList<CriterionScore>();
            for (var criterion : criteria) {
                requireFields(criterion, criterionFields);
                var score = criterion.get("score");
                if (!score.isIntegralNumber() || !score.canConvertToInt() || score.intValue() < 0
                        || score.intValue() > MAX_SCORE) {
                    throw invalid();
                }
                String guidance = withScoringGuidance
                        ? text(criterion.get("scoring_guidance"), minText, GradingPromptRenderer.MAX_SCORING_GUIDANCE_LENGTH)
                        : null;
                scores.add(new CriterionScore(text(criterion.get(CRITERION_ID)), BigDecimal.valueOf(score.intValue()),
                        text(criterion.get("feedback"), minText), guidance));
            }
            var comments = new ArrayList<GradingCodeComment>();
            int discarded = 0;
            if (withComments) {
                var nodes = root.get("comments");
                if (!nodes.isArray() || nodes.size() > GradingCodeCommentValidator.MAX_COMMENTS) {
                    throw invalid();
                }
                for (var node : nodes) {
                    try {
                        var comment = comment(node);
                        if (!commentsValidator.accepts(request, comment) || comments.contains(comment)) {
                            throw invalid();
                        }
                        comments.add(comment);
                    } catch (IllegalArgumentException invalidComment) {
                        discarded++;
                    }
                }
            }
            var completed = new GradingInferencePort.Completed(returnedInferenceId, returnedPayloadHash, scores,
                    text(root.get("summary"), minText), comments, discarded);
            validator.validate(request, completed);
            return completed;
        } catch (JacksonException | IllegalArgumentException invalidOutput) {
            throw invalid();
        }
    }

    /**
     * Tolerant v6 reading: cosmetic differences are fixed or trimmed, never rejected. Only a missing or repeated
     * criterion, a missing or unreadable score, an empty feedback or a missing summary fail.
     * @param request grading request whose rubric the answer is read against
     * @param inferenceId identity the answer is read under
     * @param payloadHash payload hash the answer is read under
     * @param body raw model answer
     * @param report receives each cosmetic fix applied to the answer
     * @return the validated completed grading
     */
    private GradingInferencePort.Completed readStructured(GradingInferenceRequest request, UUID inferenceId,
            String payloadHash, String body, Consumer<GradingOutputNormalizer.Normalization> report) {
        try {
            var root = GradingOutputNormalizer.firstObject(body);
            if (!GradingOutputNormalizer.isBare(body)) {
                report.accept(GradingOutputNormalizer.Normalization.WRAPPER_STRIPPED);
            }
            reportUnknown(root, STRUCTURED_OUTPUT_FIELDS, report);
            var criteria = root.get("criteria");
            if (criteria == null || !criteria.isArray()) {
                throw invalid();
            }
            var expected = request.selection().rubric().rubric().criteria();
            var byId = new HashMap<String, JsonNode>();
            for (var criterion : criteria) {
                if (criterion == null || !criterion.isObject() || criterion.get(CRITERION_ID) == null
                        || !criterion.get(CRITERION_ID).isTextual()) {
                    throw invalid();
                }
                reportUnknown(criterion, STRUCTURED_CRITERION_FIELDS, report);
                String id = GradingOutputNormalizer.criterionId(criterion.get(CRITERION_ID).asText(), report);
                if (byId.putIfAbsent(id, criterion) != null) {
                    throw invalid();
                }
            }
            var scores = new ArrayList<CriterionScore>();
            for (var definition : expected) {
                var criterion = byId.get(definition.id().strip().toLowerCase(Locale.ROOT));
                if (criterion == null) {
                    throw invalid();
                }
                Integer score = GradingOutputNormalizer.score(criterion.get("score"), report);
                if (score == null || score < 0 || score > MAX_SCORE) {
                    throw invalid();
                }
                scores.add(new CriterionScore(definition.id(), BigDecimal.valueOf(score),
                        requiredText(criterion.get("feedback"), GradingOutputNormalizer.MAX_FEEDBACK_LENGTH, report),
                        GradingOutputNormalizer.optionalText(criterion.get("scoring_guidance"),
                                GradingOutputNormalizer.MAX_GUIDANCE_LENGTH, report),
                        GradingOutputNormalizer.shortList(criterion.get("strengths"), report),
                        GradingOutputNormalizer.shortList(criterion.get("improvements"), report)));
            }
            var completed = new GradingInferencePort.Completed(inferenceId, payloadHash, scores,
                    requiredText(root.get("summary"), GradingOutputNormalizer.MAX_FEEDBACK_LENGTH, report), List.of(), 0,
                    GradingOutputNormalizer.optionalText(root.get("notes_for_teacher"),
                            GradingOutputNormalizer.MAX_NOTES_LENGTH, report));
            validator.validate(request, completed);
            return completed;
        } catch (JacksonException | IllegalArgumentException invalidOutput) {
            throw invalid();
        }
    }

    private static String requiredText(JsonNode value, int max, Consumer<GradingOutputNormalizer.Normalization> report) {
        if (value == null || !value.isTextual() || value.asText().isBlank()
                || !StandardCharsets.UTF_8.newEncoder().canEncode(value.asText())) {
            throw invalid();
        }
        return GradingOutputNormalizer.trim(value.asText(), max, report);
    }

    private static void reportUnknown(JsonNode value, Set<String> known,
            Consumer<GradingOutputNormalizer.Normalization> report) {
        value.properties().stream().filter(entry -> !known.contains(entry.getKey()))
                .forEach(entry -> report.accept(GradingOutputNormalizer.Normalization.UNKNOWN_FIELD_IGNORED));
    }

    private static GradingCodeComment comment(JsonNode node) {
        requireFields(node, COMMENT_FIELDS);
        var start = node.get("start_line");
        var end = node.get("end_line");
        if (!start.isIntegralNumber() || !start.canConvertToInt() || !end.isIntegralNumber() || !end.canConvertToInt()) {
            throw invalid();
        }
        return new GradingCodeComment(text(node.get(CRITERION_ID)), text(node.get("path")),
                start.intValue(), end.intValue(), text(node.get("body")));
    }

    private static void requireFields(JsonNode value, Set<String> fields) {
        if (value == null || !value.isObject() || value.size() != fields.size() || !fields.stream().allMatch(value::has)) {
            throw invalid();
        }
    }

    private static String text(JsonNode value) {
        return text(value, 1);
    }

    private static String text(JsonNode value, int minChars) {
        return text(value, minChars, Integer.MAX_VALUE);
    }

    private static String text(JsonNode value, int minChars, int maxChars) {
        if (!value.isTextual() || value.asText().isBlank() || value.asText().strip().length() < minChars
                || value.asText().length() > maxChars
                || !StandardCharsets.UTF_8.newEncoder().canEncode(value.asText())) {
            throw invalid();
        }
        return value.asText();
    }

    @SuppressWarnings("PMD.PreserveStackTrace")
    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException(INVALID_OUTPUT);
    }
}
