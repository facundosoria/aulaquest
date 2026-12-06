package ar.edu.utn.frc.tup.p4.criteria.golden;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaEvaluator;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriterionResult;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.criteria.preset.CriteriaPresets;
import ar.edu.utn.frc.tup.p4.criteria.spec.Issues;
import ar.edu.utn.frc.tup.p4.criteria.spec.NormalizedRubric;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricCodec;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricReader;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricValidator;
import ar.edu.utn.frc.tup.p4.criteria.spec.ValidationOutcome;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Red de seguridad de la cobertura de rúbricas. Fija, con las entregas de {@link CoverageFixtures}, el puntaje
 * por ítem, la aplicabilidad, la evidencia y los textos de cada criterio del catálogo original, por lenguaje y
 * por combinación; la normalización de cada preset; y la lectura de los documentos guardados. Ningún cambio
 * posterior puede alterar estos archivos: un criterio nuevo se agrega sin tocar a los once de siempre, y la
 * aplicabilidad de una rúbrica guardada no cambia cuando el catálogo gana soporte.
 */
class CoverageReportsGoldenTest {

    /** Los once criterios que existían antes de la ampliación, en el orden del catálogo. */
    private static final List<String> BASELINE = List.of("clear_naming", "error_handling", "no_dead_code",
            "no_debug_code", "no_duplicated_code", "inheritance_polymorphism", "short_functions",
            "single_responsibility", "student_tests", "project_structure", "text_count");

    private final CriteriaCatalog catalog = new CriteriaConfiguration().criteriaCatalog();

    private final CriteriaEvaluator evaluator = new CriteriaEvaluator(catalog);

    private final ToolchainRegistry toolchains = new ToolchainRegistry(List.of(new JavaToolchainModule(),
            new JavaScriptToolchainModule(), new TypeScriptToolchainModule(), new CSharpToolchainModule()));

    private final RubricValidator validator = new RubricValidator(catalog, new StaticAnalyzerRegistry(), toolchains);

    private final CriteriaPresets presets = new CriteriaPresets(catalog, validator);

    @Test
    void javaReportKeepsItsScoresAndEvidence() {
        GoldenFiles.assertMatches("report-java.txt", report(CoverageFixtures.java(), ProgrammingLanguage.JAVA));
    }

    @Test
    void csharpReportKeepsItsScoresAndEvidence() {
        GoldenFiles.assertMatches("report-csharp.txt", report(CoverageFixtures.csharp(), ProgrammingLanguage.CSHARP));
    }

    @Test
    void javascriptReportKeepsItsScoresAndEvidence() {
        GoldenFiles.assertMatches("report-javascript.txt",
                report(CoverageFixtures.javascript(), ProgrammingLanguage.JAVASCRIPT));
    }

    @Test
    void typescriptReportOfAStoredRubricKeepsItsNotApplicableCriteria() {
        GoldenFiles.assertMatches("report-typescript.txt",
                report(CoverageFixtures.typescript(), ProgrammingLanguage.TYPESCRIPT));
    }

    @Test
    void sqlReportKeepsEveryCodeCriterionOutOfTheScore() {
        GoldenFiles.assertMatches("report-sql.txt", report(CoverageFixtures.sql(), ProgrammingLanguage.SQL));
    }

    @Test
    void javaPlusAngularMeasuresOnlyTheLanguageOfTheProfile() {
        GoldenFiles.assertMatches("report-combo-java-angular.txt",
                report(CoverageFixtures.javaAngular(), ProgrammingLanguage.JAVA));
    }

    @Test
    void springPlusFrontMeasuresOnlyTheLanguageOfTheProfile() {
        GoldenFiles.assertMatches("report-combo-spring-front.txt",
                report(CoverageFixtures.springFront(), ProgrammingLanguage.JAVA));
    }

    @Test
    void csharpPlusJavascriptMeasuresOnlyTheLanguageOfTheProfile() {
        GoldenFiles.assertMatches("report-combo-csharp-js.txt",
                report(CoverageFixtures.csharpJs(), ProgrammingLanguage.CSHARP));
    }

    @Test
    void aspnetPlusEfPlusFrontMeasuresOnlyTheLanguageOfTheProfile() {
        GoldenFiles.assertMatches("report-combo-aspnet-ef-front.txt",
                report(CoverageFixtures.aspnetEfFront(), ProgrammingLanguage.CSHARP));
    }

    @Test
    void everyExistingPresetKeepsItsNormalizedRubricAndItsReport() {
        StringBuilder text = new StringBuilder();
        Map<ProgrammingLanguage, List<SourceFile>> samples = new LinkedHashMap<>();
        samples.put(ProgrammingLanguage.JAVA, CoverageFixtures.java());
        samples.put(ProgrammingLanguage.CSHARP, CoverageFixtures.csharp());
        samples.put(ProgrammingLanguage.JAVASCRIPT, CoverageFixtures.javascript());
        samples.put(ProgrammingLanguage.TYPESCRIPT, CoverageFixtures.typescript());
        for (Map.Entry<ProgrammingLanguage, List<SourceFile>> sample : samples.entrySet()) {
            for (CriteriaPresets.Preset preset : presets.forLanguage(sample.getKey()).stream()
                    .filter(preset -> List.of("introductory", "intermediate", "advanced").contains(preset.id()))
                    .toList()) {
                text.append("== ").append(sample.getKey()).append(' ').append(preset.id()).append(" | ")
                        .append(preset.name()).append(" | ").append(preset.description()).append('\n')
                        .append(rubric(preset.rubric())).append('\n')
                        .append(render(evaluator.evaluate(sample.getValue(), sample.getKey(),
                                preset.rubric().document().criteria()))).append("\n\n");
            }
        }
        GoldenFiles.assertMatches("presets.txt", text.toString());
    }

    @Test
    void aStoredRubricDocumentIsReadAndWrittenBackWithoutDifferences() {
        String stored = resource("rubric-document-v1.json");
        RubricCodec codec = new RubricCodec();
        Issues issues = new Issues();
        Object tree = codec.parse(stored, RubricCodec.Format.JSON, issues);
        RubricDocument document = new RubricReader().read(tree, issues);

        assertThat(issues.hasErrors()).isFalse();
        assertThat(codec.toJson(codec.toTree(document))).isEqualTo(compact(stored));
    }

    @Test
    void aStoredRubricValidatesAndKeepsItsEffectiveWeights() {
        RubricCodec codec = new RubricCodec();
        Object tree = codec.parse(resource("rubric-document-v1.json"), RubricCodec.Format.JSON, new Issues());
        ValidationOutcome outcome = validator.validate(tree);

        assertThat(outcome.valid()).as(outcome.errors().toString()).isTrue();
        GoldenFiles.assertMatches("stored-rubric-normalized.txt", rubric(outcome.rubric()));
    }

    @Test
    void theCriteriaBlockStoredNextToTheDimensionIsReadAndWrittenBackWithoutDifferences() {
        String stored = resource("criteria-block-v1.json");
        RubricCodec codec = new RubricCodec();
        Issues issues = new Issues();
        RubricDocument.Criteria criteria = new RubricReader().readCriteria(
                codec.parse(stored, RubricCodec.Format.JSON, issues), issues);

        assertThat(issues.hasErrors()).isFalse();
        assertThat(codec.toJson(codec.criteriaTree(criteria))).isEqualTo(compact(stored));
    }

    private String report(List<SourceFile> files, ProgrammingLanguage language) {
        return render(evaluator.evaluate(files, language, baselineRubric()));
    }

    private RubricDocument.Criteria baselineRubric() {
        List<RubricDocument.Item> items = catalog.ids().stream().filter(BASELINE::contains).map(id -> {
            Map<String, Object> params = new LinkedHashMap<>();
            for (ParamSpec spec : catalog.find(id).orElseThrow().descriptor().params()) {
                params.put(spec.id(), spec.defaultValue());
            }
            return new RubricDocument.Item(id, true, Importance.MEDIUM, null, params);
        }).toList();
        assertThat(items).as("every baseline criterion still exists").hasSize(BASELINE.size());
        return new RubricDocument.Criteria(50, PendingPolicy.HOLD, items);
    }

    private static String render(CriteriaReport report) {
        StringBuilder text = new StringBuilder();
        text.append("state=").append(report.state()).append(" score=").append(report.score())
                .append(" counted=").append(report.countedWeight()).append(" policy=").append(report.policy());
        for (CriterionResult result : report.results()) {
            text.append('\n').append(result.criterionId())
                    .append(" | name=").append(result.name())
                    .append(" | status=").append(result.status())
                    .append(" | score=").append(result.score())
                    .append(" | weight=").append(result.weightInBlock())
                    .append(" | coverage=").append(result.coverage())
                    .append(" | findings=").append(result.totalFindings())
                    .append(" | measures=").append(new TreeMap<>(result.measures()))
                    .append(" | tool=").append(result.tool())
                    .append(" | reason=").append(result.reason() == null ? "-" : result.reason())
                    .append(" | interpretation=").append(result.interpretation())
                    .append(" | evidence=").append(evidence(result.evidence()));
        }
        return text.toString();
    }

    private static String evidence(List<Evidence> evidence) {
        return evidence.stream().map(item -> item.file() + ":" + item.line() + " " + item.rule() + " "
                + item.message()).collect(Collectors.joining(" ;; "));
    }

    private String rubric(NormalizedRubric rubric) {
        StringBuilder text = new StringBuilder("dimensions=").append(rubric.effective().dimensions());
        RubricCodec codec = new RubricCodec();
        text.append("\ndocument=").append(codec.toJson(codec.toTree(rubric.document())));
        for (NormalizedRubric.ItemWeight item : rubric.effective().items()) {
            text.append("\nitem ").append(item.criterionId()).append(" | enabled=").append(item.enabled())
                    .append(" | applicability=").append(item.applicability())
                    .append(" | inBlock=").append(item.weightInBlock())
                    .append(" | ofTotal=").append(item.weightOfTotal());
        }
        return text.toString();
    }

    private static String compact(String json) {
        RubricCodec codec = new RubricCodec();
        @SuppressWarnings("unchecked")
        Map<String, Object> tree = (Map<String, Object>) codec.parse(json, RubricCodec.Format.JSON, new Issues());
        return codec.toJson(tree);
    }

    private static String resource(String name) {
        try (InputStream stream = CoverageReportsGoldenTest.class.getResourceAsStream("/golden/coverage/" + name)) {
            if (stream == null) {
                throw new IllegalStateException("Missing fixture: " + name);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
    }
}
