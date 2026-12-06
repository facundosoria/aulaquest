package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.PracticalRefactoringEvaluationResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyEvaluationResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyResponse;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaScriptStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the Phase 0 baseline of the {@code evaluation} block that {@link PracticalTechnologyCatalogService}
 * publishes for Java, JavaScript and C#. The service is wired as {@code EngineConfiguration} wires it, so the
 * test covers the shipped catalog. Phase A and B add C# metadata, and the Java and JavaScript blocks must
 * stay identical.
 */
class PracticalTechnologyEvaluationGoldenTest {

    /** Dimensions of the language with a calibrated analyzer. */
    private static final List<String> JAVA_DIMENSIONS =
            List.of("correctness", "performance", "complexity", "style");

    /** The only dimension of JavaScript, which has no analyzer in the global registry. */
    private static final List<String> CORRECTNESS_ONLY = List.of("correctness");

    /** Dimensions of C# once Phase B registers its analyzer: performance stays uncalibrated. */
    private static final List<String> CSHARP_DIMENSIONS = List.of("correctness", "complexity", "style");

    /** Refactoring dimensions: its analyzers never weigh performance. */
    private static final List<String> REFACTORING_DIMENSIONS = List.of("correctness", "complexity", "style");

    /** Style catalog, in enum order. */
    private static final List<String> STYLE_CATALOG = List.of("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL",
            "UNUSED_CODE", "EMPTY_OR_BROAD_CATCH", "SYSTEM_OUT_OUTSIDE_MAIN", "LARGE_CLASS");

    /** Style criteria a rubric evaluates when it does not choose. */
    private static final List<String> STYLE_DEFAULTS = List.of("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL");

    @Test
    void javaPublishesTheFourDimensionsAndTheWholeStyleCatalog() {
        assertThat(evaluationOf("java")).isEqualTo(new PracticalTechnologyEvaluationResponse(
                JAVA_DIMENSIONS, STYLE_CATALOG, STYLE_DEFAULTS, refactoringMetadata()));
    }

    @Test
    void javascriptPublishesCorrectnessAlone() {
        assertThat(evaluationOf("javascript")).isEqualTo(new PracticalTechnologyEvaluationResponse(
                CORRECTNESS_ONLY, List.of(), List.of(), refactoringMetadata()));
    }

    @Test
    void csharpPublishesCorrectnessComplexityAndStyleWithoutRefactoringMetadata() {
        assertThat(evaluationOf("csharp")).isEqualTo(new PracticalTechnologyEvaluationResponse(
                CSHARP_DIMENSIONS, STYLE_CATALOG, STYLE_DEFAULTS, null));
    }

    @Test
    void theThreeLanguagesAreAvailableSoTheirEvaluationBlockIsPublished() {
        Map<String, PracticalTechnologyResponse> catalog = catalogById();

        for (String id : List.of("java", "javascript", "csharp")) {
            assertThat(catalog.get(id).available()).as(id).isTrue();
            assertThat(catalog.get(id).evaluation()).as(id).isNotNull();
        }
        assertThat(catalog.get("csharp").defaultFile()).isEqualTo("src/Exercise/Solution.cs");
        assertThat(catalog.get("csharp").extensions()).containsExactly("cs");
    }

    private PracticalTechnologyEvaluationResponse evaluationOf(String id) {
        return catalogById().get(id).evaluation();
    }

    private Map<String, PracticalTechnologyResponse> catalogById() {
        PracticalTechnologyCatalogService service = new PracticalTechnologyCatalogService(toolchainRegistry(),
                SqlFeature.disabled(), settings());
        service.setRefactoringStaticAnalysis(new RefactoringStaticAnalysis(
                List.of(new JavaStaticAnalyzer(), new JavaScriptStaticAnalyzer())));
        return service.catalog().technologies().stream()
                .collect(Collectors.toMap(PracticalTechnologyResponse::id, Function.identity()));
    }

    private static PracticalRefactoringEvaluationResponse refactoringMetadata() {
        return new PracticalRefactoringEvaluationResponse(REFACTORING_DIMENSIONS, STYLE_CATALOG, STYLE_DEFAULTS);
    }

    private static ToolchainRegistry toolchainRegistry() {
        return new ToolchainRegistry(List.of(new JavaToolchainModule(), new JavaScriptToolchainModule(),
                new TypeScriptToolchainModule(), new CSharpToolchainModule()), settings());
    }

    private static ToolchainProperties settings() {
        ToolchainProperties.Settings javascript = new ToolchainProperties.Settings();
        javascript.setEnabled(true);
        ToolchainProperties.Settings typescript = new ToolchainProperties.Settings();
        typescript.setEnabled(true);
        typescript.setBaseTemplateRepository("course/typescript-template");
        ToolchainProperties.Settings csharp = new ToolchainProperties.Settings();
        csharp.setEnabled(true);
        csharp.setSandboxProfileId("dotnet10-mstest");
        csharp.setBaseTemplateRepository("course/csharp-template");
        csharp.setBaseTemplateCommitSha("0123456789abcdef0123456789abcdef01234567");
        return ToolchainProperties.of(Map.of("javascript", javascript, "typescript", typescript,
                "csharp", csharp));
    }
}
