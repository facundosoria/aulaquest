package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaEvaluator;
import ar.edu.utn.frc.tup.p4.criteria.golden.CoverageFixtures;
import ar.edu.utn.frc.tup.p4.criteria.golden.GoldenFiles;
import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackInput;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseFailureKind;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.CSharpStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlComparison;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlDatasetFeedback;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlFeedbackReason;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlTable;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Relevamiento del feedback al alumno: arma, con las clases reales, el JSON exacto que lee el alumno por capa y
 * por lenguaje. El archivo {@code student-json.txt} es la fuente de {@code docs/feedback-relevamiento.md}; si el
 * feedback cambia, este golden cambia y el documento se actualiza con él.
 */
class StudentFeedbackSurveyTest {

    /** Criterios que el relevamiento muestra por lenguaje. */
    private static final List<String> SURVEYED = List.of("short_functions", "clear_naming", "no_debug_code",
            "error_handling");

    private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private final CriteriaCatalog catalog = new CriteriaConfiguration().criteriaCatalog();

    private final CriteriaEvaluator evaluator = new CriteriaEvaluator(catalog);

    @Test
    void theJsonEachLayerShowsTheStudentKeepsItsShape() throws Exception {
        StringBuilder text = new StringBuilder();
        section(text, "correctness | tests con fallos", correctness());
        section(text, "ejecucion | excepcion y timeout", execution());
        for (Map.Entry<String, String> entry : compileOutputs().entrySet()) {
            section(text, "compilacion | " + entry.getKey(), compile(entry.getValue()));
        }
        section(text, "estilo y complejidad | JAVA", staticDimensions(new JavaStaticAnalyzer()
                .analyze(CoverageFixtures.java(), StyleCheck.defaults())));
        section(text, "estilo y complejidad | CSHARP", staticDimensions(new CSharpStaticAnalyzer()
                .analyze(CoverageFixtures.csharp(), StyleCheck.defaults())));
        criteria(text, ProgrammingLanguage.JAVA, CoverageFixtures.java());
        criteria(text, ProgrammingLanguage.CSHARP, CoverageFixtures.csharp());
        criteria(text, ProgrammingLanguage.JAVASCRIPT, CoverageFixtures.javascript());
        criteria(text, ProgrammingLanguage.TYPESCRIPT, CoverageFixtures.typescript());
        sql(text);
        GoldenFiles.assertMatches("student-json.txt", text.toString());
    }

    private Object correctness() {
        RunnerResult runner = RunnerResult.fromSandbox(null, List.of(
                CaseResult.builder().caseId("c1").displayName("suma_dos_positivos").passed(true).build(),
                CaseResult.builder().caseId("c2").displayName("suma_con_cero").passed(false)
                        .failureKind(CaseFailureKind.WRONG_OUTPUT).build(),
                CaseResult.builder().caseId("c3").displayName("suma_negativos").passed(false)
                        .failureKind(CaseFailureKind.WRONG_OUTPUT).build()), new BigDecimal("33.33"));
        EngineResult result = EngineResult.builder().status(EngineResultStatus.COMPLETED).testsTotal(3)
                .testsPassed(1).runnerResult(runner).build();
        return DimensionEvidence.of(DimensionType.CORRECTNESS, result).forStudent(DimensionType.CORRECTNESS);
    }

    private Object execution() {
        RunnerResult runner = RunnerResult.fromSandbox(null, List.of(
                CaseResult.builder().caseId("c1").displayName("lista_vacia").passed(false)
                        .failureKind(CaseFailureKind.EXCEPTION).exceptionType("java.lang.NullPointerException")
                        .errorFile("Main.java").errorMethod("solve").errorLine(14).build(),
                CaseResult.builder().caseId("c2").displayName("entrada_grande").passed(false).timedOut(true)
                        .failureKind(CaseFailureKind.TIMEOUT).errorFile("Main.java").errorMethod("solve")
                        .errorLine(21).build()), new BigDecimal("0"));
        return new FeedbackGenerator().generateItems(FeedbackInput.builder().status(EngineResultStatus.COMPLETED)
                .dimensionResults(List.of()).testsTotal(2).testsPassed(0).runnerResult(runner).build());
    }

    private Map<String, String> compileOutputs() {
        Map<String, String> outputs = new LinkedHashMap<>();
        outputs.put("JAVA", "src/main/java/Main.java:7: error: ';' expected\n        int total = 1\n"
                + "                     ^\n1 error\n");
        outputs.put("CSHARP", "Program.cs(7,22): error CS1002: ; expected [/work/App.csproj]\n"
                + "Program.cs(9,5): error CS0103: The name 'total' does not exist in the current context "
                + "[/work/App.csproj]\n");
        outputs.put("JAVASCRIPT", "/work/src/app.js:7\n  const total = ;\n                ^\n"
                + "SyntaxError: Unexpected token ';'\n    at wrapSafe (node:internal/modules/cjs/loader:1469:18)\n");
        outputs.put("TYPESCRIPT", "src/app/students.component.ts(12,5): error TS2304: Cannot find name 'total'.\n"
                + "src/app/students.component.ts(20,9): error TS1005: ';' expected.\n");
        return outputs;
    }

    private Object compile(String output) {
        return new FeedbackGenerator().generateItems(FeedbackInput.builder().status(EngineResultStatus.NO_COMPILE)
                .dimensionResults(List.of()).testsTotal(0).compilationError(output).build());
    }

    private Object staticDimensions(StaticAnalysisReport report) {
        EngineResult result = EngineResult.builder().status(EngineResultStatus.COMPLETED).staticReport(report)
                .build();
        Map<String, Object> dimensions = new LinkedHashMap<>();
        for (DimensionType type : List.of(DimensionType.COMPLEXITY, DimensionType.STYLE)) {
            DimensionEvidence evidence = DimensionEvidence.of(type, result);
            dimensions.put(type.name(), evidence == null ? null : evidence.forStudent(type));
        }
        return dimensions;
    }

    private void criteria(StringBuilder text, ProgrammingLanguage language, List<SourceFile> files) throws Exception {
        List<RubricDocument.Item> items = catalog.ids().stream().filter(SURVEYED::contains).map(id -> {
            Map<String, Object> params = new LinkedHashMap<>();
            for (ParamSpec spec : catalog.find(id).orElseThrow().descriptor().params()) {
                params.put(spec.id(), spec.defaultValue());
            }
            return new RubricDocument.Item(id, true, Importance.MEDIUM, null, params);
        }).toList();
        EngineResult result = EngineResult.builder().status(EngineResultStatus.COMPLETED)
                .criteriaReport(evaluator.evaluate(files, language,
                        new RubricDocument.Criteria(50, PendingPolicy.HOLD, items))).build();
        section(text, "criterios del catalogo | " + language,
                DimensionEvidence.of(DimensionType.CUSTOM_CRITERIA, result).forStudent(DimensionType.CUSTOM_CRITERIA));
    }

    private void sql(StringBuilder text) throws Exception {
        SqlTable expected = new SqlTable(List.of("name", "average"), List.of(List.of("Ana", 8), List.of("Beto", 7)),
                false);
        Map<String, Object> rowParams = new LinkedHashMap<>();
        rowParams.put("actual_rows", 3);
        rowParams.put("expected_rows", 2);
        SqlTable actual = new SqlTable(List.of("name", "average"), List.of(List.of("Ana", 8), List.of("Beto", 7),
                List.of("Cami", 4)), false);
        Map<String, Object> feedback = new LinkedHashMap<>();
        feedback.put("dataset_visible_no_coincide", SqlDatasetFeedback.differs("Your result differs from the expected one",
                SqlComparison.differs("rows", SqlFeedbackReason.ROW_COUNT_DIFFERS, rowParams), expected, actual));
        feedback.put("dataset_oculto_no_coincide",
                SqlDatasetFeedback.hiddenDiffers("Your result differs on a hidden dataset"));
        feedback.put("dataset_oculto_con_error",
                SqlDatasetFeedback.hiddenError("The script failed on a hidden dataset"));
        section(text, "sql | feedback por dataset", feedback);
    }

    private void section(StringBuilder text, String title, Object value) throws Exception {
        text.append("### ").append(title).append('\n').append(mapper.writeValueAsString(value)).append("\n\n");
    }
}
