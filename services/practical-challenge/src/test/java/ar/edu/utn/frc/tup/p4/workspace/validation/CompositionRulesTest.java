package ar.edu.utn.frc.tup.p4.workspace.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionCapabilityService;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.VisibleTest;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.TaskKind;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.CompositionProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinitions;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateContentFacts;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.BlobSource;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationProperties;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidator;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.CompositionAnalyzer;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.CompositionApplicabilityRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.CompositionCapabilityRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.CompositionCoverageRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.CompositionEvaluatedTestsRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.CompositionMissingRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.CompositionNestedRootRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.CompositionReadableRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.CompositionRootRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.CompositionSeverities;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.CompositionStackRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.CompositionStructureRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.CompositionTechnologyRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.CompositionTestPathsRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.CompositionSummary;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingSuites;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.PrivateMaterialRule;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Golden tests of the composition rules CMP-*: the real rules run over repositories described in memory, with the real
 * composition parser, validator and capability service. Nothing is executed and no provider is involved.
 */
class CompositionRulesTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-30T12:00:00Z"), ZoneOffset.UTC);

    private static final String POM = "<?xml version=\"1.0\"?><project xmlns=\"http://maven.apache.org/POM/4.0.0\">"
            + "<modelVersion>4.0.0</modelVersion></project>";

    private static final String CSPROJ = "<Project Sdk=\"Microsoft.NET.Sdk\"><PropertyGroup>"
            + "<TargetFramework>net9.0</TargetFramework></PropertyGroup></Project>";

    private static final String EVALUATION = "tests/composition-evaluation.json";

    private final CompositionCapabilityService capabilities;

    private final TemplateValidator validator;

    CompositionRulesTest() {
        CompositionProperties properties = new CompositionProperties();
        properties.setMaxComponents(6);
        capabilities = new CompositionCapabilityService(definition -> Optional.empty(), properties.limits());
        CompositionAnalyzer analyzer = new CompositionAnalyzer(capabilities, properties);
        CompositionSeverities severities = new CompositionSeverities(new TemplateValidationProperties());
        List<TemplateValidationRule> rules = new ArrayList<>(List.of(new PrivateMaterialRule(),
                new CompositionApplicabilityRule(analyzer, severities), new CompositionMissingRule(analyzer, severities),
                new CompositionReadableRule(analyzer, severities), new CompositionStructureRule(analyzer, severities),
                new CompositionRootRule(analyzer, severities), new CompositionTechnologyRule(analyzer, severities),
                new CompositionCoverageRule(analyzer, severities), new CompositionCapabilityRule(analyzer, severities),
                new CompositionTestPathsRule(analyzer, severities),
                new CompositionEvaluatedTestsRule(analyzer, severities, new GradingSuites()),
                new CompositionStackRule(analyzer, severities),
                new CompositionNestedRootRule(analyzer, severities)));
        validator = new TemplateValidator(rules, CLOCK, analyzer);
    }

    // ---- the manifest is right ---------------------------------------------------------------------------------

    @Test
    void aManifestThatMatchesTheRepositoryRaisesNoCompositionFinding() {
        RepoFixture main = java().file(".tpi/composition.json", manifest(backend("api", "java", ".")));

        TemplateValidationReport report = validate(main, null, true);

        assertThat(codes(report, "CMP-")).isEmpty();
        assertThat(report.composition().status()).isEqualTo(CompositionSummary.PRESENT);
        assertThat(report.composition().componentCount()).isEqualTo(1);
        assertThat(report.composition().coveredProjects()).extracting("root", "technologyId")
                .containsExactly(tuple(".", "java"));
        assertThat(report.composition().uncoveredProjects()).isEmpty();
        assertThat(report.composition().compositionSha256()).hasSize(64);
        assertThat(report.composition().compositionCanonicalSha256()).hasSize(64);
    }

    @Test
    void aChallengeCreatedBeforeCompositionsWithoutManifestGetsOnlyAnInfo() {
        RepoFixture main = java().file("frontend/package.json", "{}").file("api/Api.csproj", CSPROJ);

        TemplateValidationReport report = validate(main, null, false);

        assertThat(codes(report, "CMP-")).containsExactly("CMP-000");
        assertThat(severityOf(report, "CMP-000")).isEqualTo(DiagnosticSeverity.INFO);
        assertThat(report.composition().status()).isEqualTo(CompositionSummary.ABSENT);
    }

    // ---- CMP-001 -----------------------------------------------------------------------------------------------

    @Test
    void severalProjectsWithoutManifestAreReportedForAChallengeWithCompositions() {
        RepoFixture main = java().file("frontend/package.json", "{}").file("api/Api.csproj", CSPROJ);

        TemplateValidationReport report = validate(main, null, true);

        assertThat(codes(report, "CMP-")).containsExactly("CMP-001");
        assertThat(severityOf(report, "CMP-001")).isEqualTo(DiagnosticSeverity.WARN);
    }

    @Test
    void aSingleProjectAtTheRootWithoutManifestIsNotReported() {
        assertThat(codes(validate(java(), null, true), "CMP-")).isEmpty();
    }

    // ---- CMP-002 -----------------------------------------------------------------------------------------------

    @Test
    void aMalformedManifestIsRefusedWithoutRepeatingItsContent() {
        String secret = "do-not-echo-this-value";
        RepoFixture main = java().file(".tpi/composition.json", "{\"composition_version\":2,\"note\":\"" + secret + "\"}");

        TemplateValidationReport report = validate(main, null, true);

        assertThat(severityOf(report, "CMP-002")).isEqualTo(DiagnosticSeverity.ERROR);
        assertThat(only(report, "CMP-002").params()).containsEntry("composition_code", "COMPOSITION_DOCUMENT_INVALID");
        assertThat(json(report)).doesNotContain(secret);
        assertThat(report.composition().status()).isEqualTo(CompositionSummary.INVALID);
    }

    @Test
    void anOversizedManifestAndAManifestThatIsNotUtf8AreRefused() {
        RepoFixture large = java().file(".tpi/composition.json", "x").sized(".tpi/composition.json", 300_000);
        RepoFixture binary = java().bytes(".tpi/composition.json", new byte[] {(byte) 0xC3, (byte) 0x28, 1, 2});

        BlobSource source = (tree, entries, max) -> {
            assertThat(entries).extracting("path").doesNotContain(".tpi/composition.json");
            return large.source().read(tree, entries, max);
        };
        TemplateValidationReport oversized = validator.validate(facts(true), large.main(),
                TemplateTree.absent(TemplateTree.TESTS), new TemplateValidationProperties().limits(), source,
                List.of());
        assertThat(severityOf(oversized, "CMP-002")).isEqualTo(DiagnosticSeverity.ERROR);
        assertThat(only(oversized, "CMP-002").params().get("reason")).contains("larger than");
        assertThat(only(validate(binary, null, true), "CMP-002").params().get("reason")).contains("UTF-8");
    }

    @Test
    void anEvaluationWithUnknownMembersIsRefusedOnTheTestsBranch() {
        RepoFixture main = java().file(".tpi/composition.json", manifest(backend("api", "java", ".")));
        RepoFixture tests = new RepoFixture().file(EVALUATION,
                "{\"composition_version\":2,\"selected_components\":[\"api\"],\"mystery\":true}");

        TemplateDiagnosticView found = view(validate(main, tests, true), "CMP-002");

        assertThat(found.branch()).isEqualTo(TemplateTree.TESTS);
        assertThat(found.path()).isEqualTo(EVALUATION);
    }

    @Test
    void hiddenTestsInsideThePublicManifestAreRefusedByTheParser() {
        String withHidden = manifest(backend("api", "java", ".")).replace("\"tests\" : [ ]",
                "\"tests\" : [ ], \"hidden_tests\" : [ ]");
        RepoFixture main = java().file(".tpi/composition.json", withHidden);

        assertThat(codes(validate(main, null, true), "CMP-")).contains("CMP-002");
    }

    @Test
    void theEvaluationOnThePublicBranchIsPrivateMaterialAlreadyReportedBySup003() {
        RepoFixture main = java().file(EVALUATION, "{}");

        TemplateValidationReport report = validate(main, null, true);

        assertThat(codes(report, "SUP-")).contains("SUP-003");
    }

    // ---- CMP-003 -----------------------------------------------------------------------------------------------

    @Test
    void theStructuralFindingsOfTheCompositionModuleAreMappedOneToOne() {
        RepoFixture main = java().file("web/package.json", "{}")
                .file(".tpi/composition.json", manifest(backend("api", "java", "."), backend("api", "javascript", "web")));

        TemplateValidationReport report = validate(main, null, true);

        TemplateDiagnosticView found = view(report, "CMP-003");
        assertThat(found.params()).containsEntry("composition_code", "COMPONENT_ID_CONFLICT");
        assertThat(found.severity()).isEqualTo(DiagnosticSeverity.WARN);
        assertThat(codes(report, "CMP-004", "CMP-005", "CMP-006")).isEmpty();
    }

    // ---- CMP-004, CMP-005, CMP-011 -----------------------------------------------------------------------------

    @Test
    void aRootThatDoesNotExistIsAnError() {
        RepoFixture main = java().file(".tpi/composition.json", manifest(backend("api", "java", "."),
                backend("worker", "java", "ghost")));

        TemplateDiagnosticView found = view(validate(main, null, true), "CMP-004");

        assertThat(found.path()).isEqualTo("ghost");
        assertThat(found.severity()).isEqualTo(DiagnosticSeverity.ERROR);
        assertThat(found.params()).containsEntry("component_id", "worker");
    }

    @Test
    void aRootWithFilesButNoProjectDescriptorIsAnError() {
        RepoFixture main = java().file("docs/readme.txt", "no project here")
                .file(".tpi/composition.json", manifest(backend("api", "java", "."), backend("docs", "java", "docs")));

        assertThat(view(validate(main, null, true), "CMP-004").path()).isEqualTo("docs");
    }

    @Test
    void aDeclaredTechnologyThatIsNotTheDetectedOneIsAnError() {
        RepoFixture main = new RepoFixture().file("Api.csproj", CSPROJ).file("Program.cs", "class P {}")
                .file(".tpi/composition.json", manifest(backend("api", "java", ".")));

        TemplateDiagnosticView found = view(validate(main, null, true), "CMP-005");

        assertThat(found.severity()).isEqualTo(DiagnosticSeverity.ERROR);
        assertThat(found.params()).containsEntry("declared", "java").containsEntry("detected", "csharp");
    }

    @Test
    void anAngularComponentOverAFolderWithoutAngularJsonIsAnError() {
        RepoFixture main = java().file("web/package.json", "{}")
                .file(".tpi/composition.json", manifest(backend("api", "java", "."), frontend("web", "angular", "web")));

        assertThat(view(validate(main, null, true), "CMP-005").params()).containsEntry("declared", "angular")
                .containsEntry("detected", "javascript");
    }

    @Test
    void aJavaScriptComponentOverATypeScriptProjectRunsAndIsNotReported() {
        RepoFixture main = new RepoFixture().file("package.json", "{}").file("tsconfig.json", "{}")
                .file(".tpi/composition.json", manifest(backend("api", "javascript", ".")));

        assertThat(codes(validate(main, null, true), "CMP-005")).isEmpty();
    }

    @Test
    void aRootInsideAnotherProjectThatHoldsNoProjectOfItsOwnIsReported() {
        RepoFixture main = java().file("web/package.json", "{}").file("web/angular.json", "{}")
                .file("web/src/app/app.component.ts", "export class A {}")
                .file(".tpi/composition.json", manifest(backend("api", "java", "."),
                        frontend("web", "angular", "web/src")));

        TemplateDiagnosticView found = view(validate(main, null, true), "CMP-011");

        assertThat(found.path()).isEqualTo("web/src");
        assertThat(found.params()).containsEntry("inside", "web");
    }

    // ---- CMP-006 -----------------------------------------------------------------------------------------------

    @Test
    void aProjectWithoutComponentIsAWarningAndIsListedAsUncovered() {
        RepoFixture main = java().file("web/package.json", "{}").file("web/angular.json", "{}")
                .file(".tpi/composition.json", manifest(backend("api", "java", ".")));

        TemplateValidationReport report = validate(main, null, true);

        TemplateDiagnosticView found = view(report, "CMP-006");
        assertThat(found.path()).isEqualTo("web");
        assertThat(found.severity()).isEqualTo(DiagnosticSeverity.WARN);
        assertThat(report.composition().uncoveredProjects()).extracting("root").containsExactly("web");
    }

    @Test
    void modulesOfAMavenProjectAndTestProjectsOfASolutionAreNotSeparateProjects() {
        RepoFixture main = java().file("module-a/pom.xml", POM).file("module-b/pom.xml", POM)
                .file(".tpi/composition.json", manifest(backend("api", "java", ".")));
        RepoFixture solution = new RepoFixture().file("Solution.sln", "").file("src/App/App.csproj", CSPROJ)
                .file("tests/App.Tests/App.Tests.csproj", CSPROJ).file("Tests/Other.Tests/Other.Tests.csproj", CSPROJ)
                .file(".tpi/composition.json", manifest(backend("app", "csharp", ".")));

        assertThat(codes(validate(main, null, true), "CMP-")).isEmpty();
        // The facts of the test are Java, so the C# manifest is only compared with the stack (CMP-010).
        assertThat(codes(validate(solution, null, true), "CMP-")).containsExactly("CMP-010");
    }

    @Test
    void componentsAtMavenModuleRootsAreValidBelowAnAggregator() {
        RepoFixture main = new RepoFixture().file("pom.xml", POM)
                .file("services/api/pom.xml", POM).file("services/worker/pom.xml", POM)
                .file("services/api/src/main/java/Api.java", "class Api {}")
                .file("services/worker/src/main/java/Worker.java", "class Worker {}")
                .file(".tpi/composition.json", manifest(backend("api", "java", "services/api"),
                        backend("worker", "java", "services/worker")));

        TemplateValidationReport report = validate(main, null, true);

        assertThat(codes(report, "CMP-004", "CMP-005", "CMP-006", "CMP-011")).isEmpty();
        assertThat(report.composition().uncoveredProjects()).isEmpty();
    }

    // ---- CMP-007 -----------------------------------------------------------------------------------------------

    @Test
    void aCapabilityThisDeploymentCannotRunIsAnUnsupportedError() {
        Component http = component("api", "java", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE, ".",
                List.of());
        RepoFixture main = java().file(".tpi/composition.json", manifest(http));
        TemplateValidationReport report = validate(main, null, true);

        assertThat(capabilities.unavailableReason("java", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE))
                .isPresent();
        TemplateDiagnosticView found = view(report, "CMP-007");
        assertThat(found.severity()).isEqualTo(DiagnosticSeverity.ERROR);
        assertThat(found.params()).containsEntry("component_id", "api")
                .containsEntry("composition_code", "COMPONENT_CAPABILITY_UNAVAILABLE");
        assertThat(found.category()).isEqualTo("UNSUPPORTED");
    }

    // ---- CMP-008, CMP-009 --------------------------------------------------------------------------------------

    @Test
    void aVisibleTestThatDoesNotExistIsNamedAndAHiddenOneIsOnlyCounted() {
        String hiddenPath = "tests/components/api/src/test/java/HiddenSecretTest.java";
        Component api = component("api", "java", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE, ".",
                List.of(new VisibleTest("unit", "test", "src/test/java/ar/edu/utn/visible/Ghost")));
        RepoFixture main = java().file(".tpi/composition.json", manifest(api));
        RepoFixture tests = new RepoFixture().file(EVALUATION, "{\"composition_version\":2,\"selected_components\":"
                + "[\"api\"],\"components\":[{\"component_id\":\"api\",\"hidden_tests\":[{\"id\":\"h1\",\"task\":\"test\","
                + "\"path\":\"" + hiddenPath + "\"}]}]}");

        TemplateValidationReport report = validate(main, tests, true);

        List<TemplateDiagnostic> found = report.diagnostics().stream().filter(d -> "CMP-008".equals(d.code())).toList();
        assertThat(found).extracting(TemplateDiagnostic::branch).containsExactlyInAnyOrder("main", "tests");
        assertThat(found).filteredOn(d -> "main".equals(d.branch())).extracting(TemplateDiagnostic::path)
                .containsExactly("src/test/java/ar/edu/utn/visible/Ghost");
        assertThat(found).filteredOn(d -> "tests".equals(d.branch())).extracting(d -> d.params().get("missing_count"))
                .containsExactly("1");
        assertThat(json(report)).doesNotContain("HiddenSecretTest");
    }

    @Test
    void aSelectedComponentWithoutAnyTestIsAWarning() {
        RepoFixture main = java().file(".tpi/composition.json", manifest(backend("api", "java", ".")));
        RepoFixture tests = new RepoFixture().file(EVALUATION,
                "{\"composition_version\":2,\"selected_components\":[\"api\"],\"components\":[]}");

        TemplateDiagnosticView found = view(validate(main, tests, true), "CMP-009");

        assertThat(found.params()).containsEntry("component_id", "api");
        assertThat(found.severity()).isEqualTo(DiagnosticSeverity.WARN);
    }

    @Test
    void aSelectionOverTheLimitIsReportedByTemplateValidation() {
        RepoFixture main = java().file(".tpi/composition.json", manifest(backend("api-a", "java", "components/api-a"),
                backend("api-b", "java", "components/api-b"), backend("api-c", "java", "components/api-c"),
                backend("api-d", "java", "components/api-d"), backend("api-e", "java", "components/api-e")));
        RepoFixture tests = new RepoFixture().file(EVALUATION, "{\"composition_version\":2,\"selected_components\":"
                + "[\"api-a\",\"api-b\",\"api-c\",\"api-d\",\"api-e\"],\"components\":[]}");

        assertThat(validate(main, tests, true).diagnostics()).extracting(d -> d.params() == null ? null
                : d.params().get("composition_code")).contains("COMPONENT_SELECTION_LIMIT_EXCEEDED");
    }

    @Test
    void aSelectedComponentWithVisibleTestsOnlyIsWarnedOnce() {
        Component api = component("api", "java", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE, ".",
                List.of(new VisibleTest("unit", "test", "src/test/java/ar/edu/utn/visible")));
        RepoFixture main = java().file(".tpi/composition.json", manifest(api));
        RepoFixture tests = new RepoFixture().file(EVALUATION,
                "{\"composition_version\":2,\"selected_components\":[\"api\"],\"components\":[]}");

        TemplateValidationReport report = validate(main, tests, true);

        assertThat(codes(report, "CMP-009")).containsExactly("CMP-009");
        assertThat(view(report, "CMP-009").severity()).isEqualTo(DiagnosticSeverity.WARN);
    }

    @Test
    void aHiddenTestThatNoSuiteScoresIsStillWarningTheComponent() {
        RepoFixture main = java().file(".tpi/composition.json", manifest(backend("api", "java", ".")));
        RepoFixture tests = new RepoFixture().file(EVALUATION, "{\"composition_version\":2,\"selected_components\":"
                + "[\"api\"],\"components\":[{\"component_id\":\"api\",\"hidden_tests\":[{\"id\":\"h1\",\"task\":\"test\","
                + "\"path\":\"tests/components/api/H.java\"}]}]}").file("tests/components/api/H.java", "class H {}")
                .file("tests/grading.yml", "schemaVersion: 1\nprofile: java21-junit\nsuites: []\n");

        TemplateDiagnosticView found = view(validate(main, tests, true), "CMP-009");

        assertThat(found.params()).containsEntry("component_id", "api");
        assertThat(found.severity()).isEqualTo(DiagnosticSeverity.WARN);
    }

    @Test
    void aSuiteThatScoresTheComponentSilencesTheWarningEvenWithHiddenTests() {
        RepoFixture main = java().file(".tpi/composition.json", manifest(backend("api", "java", ".")));
        RepoFixture tests = new RepoFixture().file(EVALUATION, "{\"composition_version\":2,\"selected_components\":"
                + "[\"api\"],\"components\":[{\"component_id\":\"api\",\"hidden_tests\":[{\"id\":\"h1\",\"task\":\"test\","
                + "\"path\":\"tests/components/api/H.java\"}]}]}").file("tests/components/api/H.java", "class H {}")
                .file("tests/grading.yml", "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: unit\n"
                        + "    points: 100\n");

        assertThat(codes(validate(main, tests, true), "CMP-009")).isEmpty();
    }

    @Test
    void anExistingVisibleTestAndAnExistingHiddenTestRaiseNothing() {
        Component api = component("api", "java", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE, ".",
                List.of(new VisibleTest("unit", "test", "src/test/java/ar/edu/utn/visible")));
        RepoFixture main = java().file(".tpi/composition.json", manifest(api));
        RepoFixture tests = new RepoFixture().file(EVALUATION, "{\"composition_version\":2,\"selected_components\":"
                + "[\"api\"],\"components\":[{\"component_id\":\"api\",\"hidden_tests\":[{\"id\":\"h1\",\"task\":\"test\","
                + "\"path\":\"tests/components/api/H.java\"}]}]}").file("tests/components/api/H.java", "class H {}")
                .file("tests/grading.yml", "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: unit\n"
                        + "    points: 100\n");

        assertThat(codes(validate(main, tests, true), "CMP-008", "CMP-009")).isEmpty();
    }

    // ---- CMP-010 -----------------------------------------------------------------------------------------------

    @Test
    void aManifestOfAnotherStackThanTheChallengeDeclaresIsAWarning() {
        RepoFixture main = new RepoFixture().file("Api.csproj", CSPROJ).file("Program.cs", "class P {}")
                .file(".tpi/composition.json", manifest(backend("api", "csharp", ".")));

        TemplateDiagnosticView found = view(validate(main, null, true), "CMP-010");

        assertThat(found.params()).containsEntry("declared_language", "JAVA").containsEntry("manifest_language",
                "CSHARP");
    }

    // ---- the report --------------------------------------------------------------------------------------------

    @Test
    void severitiesAreConfigurableAndTheReportNeverCarriesFileContent() {
        TemplateValidationProperties settings = new TemplateValidationProperties();
        settings.setCompositionSeverity(Map.of("CMP-006", DiagnosticSeverity.ERROR));
        CompositionProperties properties = new CompositionProperties();
        properties.setMaxComponents(6);
        CompositionAnalyzer analyzer = new CompositionAnalyzer(capabilities, properties);
        TemplateValidator strict = new TemplateValidator(List.of(
                new CompositionCoverageRule(analyzer, new CompositionSeverities(settings))), CLOCK, analyzer);
        RepoFixture main = java().file("web/package.json", "{\"private-marker\":\"never-in-a-report\"}")
                .file(".tpi/composition.json", manifest(backend("api", "java", ".")));

        TemplateValidationReport report = strict.validate(facts(true), main.main(), TemplateTree.absent("tests"),
                settings.limits(), main.source(), List.of());

        assertThat(severityOf(report, "CMP-006")).isEqualTo(DiagnosticSeverity.ERROR);
        assertThat(json(report)).doesNotContain("never-in-a-report");
    }

    @Test
    void theApplicabilitySeverityIsConfigurable() {
        TemplateValidationProperties settings = new TemplateValidationProperties();
        settings.setCompositionSeverity(Map.of("CMP-000", DiagnosticSeverity.WARN));
        CompositionProperties properties = new CompositionProperties();
        properties.setMaxComponents(6);
        CompositionAnalyzer analyzer = new CompositionAnalyzer(capabilities, properties);
        TemplateValidator configured = new TemplateValidator(List.of(
                new CompositionApplicabilityRule(analyzer, new CompositionSeverities(settings))), CLOCK, analyzer);

        TemplateValidationReport report = configured.validate(facts(false), java().main(),
                TemplateTree.absent(TemplateTree.TESTS), settings.limits(), java().source(), List.of());

        assertThat(severityOf(report, "CMP-000")).isEqualTo(DiagnosticSeverity.WARN);
    }

    @Test
    void aStoredReportThatPredatesCompositionsStaysReadable() throws Exception {
        String old = "{\"status\":\"VALID\",\"validator_version\":\"1\",\"main_sha\":\"" + "a".repeat(40)
                + "\",\"file_count\":1,\"total_bytes\":1,\"binary_count\":0,\"error_count\":0,\"warning_count\":0,"
                + "\"diagnostics\":[],\"detected_projects\":[],\"validated_at\":\"2026-10-29T12:00:00Z\"}";

        TemplateValidationReport read = new ObjectMapper().findAndRegisterModules()
                .readValue(old, TemplateValidationReport.class);

        assertThat(read.composition()).isNull();
        assertThat(read.validatorVersion()).isEqualTo("1");
        assertThat(TemplateValidator.VERSION).isEqualTo("2");
    }

    // ---- helpers -----------------------------------------------------------------------------------------------

    private RepoFixture java() {
        return new RepoFixture().file("pom.xml", POM).file("README.md", "# Exercise")
                .file("src/main/java/ar/edu/utn/Main.java", "class Main {}")
                .file("src/test/java/ar/edu/utn/visible/SumaTest.java", "class SumaTest {}");
    }

    private TemplateValidationReport validate(RepoFixture main, RepoFixture tests, boolean composed) {
        RepoFixture hidden = tests == null ? new RepoFixture() : tests;
        TemplateTree testsTree = tests == null ? TemplateTree.absent(TemplateTree.TESTS) : hidden.tests();
        BlobSource source = (tree, entries, max) -> (TemplateTree.MAIN.equals(tree.branch()) ? main : hidden).source()
                .read(tree, entries, max);
        return validator.validate(facts(composed), main.main(), testsTree,
                new TemplateValidationProperties().limits(), source, List.of());
    }

    private static TemplateContentFacts facts(boolean composed) {
        return new TemplateContentFacts(ProgrammingLanguage.JAVA, null, FrontendKind.NONE, JavaProjectLayout.INSTANCE,
                "", true, composed);
    }

    private Component backend(String id, String technology, String root) {
        return component(id, technology, ExecutionFunction.BACKEND, ExecutionMode.CONSOLE, root, List.of());
    }

    private Component frontend(String id, String technology, String root) {
        return component(id, technology, ExecutionFunction.FRONTEND, ExecutionMode.BROWSER_DEV_SERVER, root,
                List.of());
    }

    private Component component(String id, String technology, ExecutionFunction function, ExecutionMode mode,
            String root, List<VisibleTest> tests) {
        String runtime = capabilities.capabilities().capabilities().stream()
                .filter(item -> item.technologyId().equals(technology) && item.function().equals(function.name())
                        && item.mode().equals(mode.name()))
                .findFirst().orElseThrow().runtimeRef();
        List<Task> tasks = function == ExecutionFunction.FRONTEND ? List.of(new Task("run", TaskKind.RUN))
                : List.of(new Task("run", TaskKind.RUN), new Task("test", TaskKind.TEST));
        return new Component(id, technology, runtime, function, mode, root, tasks, List.of(), tests, null, null);
    }

    private static String manifest(Component... components) {
        return ComponentScaffoldPlanner.write(new CompositionDocument(CompositionDocument.VERSION,
                TechnologyDefinitions.CATALOG_VERSION, List.of(components)));
    }

    private static List<String> codes(TemplateValidationReport report, String... prefixes) {
        return report.diagnostics().stream().map(TemplateDiagnostic::code)
                .filter(code -> List.of(prefixes).stream().anyMatch(code::startsWith)).distinct().sorted().toList();
    }

    private static DiagnosticSeverity severityOf(TemplateValidationReport report, String code) {
        return only(report, code).severity();
    }

    private static TemplateDiagnostic only(TemplateValidationReport report, String code) {
        List<TemplateDiagnostic> found = report.diagnostics().stream().filter(d -> code.equals(d.code())).toList();
        assertThat(found).as("findings with code " + code).hasSize(1);
        return found.get(0);
    }

    private static TemplateDiagnosticView view(TemplateValidationReport report, String code) {
        TemplateDiagnostic found = report.diagnostics().stream().filter(d -> code.equals(d.code())).findFirst()
                .orElseThrow(() -> new AssertionError("no finding " + code + " in " + codes(report, "")));
        return new TemplateDiagnosticView(found.severity(), found.category().name(), found.branch(), found.path(),
                found.params() == null ? Map.of() : found.params());
    }

    private static String json(TemplateValidationReport report) {
        try {
            return new ObjectMapper().findAndRegisterModules().writeValueAsString(report);
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private record TemplateDiagnosticView(DiagnosticSeverity severity, String category, String branch, String path,
            Map<String, String> params) {
    }
}
