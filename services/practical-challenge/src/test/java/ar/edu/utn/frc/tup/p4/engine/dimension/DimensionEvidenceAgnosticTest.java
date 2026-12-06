package ar.edu.utn.frc.tup.p4.engine.dimension;

import ar.edu.utn.frc.tup.p4.dtos.EvaluationResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The static dimensions read the same for every supported language: a language the engine can analyze always
 * produces its metrics, and a language it cannot analyze says why instead of leaving the dimension unexplained.
 * Adding a language without honoring that fails here.
 */
class DimensionEvidenceAgnosticTest {

    private static final List<String> LANGUAGES = List.of("es", "en", "pt");

    @ParameterizedTest
    @EnumSource(ProgrammingLanguage.class)
    void everyLanguageEitherMeasuresOrExplainsItsStaticDimensions(ProgrammingLanguage language) {
        var registry = new StaticAnalyzerRegistry();
        StaticAnalysisReport report = registry.find(language)
                .map(analyzer -> analyzer.analyze(sampleOf(language)))
                .orElse(null);
        var evaluation = evaluationOf(report);

        for (String languageTag : LANGUAGES) {
            var response = EvaluationResponse.from(evaluation, "profile");

            for (var dimension : response.getDimensions()) {
                if (dimension.getDimension() != DimensionType.COMPLEXITY
                        && dimension.getDimension() != DimensionType.STYLE) {
                    continue;
                }
                if (dimension.getState() == DimensionState.COMPLETED) {
                    assertThat(dimension.getEvidence())
                            .as("%s %s COMPLETED in %s must carry evidence", language, dimension.getDimension(), languageTag)
                            .isNotNull();
                    assertThat(dimension.getEvidence().issueCount())
                            .as("%s %s issue_count in %s", language, dimension.getDimension(), languageTag)
                            .isNotNull();
                    if (dimension.getDimension() == DimensionType.COMPLEXITY) {
                        assertThat(dimension.getEvidence().cyclomaticComplexity())
                                .as("%s COMPLEXITY metrics in %s", language, languageTag).isNotNull();
                        assertThat(dimension.getEvidence().maxNestingDepth())
                                .as("%s COMPLEXITY nesting in %s", language, languageTag).isNotNull();
                    }
                } else {
                    assertThat(dimension.getReason())
                            .as("%s %s NOT_APPLICABLE in %s must explain why", language, dimension.getDimension(),
                                    languageTag)
                            .isNotNull();
                }
            }
        }
    }

    @Test
    void aLanguageWithoutAnAnalyzerIsNotBlamedOnTheSolution() {
        var registry = new StaticAnalyzerRegistry();

        for (ProgrammingLanguage language : List.of(ProgrammingLanguage.SQL, ProgrammingLanguage.JAVASCRIPT,
                ProgrammingLanguage.TYPESCRIPT)) {
            assertThat(registry.find(language)).as("%s", language).isEmpty();
            var dimensions = EvaluationResponse.from(evaluationOf(null), "profile").getDimensions();
            for (var dimension : dimensions) {
                if (dimension.getDimension() == DimensionType.COMPLEXITY
                        || dimension.getDimension() == DimensionType.STYLE) {
                    assertThat(dimension.getState()).isEqualTo(DimensionState.NOT_APPLICABLE);
                    assertThat(dimension.getReason()).isEqualTo(DimensionReason.NO_STATIC_ANALYZER);
                    assertThat(dimension.getEvidence()).isNull();
                }
            }
        }
    }

    @Test
    void aParseFailureNeverInventsStaticMetrics() {
        var report = new ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaScriptStaticAnalyzer()
                .analyze(List.of(SourceFile.builder().path("sample.js").content("function broken( {").build()));

        assertThat(report.isParseFailure()).isTrue();

        var dimension = EvaluationResponse.from(evaluationOf(report), "profile").getDimensions().stream()
                .filter(value -> value.getDimension() == DimensionType.COMPLEXITY)
                .findFirst().orElseThrow();
        assertThat(dimension.getState()).isEqualTo(DimensionState.COMPLETED);
        assertThat(dimension.getSubScore()).isNull();
        assertThat(dimension.getEvidence()).isNull();
        assertThat(dimension.getReason()).isEqualTo(DimensionReason.PARSE_FAILURE);
    }

    @Test
    void aJavaSubmissionWithOneFileThatDoesNotParseIsExplainedAndNeverReadAsCleanCode() {
        var report = new ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaStaticAnalyzer().analyze(List.of(
                SourceFile.builder().path("src/main/java/Good.java")
                        .content("public class Good {\n    public int add(int left, int right) {\n"
                                + "        return left + right;\n    }\n}\n").build(),
                SourceFile.builder().path("src/main/java/Broken.java")
                        .content("public class Broken {\n    void m( {\n}\n").build()));

        assertThat(report.isParseFailure()).isTrue();

        var dimensions = EvaluationResponse.from(evaluationOf(report), "profile").getDimensions();

        assertThat(dimensions).hasSize(2);
        for (var dimension : dimensions) {
            // The analyzer still scores the file it could read, so the dimension keeps its score ...
            assertThat(dimension.getState()).isEqualTo(DimensionState.COMPLETED);
            assertThat(dimension.getSubScore()).isNotNull();
            // ... and says that it does not describe the whole source, and claims neither metrics nor "0 findings".
            assertThat(dimension.getReason()).isEqualTo(DimensionReason.PARSE_FAILURE);
            if (dimension.getEvidence() != null) {
                assertThat(dimension.getEvidence().cyclomaticComplexity()).isNull();
                assertThat(dimension.getEvidence().maxNestingDepth()).isNull();
                assertThat(dimension.getEvidence().issueCount()).isNull();
            }
        }
    }

    @Test
    void aPartialParseKeepsTheFindingsOfTheFilesThatWereReadWithoutMetricsOrACount() {
        var issue = ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem.general(
                ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource.STATIC, "NAMING",
                ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity.WARNING, DimensionType.STYLE, "bad name");
        var report = StaticAnalysisReport.builder().complexityScore(new BigDecimal("72")).styleScore(new BigDecimal("90"))
                .complexityFindings(List.of()).complexityIssues(List.of())
                .styleFindings(List.of("bad name")).styleIssues(List.of(issue)).parseFailure(true).build();

        var dimensions = EvaluationResponse.from(evaluationOf(report), "profile").getDimensions();
        var complexity = dimensions.stream().filter(value -> value.getDimension() == DimensionType.COMPLEXITY)
                .findFirst().orElseThrow();
        var style = dimensions.stream().filter(value -> value.getDimension() == DimensionType.STYLE)
                .findFirst().orElseThrow();

        // What the student read before this change: the finding that took points off, now with the explanation.
        assertThat(style.getEvidence()).isNotNull();
        assertThat(style.getEvidence().issues()).containsExactly(issue);
        assertThat(style.getEvidence().issueCount()).isNull();
        assertThat(style.getEvidence().cyclomaticComplexity()).isNull();
        assertThat(style.getReason()).isEqualTo(DimensionReason.PARSE_FAILURE);
        // No finding and no metric: nothing is claimed, the reason is all there is to say.
        assertThat(complexity.getEvidence()).isNull();
        assertThat(complexity.getReason()).isEqualTo(DimensionReason.PARSE_FAILURE);
    }

    @Test
    void anAnalyzerThatCouldNotRunIsNeverBlamedOnTheSource() {
        var report = StaticAnalysisReport.builder().parseFailure(true).unavailableReason("grammar").build();

        var dimensions = EvaluationResponse.from(evaluationOf(report), "profile").getDimensions().stream()
                .filter(value -> value.getDimension() == DimensionType.COMPLEXITY
                        || value.getDimension() == DimensionType.STYLE)
                .toList();

        assertThat(dimensions).hasSize(2);
        for (var dimension : dimensions) {
            assertThat(dimension.getState()).isEqualTo(DimensionState.NOT_APPLICABLE);
            assertThat(dimension.getEvidence()).isNull();
            assertThat(dimension.getReason()).isEqualTo(DimensionReason.STATIC_ANALYSIS_UNAVAILABLE);
        }
    }

    private static EngineResult evaluationOf(StaticAnalysisReport report) {
        EvaluationContext.EvaluationContextBuilder context = EvaluationContext.builder().staticAnalysisReport(report);
        var complexity = new ComplexityEvaluator().evaluate(context.build());
        var style = new StyleEvaluator().evaluate(context.build());
        return EngineResult.builder()
                .status(EngineResultStatus.COMPLETED)
                .dimensionResults(List.of(resultOf(complexity), resultOf(style)))
                .staticReport(report)
                .build();
    }

    private static DimensionResult resultOf(DimensionScore score) {
        boolean completed = score.getState() == DimensionState.COMPLETED;
        return DimensionResult.builder()
                .dimensionType(score.getDimensionType())
                .source(score.getSource())
                .state(score.getState())
                .subScore(score.getSubScore())
                .weight(completed ? BigDecimal.valueOf(50) : BigDecimal.ZERO)
                .contribution(completed && score.getSubScore() != null
                        ? score.getSubScore().multiply(BigDecimal.valueOf(0.5)) : null)
                .build();
    }

    private static List<SourceFile> sampleOf(ProgrammingLanguage language) {
        Map<ProgrammingLanguage, SourceFile> samples = Map.of(
                ProgrammingLanguage.JAVA, SourceFile.builder().path("src/main/java/Sample.java")
                        .content("package sample;\n\npublic class Sample {\n"
                                + "    public int add(int left, int right) {\n        return left + right;\n    }\n}\n")
                        .build(),
                ProgrammingLanguage.CSHARP, SourceFile.builder().path("Sample.cs")
                        .content("public class Sample {\n    public int Add(int left, int right) {\n"
                                + "        return left + right;\n    }\n}\n")
                        .build());
        return List.of(samples.get(language));
    }
}
