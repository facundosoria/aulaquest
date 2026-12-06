package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.DimensionEvidence;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.enums.CorrectionSource;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;

import lombok.NoArgsConstructor;

import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Maps the engine's domain {@link EngineResult} to the correction entities
 * and back. The domain and the schema do not share their vocabulary, so the
 * translation is explicit here: {@code PARTIAL_PENDING} is stored as
 * {@code PARTIAL}, and the static findings the feedback needs travel in the
 * {@code evidence} JSON of each dimension, so a partial correction can be
 * completed later without running the static analysis again.
 */
@Component
@NoArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.UnnecessaryFullyQualifiedName"})
public class EngineCorrectionMapper {

    /**
     * Version of the scoring logic, stored with every correction. Bump it
     * when the way a result is computed changes.
     */
    static final String ENGINE_VERSION = "1";

    /**
     * Longest feedback text stored, in characters.
     */
    static final int MAX_FEEDBACK_LENGTH = 8000;

    /**
     * Suffix that marks a feedback that was cut.
     */
    static final String TRUNCATION_MARK = "\n[feedback truncated]";

    /**
     * Type of the stored structured feedback.
     */
    private static final TypeReference<List<FeedbackItem>> FEEDBACK_ITEMS = new TypeReference<>() {
    };

    /**
     * Decimal places of a rebuilt static score.
     */
    private static final int SCORE_SCALE = 2;

    /**
     * Serializes and parses the evidence JSON.
     */
    private static final JsonMapper JSON = JsonMapper.builder()
            .addMixIn(FeedbackItem.class, StoredFeedbackItem.class).build();

    /**
     * Maps a domain status to the status stored in the schema.
     * @param status the domain status
     * @return the stored status
     */
    public EngineCorrectionStatus toEntityStatus(EngineResultStatus status) {
        return switch (status) {
            case COMPLETED -> EngineCorrectionStatus.COMPLETED;
            case NO_COMPILE -> EngineCorrectionStatus.NO_COMPILE;
            case PARTIAL_PENDING -> EngineCorrectionStatus.PARTIAL;
            case ERROR -> EngineCorrectionStatus.ERROR;
            default -> throw new IllegalArgumentException("Unmapped engine status: " + status);
        };
    }

    /**
     * Maps a stored status back to the domain status.
     * @param status the stored status
     * @return the domain status
     */
    public EngineResultStatus toDomainStatus(EngineCorrectionStatus status) {
        return switch (status) {
            case COMPLETED -> EngineResultStatus.COMPLETED;
            case NO_COMPILE -> EngineResultStatus.NO_COMPILE;
            case PARTIAL -> EngineResultStatus.PARTIAL_PENDING;
            case ERROR -> EngineResultStatus.ERROR;
            default -> throw new IllegalArgumentException("Unmapped stored status: " + status);
        };
    }

    /**
     * Builds the correction of an evaluation. The approval threshold stored
     * is the profile's correctness threshold, which decides the verdict.
     * @param attempt the attempt the correction is for
     * @param profile the profile entity the evaluation was scored with
     * @param execution the execution the result is based on
     * @param result the domain evaluation
     * @param now the creation time
     * @return the correction, not persisted yet
     */
    public EngineCorrectionEntity toCorrection(AttemptEntity attempt, EvaluationProfileEntity profile,
            ExecutionEntity execution, EngineResult result, Instant now) {
        return EngineCorrectionEntity.builder()
                .attempt(attempt)
                .execution(execution)
                .evaluationProfile(profile)
                .profileVersion(profile.getVersion())
                .evaluatedTemplateCommitSha(result.getEvaluatedTemplateCommitSha())
                .evaluatedTestsCommitSha(result.getEvaluatedTestsCommitSha())
                .evaluatedBaselineId(result.getEvaluatedBaselineId() == null ? null
                        : UUID.fromString(result.getEvaluatedBaselineId()))
                .evaluatedRefactoringBaselineId(result.getEvaluatedRefactoringBaselineId() == null ? null
                        : UUID.fromString(result.getEvaluatedRefactoringBaselineId()))
                .refactoringEvidence(result.getRefactoringEvidence())
                .typeGateMet(result.getTypeGateMet())
                .engineVersion(ENGINE_VERSION)
                .status(toEntityStatus(result.getStatus()))
                .quality(result.getQuality())
                .suggestedVerdict(result.getVerdict() == null ? null : result.getVerdict().name())
                .feedback(feedbackText(result.getFeedback()))
                .feedbackItems(feedbackItemsJson(result.getFeedbackItems()))
                .reason(reasonOf(result))
                .approvalThreshold(profile.getCorrectnessThreshold())
                .creationDatetime(now)
                .build();
    }

    /**
     * Joins the feedback lines into the text stored with the correction. A long
     * text (a compiler output can be huge) is cut and marked, so the column
     * stays bounded.
     * @param lines the feedback of the evaluation, most impactful first
     * @return the text, or {@code null} if there is no feedback
     */
    public String feedbackText(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return null;
        }
        String text = String.join("\n", lines);
        if (text.length() <= MAX_FEEDBACK_LENGTH) {
            return text;
        }
        return text.substring(0, MAX_FEEDBACK_LENGTH - TRUNCATION_MARK.length()) + TRUNCATION_MARK;
    }

    /**
     * The reason a domain evaluation ended as it did, when it is not a plain success.
     * @param result the domain evaluation
     * @return {@code STUDENT_NO_COMPILE} for a solution that does not compile, {@code null} otherwise
     */
    public CorrectionReason reasonOf(EngineResult result) {
        return result.getStatus() == EngineResultStatus.NO_COMPILE ? CorrectionReason.STUDENT_NO_COMPILE : null;
    }

    /**
     * Builds one row per scored dimension of the evaluation.
     * @param correction the correction the rows belong to
     * @param result the domain evaluation
     * @return the dimension rows, not persisted yet
     */
    public List<CorrectionDimensionEntity> toDimensions(EngineCorrectionEntity correction, EngineResult result) {
        return result.getDimensionResults().stream()
                .map(dimension -> toDimension(correction, dimension, result))
                .toList();
    }

    /**
     * Rebuilds the static analysis of a stored correction from its dimension
     * rows, so an evaluation can be completed without analyzing the code again.
     * @param dimensions the stored dimension rows of the correction
     * @return the report, or empty if no static dimension was scored
     */
    public Optional<StaticAnalysisReport> toStaticReport(List<CorrectionDimensionEntity> dimensions) {
        Optional<CorrectionDimensionEntity> complexity = find(dimensions, DimensionType.COMPLEXITY);
        Optional<CorrectionDimensionEntity> style = find(dimensions, DimensionType.STYLE);
        if (complexity.isEmpty() || style.isEmpty() || !isScored(complexity.get()) || !isScored(style.get())) {
            return Optional.empty();
        }
        StaticAnalysisReport.StaticAnalysisReportBuilder report = StaticAnalysisReport.builder()
                .complexityScore(score(complexity.get()))
                .styleScore(score(style.get()))
                .complexityFindings(findings(complexity.get()))
                .styleFindings(findings(style.get()))
                .complexityIssues(issues(complexity.get()))
                .styleIssues(issues(style.get()))
                .parseFailure(complexity.get().isParseFailure());
        Integer cyclomatic = complexity.get().getCyclomaticComplexity();
        if (cyclomatic != null) {
            report.cyclomaticComplexity(cyclomatic);
        }
        Integer nesting = complexity.get().getMaxNestingDepth();
        if (nesting != null) {
            report.maxNestingDepth(nesting);
        }
        return Optional.of(report.build());
    }

    /**
     * Overwrites a stored dimension with the score of the completed evaluation.
     * @param row the stored dimension row
     * @param dimension the domain result of that dimension
     * @param result the domain evaluation
     */
    public void updateDimension(CorrectionDimensionEntity row, DimensionResult dimension, EngineResult result) {
        // The criteria block is evaluated when the partial correction is written and is not repeated when the
        // sandbox answers, so its stored evidence is kept.
        // The report rebuilt from the stored row carries the score and state but no per-criterion results.
        boolean kept = dimension.getDimensionType() == DimensionType.CUSTOM_CRITERIA
                && (result.getCriteriaReport() == null || result.getCriteriaReport().results().isEmpty());
        row.applyScore(toDouble(dimension.getSubScore()), toDouble(dimension.getWeight()),
                toDouble(dimension.getContribution()), dimension.getState().name(),
                kept ? row.getEvidence() : evidenceOf(dimension, result));
    }

    /**
     * Rebuilds the outcome of the criteria block of a stored correction from its dimension row, so an
     * evaluation can be completed without reading the code again.
     * @param dimensions the stored dimension rows of the correction
     * @return the report with its state and score, or empty if the rubric has no criteria
     */
    public Optional<ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport> toCriteriaReport(
            List<CorrectionDimensionEntity> dimensions) {
        return find(dimensions, DimensionType.CUSTOM_CRITERIA).map(row -> {
            ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport.State state = switch (row.getState()) {
                case "COMPLETED" -> ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport.State.COMPLETED;
                case "PENDING_REVIEW" -> ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport.State.PENDING_REVIEW;
                default -> ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport.State.NOT_APPLICABLE;
            };
            java.math.BigDecimal score = row.getSubScore() == null ? null
                    : java.math.BigDecimal.valueOf(row.getSubScore());
            return new ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport(state, score, null,
                    ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy.HOLD, List.of());
        });
    }

    /**
     * Gives a terminal state to the dimensions a closed correction was still
     * waiting on, so nothing is left {@code PENDING_SANDBOX} once nobody is
     * going to answer. The scored (static) dimensions are left as they are.
     * @param rows the stored dimension rows of the correction
     */
    public void markNotGraded(List<CorrectionDimensionEntity> rows) {
        for (CorrectionDimensionEntity row : rows) {
            if (DimensionState.PENDING_SANDBOX.name().equals(row.getState())) {
                row.applyScore(null, row.getWeight(), null, DimensionState.NOT_GRADED.name(), null);
            }
        }
    }

    /**
     * Undoes {@link #markNotGraded(List)} for a correction that goes back to waiting for the sandbox:
     * the dimensions that were closed without a score wait for the run again. The only way a
     * dimension reaches {@code NOT_GRADED} is that, so the scored ones are never touched.
     * @param rows the stored dimension rows of the correction
     */
    public void markPendingSandbox(List<CorrectionDimensionEntity> rows) {
        for (CorrectionDimensionEntity row : rows) {
            if (DimensionState.NOT_GRADED.name().equals(row.getState())) {
                row.applyScore(null, row.getWeight(), null, DimensionState.PENDING_SANDBOX.name(), null);
            }
        }
    }

    private CorrectionDimensionEntity toDimension(EngineCorrectionEntity correction, DimensionResult dimension,
            EngineResult result) {
        StaticAnalysisReport staticReport = dimension.getDimensionType() == DimensionType.COMPLEXITY
                ? result.getStaticReport() : null;
        return CorrectionDimensionEntity.builder()
                .engineCorrection(correction)
                .dimension(dimension.getDimensionType().name())
                .subScore(toDouble(dimension.getSubScore()))
                .weight(toDouble(dimension.getWeight()))
                .contribution(toDouble(dimension.getContribution()))
                .source(CorrectionSource.valueOf(dimension.getSource().name()))
                .state(dimension.getState().name())
                .evidence(evidenceOf(dimension, result))
                .cyclomaticComplexity(staticReport == null ? null : staticReport.getCyclomaticComplexity())
                .maxNestingDepth(staticReport == null ? null : staticReport.getMaxNestingDepth())
                .parseFailure(staticReport != null && staticReport.isParseFailure())
                .build();
    }

    private String evidenceOf(DimensionResult dimension, EngineResult result) {
        if (dimension.getState() != DimensionState.COMPLETED && dimension.getState() != DimensionState.PENDING_REVIEW) {
            return null;
        }
        DimensionEvidence evidence = dimension.getState() == DimensionState.COMPLETED
                ? DimensionEvidence.of(dimension, result)
                : DimensionEvidence.of(dimension.getDimensionType(), result);
        return evidence == null ? null : JSON.writeValueAsString(evidence);
    }

    /**
     * Reads the stored evidence of a dimension. A row written before the
     * evidence was structured still reads: it only fills the fields it had.
     * @param json the stored evidence, or null
     * @return the evidence, or empty when there is none or it cannot be read
     */
    public Optional<DimensionEvidence> readEvidence(String json) {
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(JSON.readValue(json, DimensionEvidence.class));
        } catch (JacksonException unreadable) {
            return Optional.empty();
        }
    }

    /**
     * Serializes the structured feedback to store it.
     * @param items the feedback items, may be null
     * @return the JSON text, or null when there is no item
     */
    public String feedbackItemsJson(List<FeedbackItem> items) {
        return items == null || items.isEmpty() ? null : JSON.writeValueAsString(items);
    }

    /**
     * Reads the structured feedback of a stored correction.
     * @param json the stored JSON, or null
     * @return the items, or empty when none was stored or it cannot be read
     */
    public Optional<List<FeedbackItem>> readFeedbackItems(String json) {
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(JSON.readValue(json, FEEDBACK_ITEMS));
        } catch (JacksonException unreadable) {
            return Optional.empty();
        }
    }

    private Optional<CorrectionDimensionEntity> find(List<CorrectionDimensionEntity> dimensions, DimensionType type) {
        return dimensions.stream().filter(dimension -> type.name().equals(dimension.getDimension())).findFirst();
    }

    private boolean isScored(CorrectionDimensionEntity dimension) {
        return DimensionState.COMPLETED.name().equals(dimension.getState()) && dimension.getSubScore() != null;
    }

    private BigDecimal score(CorrectionDimensionEntity dimension) {
        return BigDecimal.valueOf(dimension.getSubScore()).setScale(SCORE_SCALE, RoundingMode.HALF_UP);
    }

    private List<String> findings(CorrectionDimensionEntity dimension) {
        return readEvidence(dimension.getEvidence())
                .map(DimensionEvidence::findings)
                .orElse(List.of());
    }

    private List<FeedbackItem> issues(CorrectionDimensionEntity dimension) {
        return readEvidence(dimension.getEvidence())
                .map(DimensionEvidence::issues)
                .orElse(List.of());
    }

    private Double toDouble(BigDecimal value) {
        return value == null ? null : value.doubleValue();
    }

    /**
     * Keeps the code and params derived on read out of the stored JSON, so the stored format
     * does not change and old rows get a code too.
     */
    private interface StoredFeedbackItem {

        /** @return ignored on write */
        @com.fasterxml.jackson.annotation.JsonIgnore
        String code();

        /** @return ignored on write */
        @com.fasterxml.jackson.annotation.JsonIgnore
        java.util.Map<String, Object> params();
    }
}
