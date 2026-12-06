package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.PinnedComponentTemplateSources;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.ToolchainComponentLayouts;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Draft;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Intent;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinition;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest.TemplateRefExpectation;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Preview of a component: baseline check, capability, pinned template, and never a Git write. */
class ComponentScaffoldServiceTest {

    private static final String MAIN = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);
    private static final String ZERO = "0".repeat(40);
    /** The starter hidden test the preview proposes for a selected Java component named orders. */
    private static final String ORDERS_STARTER =
            "tests/components/orders/src/test/java/ar/edu/utn/hidden/OrdersStarterTest.java";
    private static final String PIN = "adf8a365d58dfd577eb287cebcd34d536cfd3e3f";
    private static final Pattern NOT_SNAKE = Pattern.compile("\"[a-z0-9_]*[A-Z][A-Za-z0-9_]*\"\\s*:");

    private static final List<WorkspaceFile> TEMPLATE = List.of(new WorkspaceFile("frontend/package.json", "{}"),
            new WorkspaceFile("frontend/src/main.ts", "x"));

    private static final List<WorkspaceFile> TEMPLATE_WITH_EXAMPLES = List.of(
            new WorkspaceFile("frontend/package.json", "{}"), new WorkspaceFile("frontend/src/main.ts", "x"),
            new WorkspaceFile("frontend/examples/src/main/java/ExampleController.java",
                    "class ExampleController {}"),
            new WorkspaceFile("frontend/examples/README.md", "example"));

    private final List<String> resolved = new ArrayList<>();
    private final List<String> stackReads = new ArrayList<>();
    private TemplateSource source = TemplateSource.of("Org/base-template-java-angular", PIN, "frontend/");
    private String savedEvaluation;

    private static final String FULL_SELECTION = "{\"composition_version\":2,\"selected_components\":[\"api\"],"
            + "\"components\":[{\"component_id\":\"api\",\"source_root\":\".\",\"hidden_tests\":[]}]}";

    private ComponentScaffoldService service(Baseline baseline, boolean unavailableAngular) {
        return service(baseline, unavailableAngular, TEMPLATE);
    }

    private ComponentScaffoldService service(Baseline baseline, boolean unavailableAngular,
            List<WorkspaceFile> templateFiles) {
        return service(baseline, unavailableAngular, templateFiles, List.of("package.json"), null,
                stackTemplateSource(Map.of(), List.of()));
    }

    private ComponentScaffoldService service(Baseline baseline, boolean unavailableAngular,
            List<WorkspaceFile> templateFiles, WebStackAvailabilityService stackAvailability) {
        return service(baseline, unavailableAngular, templateFiles, List.of("package.json"), stackAvailability,
                stackTemplateSource(Map.of(), List.of()));
    }

    private ComponentScaffoldService service(Baseline baseline, boolean unavailableAngular,
            List<WorkspaceFile> templateFiles, List<String> requiredFiles, WebStackAvailabilityService stackAvailability,
            WebStackTemplateSources stackTemplateSources) {
        String composition = CompositionParserTest.fixture("java-angular-v1-isomorphic.json");
        List<WorkspaceFile> saved = new ArrayList<>(List.of(
                new WorkspaceFile(".tpi/composition.json", composition), new WorkspaceFile("pom.xml", "<project/>")));
        if (savedEvaluation != null) {
            saved.add(new WorkspaceFile("tests/composition-evaluation.json", savedEvaluation));
        }
        CanonicalTemplate template = new CanonicalTemplate(baseline, saved);
        CompositionLimits limits = new CompositionLimits(6);
        java.util.function.Function<TechnologyDefinition, Optional<String>> reason = definition ->
                unavailableAngular && definition.id().equals("angular") ? Optional.of("not configured here")
                        : Optional.empty();
        CompositionCapabilityService capabilities = stackAvailability == null
                ? new CompositionCapabilityService(reason, limits)
                : new CompositionCapabilityService(reason, limits, definition -> true, stackAvailability);
        ComponentTemplateSources sources = new ComponentTemplateSources() {
            @Override
            public TemplateSource resolve(String technologyId, ar.edu.utn.frc.tup.p4.enums.ExecutionFunction function,
                    ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage backendLanguage) {
                resolved.add(technologyId + "/" + function);
                return source;
            }

            @Override
            public List<WorkspaceFile> read(TemplateSource verified, UUID organizationId) {
                return templateFiles;
            }
        };
        return new ComponentScaffoldService((challengeId, professorId) -> template, capabilities, sources,
                stackTemplateSources, (technologyId, function) -> requiredFiles,
                new ComponentScaffoldPlanner(limits),
                javaChallenges());
    }

    // The challenges are written in Java, so a Java backend added to them runs with the profile of the job.
    private static ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository javaChallenges() {
        ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository challenges =
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository.class);
        org.mockito.Mockito.when(challenges.findByIdWithCatalog(org.mockito.ArgumentMatchers.any()))
                .thenReturn(Optional.of(ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity.builder()
                        .challengeType(ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity.builder()
                                .profile(ar.edu.utn.frc.tup.p4.entities.ProfileEntity.builder()
                                        .language(ar.edu.utn.frc.tup.p4.entities.LanguageEntity.builder()
                                                .name("JAVA").build()).build()).build()).build()));
        return challenges;
    }

    private static Baseline fresh() {
        return new Baseline(UUID.fromString("00000000-0000-0000-0000-000000000001"), MAIN, TESTS);
    }

    private static List<TemplateRefExpectation> refs(String main, String tests) {
        return List.of(new TemplateRefExpectation("refs/heads/main", main),
                new TemplateRefExpectation("refs/heads/tests", tests));
    }

    private static ScaffoldPreviewRequest request(List<TemplateRefExpectation> expected, Draft draft) {
        return new ScaffoldPreviewRequest(expected, new Intent("angular", "FRONTEND", "web-2", "components/web-2"),
                draft);
    }

    private static ScaffoldPreviewRequest request(List<TemplateRefExpectation> expected, Draft draft,
            boolean includeExamples) {
        return new ScaffoldPreviewRequest(expected, new Intent("angular", "FRONTEND", "web-2",
                "components/web-2"), draft, includeExamples);
    }

    private static List<String> codes(ScaffoldPreviewResponse response) {
        return response.diagnostics().stream().map(item -> item.code()).toList();
    }

    @Test
    void aFreshBaselineYieldsProposedFilesAndTheTemplateItCameFrom() throws Exception {
        ScaffoldPreviewResponse response = service(fresh(), false).preview("c1", "p1",
                request(refs(MAIN, TESTS), null));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "tests/composition-evaluation.json", "components/web-2/package.json", "components/web-2/src/main.ts",
                "components/api/pom.xml");
        assertThat(response.templateSource().repository()).isEqualTo("Org/base-template-java-angular");
        assertThat(response.templateSource().commitSha()).isEqualTo(PIN);
        assertThat(response.baseline().mainSha()).isEqualTo(MAIN);
        assertThat(response.proposedDeletedPaths()).containsExactly("pom.xml");
        assertThat(NOT_SNAKE.matcher(new ObjectMapper().writeValueAsString(response)).find()).isFalse();
    }

    @Test
    void aJavaBackendWithTheCanonicalUnpinnedGlobalSourceProposesOnlyPublicFiles() {
        String repository = "Plataforma-Unificada-TPI/base-template";
        String commit = "86517c153624b40b74d6f91773aeaa607a5d26ea";
        List<String> reads = new ArrayList<>();
        PinnedComponentTemplateSources templates = new PinnedComponentTemplateSources(
                new BaseTemplateResolver(ToolchainProperties.none()), repository, "",
                (repo, sha, organizationId) -> {
                    reads.add(repo + "@" + sha);
                    return List.of(new WorkspaceFile("pom.xml", "<project/>"),
                            new WorkspaceFile("README.md", "# Java challenge"),
                            new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                            new WorkspaceFile("tests/grading.yml", "private"),
                            new WorkspaceFile(".tpi/private.json", "private"));
                });
        CompositionLimits limits = new CompositionLimits(6);
        CanonicalTemplate template = new CanonicalTemplate(fresh(), List.of(new WorkspaceFile(
                ".tpi/composition.json", CompositionParserTest.fixture("java-angular-v1-isomorphic.json"))));
        ComponentScaffoldService javaService = new ComponentScaffoldService((id, professor) -> template,
                new CompositionCapabilityService(definition -> Optional.empty(), limits), templates,
                stackTemplateSource(Map.of(), List.of()),
                (technology, function) -> List.of("pom.xml", "README.md", "src/main/java/ar/edu/utn/Main.java"),
                new ComponentScaffoldPlanner(limits),
                javaChallenges());

        ScaffoldPreviewResponse response = javaService.preview("c1", "p1", new ScaffoldPreviewRequest(
                refs(MAIN, TESTS), new Intent("java", "BACKEND", "java-backend-2", "api-2"), null));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.proposedDeletedPaths()).isEmpty();
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "tests/composition-evaluation.json",
                "api-2/README.md", "api-2/pom.xml", "api-2/src/main/java/ar/edu/utn/Main.java",
                "tests/components/java-backend-2/src/test/java/ar/edu/utn/hidden/JavaBackend2StarterTest.java");
        assertThat(response.templateSource().commitSha()).isEqualTo(commit);
        assertThat(reads).containsExactly(repository + "@" + commit);
    }

    @Test
    void aStaleBaselineIsRefusedBeforeTheTemplateIsEvenResolved() {
        ScaffoldPreviewResponse response = service(fresh(), false).preview("c1", "p1",
                request(refs("c".repeat(40), TESTS), null));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(codes(response)).containsExactly("BASELINE_STALE");
        assertThat(response.diagnostics().get(0).repairable()).isTrue();
        assertThat(response.proposedFiles()).isEmpty();
        assertThat(resolved).isEmpty();
    }

    @Test
    void expectedRefsAreMandatoryLikeInTheSave() {
        assertThat(codes(service(fresh(), false).preview("c1", "p1", request(null, null))))
                .containsExactly("EXPECTED_REFS_REQUIRED");
        assertThat(codes(service(fresh(), false).preview("c1", "p1",
                request(List.of(new TemplateRefExpectation("refs/heads/main", MAIN)), null))))
                .containsExactly("EXPECTED_REFS_REQUIRED");
    }

    @Test
    void anAbsentBranchIsExpectedWithTheZeroShaExactlyAsTheSaveDoes() {
        Baseline noTests = new Baseline(null, MAIN, null);

        assertThat(service(noTests, false).preview("c1", "p1", request(refs(MAIN, ZERO), null)).status())
                .isEqualTo("PROPOSED");
        assertThat(codes(service(noTests, false).preview("c1", "p1", request(refs(MAIN, TESTS), null))))
                .containsExactly("BASELINE_STALE");
    }

    @Test
    void aTemplateThatIsNotASavedRevisionCannotBeScaffoldedAgainst() {
        ScaffoldPreviewResponse response = service(null, false).preview("c1", "p1",
                request(refs(MAIN, TESTS), null));

        assertThat(codes(response)).containsExactly("BASELINE_UNAVAILABLE");
        assertThat(response.diagnostics().get(0).repairable()).isFalse();
    }

    @Test
    void aTechnologyThisDeploymentCannotRunIsReportedWithItsReason() {
        ScaffoldPreviewResponse response = service(fresh(), true).preview("c1", "p1",
                request(refs(MAIN, TESTS), null));

        assertThat(codes(response)).containsExactly("COMPONENT_CAPABILITY_UNAVAILABLE");
        assertThat(response.diagnostics().get(0).message()).isEqualTo("not configured here");
        assertThat(response.diagnostics().get(0).field()).isEqualTo("technology_id");
        assertThat(resolved).isEmpty();
    }

    @Test
    void anUnknownTechnologyOrFunctionIsUnsupported() {
        ComponentScaffoldService service = service(fresh(), false);

        assertThat(codes(service.preview("c1", "p1", new ScaffoldPreviewRequest(refs(MAIN, TESTS),
                new Intent("cobol", "BACKEND", "svc", "components/svc"), null)))).containsExactly("FUNCTION_UNSUPPORTED");
        assertThat(codes(service.preview("c1", "p1", new ScaffoldPreviewRequest(refs(MAIN, TESTS),
                new Intent("angular", "SIDEWAYS", "svc", "components/svc"), null))))
                .containsExactly("FUNCTION_UNSUPPORTED");
    }

    @Test
    void aComponentCannotBeAddedWithAStaticFrontend() {
        ScaffoldPreviewResponse response = service(fresh(), false).preview("c1", "p1",
                new ScaffoldPreviewRequest(refs(MAIN, TESTS),
                        new Intent("static", "FRONTEND", "web", "components/web"), null));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(codes(response)).containsExactly("FUNCTION_UNSUPPORTED");
        assertThat(response.proposedFiles()).isEmpty();
    }

    @Test
    void anUnpinnedTemplateIsRejectedWithoutAdvertisingASource() {
        source = TemplateSource.unavailable("TEMPLATE_PIN_MISSING", "Org/x is not pinned");

        ScaffoldPreviewResponse response = service(fresh(), false).preview("c1", "p1",
                request(refs(MAIN, TESTS), null));

        assertThat(codes(response)).containsExactly("TEMPLATE_PIN_MISSING");
        assertThat(response.templateSource()).isNull();
        assertThat(response.proposedFiles()).isEmpty();
    }

    @Test
    void theDraftWinsOverTheSavedStateForCompositionAndPaths() {
        Draft draft = new Draft(null, null, List.of(".tpi/composition.json", "components/web-2/package.json"));

        ScaffoldPreviewResponse response = service(fresh(), false).preview("c1", "p1",
                request(refs(MAIN, TESTS), draft));

        assertThat(codes(response)).containsExactly("ROOT_PATH_CONFLICT");
    }

    @Test
    void aComponentAddedWithExamplesGetsThemAtTheirStrippedPaths() {
        ScaffoldPreviewResponse without = service(fresh(), false, TEMPLATE_WITH_EXAMPLES).preview("c1", "p1",
                request(refs(MAIN, TESTS), null, false));
        ScaffoldPreviewResponse response = service(fresh(), false, TEMPLATE_WITH_EXAMPLES).preview("c1", "p1",
                request(refs(MAIN, TESTS), null, true));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "tests/composition-evaluation.json",
                "components/web-2/README.md", "components/web-2/package.json",
                "components/web-2/src/main.ts", "components/web-2/src/main/java/ExampleController.java",
                "components/api/pom.xml");
        assertThat(response.proposedFiles()).extracting(file -> file.path())
                .noneMatch(path -> path.contains("/examples/"));
        assertThat(response.proposedFiles().stream()
                .filter(file -> file.path().endsWith("ExampleController.java"))
                .map(file -> file.content())).containsExactly("class ExampleController {}");
        assertThat(response.proposedFiles().get(0).content()).isEqualTo(without.proposedFiles().get(0).content());
    }

    @Test
    void withoutTheFlagTheComponentGetsExactlyTheFilesItGetsToday() {
        ScaffoldPreviewResponse withExampleTemplate = service(fresh(), false, TEMPLATE_WITH_EXAMPLES)
                .preview("c1", "p1", request(refs(MAIN, TESTS), null, false));
        ScaffoldPreviewResponse withoutExampleTemplate = service(fresh(), false)
                .preview("c1", "p1", request(refs(MAIN, TESTS), null));

        assertThat(withExampleTemplate.status()).isEqualTo("PROPOSED");
        assertThat(withExampleTemplate.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "tests/composition-evaluation.json",
                "components/web-2/package.json", "components/web-2/src/main.ts",
                "components/api/pom.xml");
        assertThat(withExampleTemplate.proposedFiles()).isEqualTo(withoutExampleTemplate.proposedFiles());
    }

    @Test
    void aTemplateWithoutExamplesIsAcceptedWithTheFlagOnAndAddsNothing() {
        ScaffoldPreviewResponse response = service(fresh(), false).preview("c1", "p1",
                request(refs(MAIN, TESTS), null, true));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "tests/composition-evaluation.json",
                "components/web-2/package.json", "components/web-2/src/main.ts",
                "components/api/pom.xml");
    }

    @Test
    void anExampleThatCollidesWithTheDraftIsRefusedWithPathExistsAndNeverOverwritten() {
        String legacy = CompositionParserTest.fixture("java-angular-v1-isomorphic.json")
                .replace("\"root\": \".\"", "\"root\": \"legacy\"");
        assertThat(legacy).isNotEqualTo(CompositionParserTest.fixture("java-angular-v1-isomorphic.json"));
        Draft draft = new Draft(legacy, null, List.of("src/main/java/ExampleController.java"));

        ScaffoldPreviewResponse response = service(fresh(), false, TEMPLATE_WITH_EXAMPLES).preview("c1", "p1",
                new ScaffoldPreviewRequest(refs(MAIN, TESTS), new Intent("angular", "FRONTEND", "web-2", "."),
                        draft, true));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(codes(response)).containsExactly("PATH_EXISTS");
        assertThat(response.proposedFiles()).isEmpty();
    }

    private static WebStackAvailabilityService stacks(Map<String, WebStackSettings> settings) {
        return new WebStackAvailabilityService(WebStackAvailabilityServiceTestSupport::contract,
                definition -> Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get);
    }

    private WebStackTemplateSources stackTemplateSource(Map<String, WebStackSettings> settings,
            List<WorkspaceFile> files) {
        return new WebStackTemplateSources(settings::get, (repository, commit, organizationId) -> {
            stackReads.add(repository + "@" + commit);
            return files;
        });
    }

    private static Map<String, WebStackSettings> springOn() {
        return Map.of("spring-boot", new WebStackSettings(true, "java21-spring", "org/t", PIN));
    }

    private static final String STACK_PIN = "0123456789abcdef0123456789abcdef01234567";

    private static final List<WorkspaceFile> STACK_TEMPLATE = List.of(new WorkspaceFile("pom.xml", "<project/>"),
            new WorkspaceFile("src/main/java/ar/edu/utn/App.java", "class App {}"),
            new WorkspaceFile("tests/HiddenGradingTest.java", "class Hidden {}"),
            new WorkspaceFile("grading.yml", "schemaVersion: 1"));

    private static final List<WorkspaceFile> STACK_TEMPLATE_WITH_EXAMPLES = List.of(
            new WorkspaceFile("pom.xml", "<project/>"),
            new WorkspaceFile("src/main/java/ar/edu/utn/App.java", "class App {}"),
            new WorkspaceFile("examples/src/main/java/ExampleController.java", "class ExampleController {}"),
            new WorkspaceFile("examples/README.md", "example"));

    private static Map<String, WebStackSettings> springPinned() {
        return Map.of("spring-boot", new WebStackSettings(true, "java21-spring", "Org/spring-boot-template",
                STACK_PIN));
    }

    private static Map<String, WebStackSettings> aspnetPinned() {
        return Map.of("aspnet-core", new WebStackSettings(true, "dotnet10-mstest", "Org/aspnet-core-template",
                STACK_PIN));
    }

    /** The project of the ASP.NET Core stack template: its descriptor, its entry point and its lock files. */
    private static final List<WorkspaceFile> ASPNET_STACK_TEMPLATE = List.of(
            new WorkspaceFile("src/Exercise/Exercise.csproj", "<Project Sdk=\"Microsoft.NET.Sdk.Web\"/>"),
            new WorkspaceFile("src/Exercise/Program.cs", "var app = WebApplication.CreateBuilder(args).Build();"),
            new WorkspaceFile("README.md", "# ASP.NET Core"),
            new WorkspaceFile("NuGet.Config", "<configuration/>"),
            new WorkspaceFile("global.json", "{\"sdk\": {\"version\": \"10.0.100\"}}"),
            new WorkspaceFile("tests/visible/VisibleTests.csproj", "<Project Sdk=\"Microsoft.NET.Sdk\"/>"));

    private ComponentScaffoldService service(Baseline baseline, List<WorkspaceFile> templateFiles,
            List<String> requiredFiles, Map<String, WebStackSettings> stackSettings,
            List<WorkspaceFile> stackTemplateFiles) {
        return service(baseline, false, templateFiles, requiredFiles, stacks(stackSettings),
                stackTemplateSource(stackSettings, stackTemplateFiles));
    }

    private ComponentScaffoldService stackService(List<WorkspaceFile> stackTemplateFiles,
            List<String> requiredFiles) {
        return service(fresh(), TEMPLATE, requiredFiles, springPinned(), stackTemplateFiles);
    }

    @Test
    void aComponentThatPicksAStackIsProposedFromThePinnedTemplateOfThatStack() {
        ScaffoldPreviewResponse response = stackService(STACK_TEMPLATE, List.of("pom.xml"))
                .preview("c1", "p1", stackedRequest("spring-boot"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "tests/composition-evaluation.json",
                "components/orders/pom.xml",
                "components/orders/src/main/java/ar/edu/utn/App.java",
                "components/api/pom.xml", ORDERS_STARTER);
        assertThat(response.proposedFiles().get(2).content()).isEqualTo("<project/>");
        assertThat(response.templateSource().repository()).isEqualTo("Org/spring-boot-template");
        assertThat(response.templateSource().commitSha()).isEqualTo(STACK_PIN);
        assertThat(resolved).isEmpty();
        assertThat(stackReads).containsExactly("Org/spring-boot-template@" + STACK_PIN);
    }

    @Test
    void theExamplesOfTheStackTemplateAreProposedAtTheirStrippedPathsOnlyWithTheFlag() {
        ScaffoldPreviewResponse without = stackService(STACK_TEMPLATE_WITH_EXAMPLES, List.of("pom.xml"))
                .preview("c1", "p1", stackedRequest("spring-boot"));
        ScaffoldPreviewResponse with = stackService(STACK_TEMPLATE_WITH_EXAMPLES, List.of("pom.xml"))
                .preview("c1", "p1", new ScaffoldPreviewRequest(refs(MAIN, TESTS),
                        new Intent("java", "BACKEND", "orders", "orders"), null, true, "spring-boot"));

        assertThat(without.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "tests/composition-evaluation.json",
                "components/orders/pom.xml",
                "components/orders/src/main/java/ar/edu/utn/App.java",
                "components/api/pom.xml", ORDERS_STARTER);
        assertThat(with.status()).isEqualTo("PROPOSED");
        assertThat(with.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "tests/composition-evaluation.json",
                "components/orders/README.md", "components/orders/pom.xml",
                "components/orders/src/main/java/ExampleController.java",
                "components/orders/src/main/java/ar/edu/utn/App.java",
                "components/api/pom.xml", ORDERS_STARTER);
        assertThat(with.proposedFiles()).extracting(file -> file.path())
                .noneMatch(path -> path.contains("/examples/"));
        assertThat(with.proposedFiles().stream()
                .filter(file -> file.path().endsWith("ExampleController.java"))
                .map(file -> file.content())).containsExactly("class ExampleController {}");
    }

    @Test
    void withoutAStackIdTheProposalIsExactlyTheTechnologyOneAndNoStackTemplateIsRead() {
        ScaffoldPreviewResponse response = service(fresh(), TEMPLATE, List.of("package.json"), springPinned(),
                STACK_TEMPLATE).preview("c1", "p1", request(refs(MAIN, TESTS), null));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "tests/composition-evaluation.json",
                "components/web-2/package.json", "components/web-2/src/main.ts",
                "components/api/pom.xml");
        assertThat(response.proposedFiles().get(2).content()).isEqualTo("{}");
        assertThat(response.proposedFiles().get(3).content()).isEqualTo("x");
        assertThat(response.templateSource().repository()).isEqualTo("Org/base-template-java-angular");
        assertThat(response.templateSource().commitSha()).isEqualTo(PIN);
        assertThat(resolved).containsExactly("angular/FRONTEND");
        assertThat(stackReads).isEmpty();
    }

    @Test
    void aStackWithoutACompletePinIsRefusedOnTheStackFieldInsteadOfProposingTechnologyFiles() {
        Map<String, WebStackSettings> unpinned = Map.of("spring-boot", new WebStackSettings(true,
                "java21-spring", "Org/spring-boot-template", null));

        ScaffoldPreviewResponse response = service(fresh(), TEMPLATE, List.of("pom.xml"), unpinned, STACK_TEMPLATE)
                .preview("c1", "p1", stackedRequest("spring-boot"));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(codes(response)).containsExactly("STACK_UNAVAILABLE");
        assertThat(response.diagnostics().get(0).repairable()).isFalse();
        assertThat(response.diagnostics().get(0).field()).isEqualTo("stack_id");
        assertThat(response.diagnostics().get(0).message()).contains("TEMPLATE_PIN_MISSING");
        assertThat(response.proposedFiles()).isEmpty();
        assertThat(stackReads).isEmpty();
    }

    @Test
    void aStackTemplateThatDoesNotFitTheComponentIsRefusedOnTheStackField() {
        ScaffoldPreviewResponse response = stackService(
                List.of(new WorkspaceFile("README.md", "# spring boot")), List.of("pom.xml"))
                .preview("c1", "p1", stackedRequest("spring-boot"));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(codes(response)).containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
        assertThat(response.diagnostics().get(0).field()).isEqualTo("stack_id");
        assertThat(response.diagnostics().get(0).message()).contains("pom.xml");
        assertThat(response.proposedFiles()).isEmpty();
    }

    @Test
    void aStackTemplateWithoutPublicFilesIsRefusedInsteadOfProposingOnlyTheComposition() {
        ScaffoldPreviewResponse response = stackService(List.of(new WorkspaceFile("tests/HiddenGradingTest.java",
                "class Hidden {}")), List.of()).preview("c1", "p1", stackedRequest("spring-boot"));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(codes(response)).containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
        assertThat(response.diagnostics().get(0).field()).isEqualTo("stack_id");
        assertThat(response.proposedFiles()).isEmpty();
    }

    private static ScaffoldPreviewRequest stackedRequest(String stackId) {
        return new ScaffoldPreviewRequest(refs(MAIN, TESTS),
                new Intent("java", "BACKEND", "orders", "orders"), null, false, stackId);
    }

    /**
     * The service of a deployment whose layouts are the ones the toolchains declare, so the required files come
     * from the exercise layout of the technology instead of a stub.
     */
    private ComponentScaffoldService toolchainService(List<WorkspaceFile> technologyFiles) {
        return toolchainService(technologyFiles, Map.of(), List.of());
    }

    /**
     * The service of a deployment whose layouts are the ones the toolchains declare and whose stacks are pinned.
     */
    private ComponentScaffoldService toolchainService(List<WorkspaceFile> technologyFiles,
            Map<String, WebStackSettings> stackSettings, List<WorkspaceFile> stackTemplateFiles) {
        String composition = CompositionParserTest.fixture("java-angular-v1-isomorphic.json");
        CanonicalTemplate template = new CanonicalTemplate(fresh(), List.of(
                new WorkspaceFile(".tpi/composition.json", composition)));
        CompositionLimits limits = new CompositionLimits(6);
        ComponentTemplateSources sources = new ComponentTemplateSources() {
            @Override
            public TemplateSource resolve(String technologyId, ar.edu.utn.frc.tup.p4.enums.ExecutionFunction function,
                    ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage backendLanguage) {
                return TemplateSource.of("Org/base-template-dotnet", PIN, "");
            }

            @Override
            public List<WorkspaceFile> read(TemplateSource verified, UUID organizationId) {
                return technologyFiles;
            }
        };
        return new ComponentScaffoldService((challengeId, professorId) -> template,
                new CompositionCapabilityService(definition -> Optional.empty(), limits, definition -> true,
                        stacks(stackSettings)), sources, stackTemplateSource(stackSettings, stackTemplateFiles),
                new ToolchainComponentLayouts(), new ComponentScaffoldPlanner(limits),
                javaChallenges());
    }

    @Test
    void aTechnologyTemplateThatContributesNoPublicFileIsAnUnavailableSourceNotALayoutProblem() {
        ComponentScaffoldService service = toolchainService(List.of(
                new WorkspaceFile("tests/HiddenTests.cs", "class Hidden {}"),
                new WorkspaceFile("grading.yml", "schemaVersion: 1")));

        ScaffoldPreviewResponse response = service.preview("c1", "p1", new ScaffoldPreviewRequest(refs(MAIN, TESTS),
                new Intent("csharp", "BACKEND", "svc", "components/svc"), null));

        assertThat(response.status()).isEqualTo("REJECTED");
        // The reported payload listed every exercise slot of the technology; that is the symptom this replaces.
        assertThat(response.diagnostics().get(0).message()).doesNotContain("src/Exercise/Solution.cs")
                .doesNotContain("visible/packages.lock.json");
        assertThat(codes(response)).containsExactly("TEMPLATE_SOURCE_UNAVAILABLE");
        assertThat(response.diagnostics().get(0).field()).isEqualTo("technology_id");
        assertThat(response.diagnostics().get(0).message()).contains("Org/base-template-dotnet");
        assertThat(response.diagnostics().get(0).repairable()).isFalse();
        assertThat(response.proposedFiles()).isEmpty();
    }

    @Test
    void aSpringBootComponentIsProposedFromThePinnedStackTemplateWithoutTheExerciseMainSource() {
        ScaffoldPreviewResponse response = toolchainService(TEMPLATE, springPinned(), STACK_TEMPLATE)
                .preview("c1", "p1", new ScaffoldPreviewRequest(refs(MAIN, TESTS),
                        new Intent("java", "BACKEND", "orders", "orders"), null, false, "spring-boot"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "tests/composition-evaluation.json",
                "components/orders/pom.xml",
                "components/orders/src/main/java/ar/edu/utn/App.java", ORDERS_STARTER);
        assertThat(response.proposedFiles()).extracting(file -> file.path())
                .noneMatch(path -> path.endsWith("/Main.java"));
    }

    @Test
    void anAspNetCoreComponentIsProposedFromThePinnedStackTemplateWithoutTheExerciseSlots() {
        ScaffoldPreviewResponse response = toolchainService(TEMPLATE, aspnetPinned(), ASPNET_STACK_TEMPLATE)
                .preview("c1", "p1", new ScaffoldPreviewRequest(refs(MAIN, TESTS),
                        new Intent("csharp", "BACKEND", "orders", "orders"), null, false, "aspnet-core"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "tests/composition-evaluation.json",
                "components/orders/NuGet.Config", "components/orders/README.md",
                "components/orders/global.json", "components/orders/src/Exercise/Exercise.csproj",
                "components/orders/src/Exercise/Program.cs", "tests/components/orders/hidden/OrdersStarterTests.cs",
                "tests/components/orders/hidden/HiddenTests.csproj",
                "tests/components/orders/hidden/packages.lock.json");
        assertThat(response.proposedFiles()).extracting(file -> file.path())
                .noneMatch(path -> path.startsWith("components/orders/visible/"));
    }

    /** The seven public slots of a C# exercise project, as the toolchain layout declares them. */
    private static final List<String> EXERCISE_SLOTS = List.of("src/Exercise/Exercise.csproj", "src/Exercise/Solution.cs",
            "global.json", "NuGet.Config", "src/Exercise/packages.lock.json", "visible/VisibleTests.csproj",
            "visible/packages.lock.json");

    @Test
    void aComponentWithoutAStackIsStillJudgedByTheExerciseLayoutOfItsTechnology() {
        ScaffoldPreviewResponse response = toolchainService(List.of(
                new WorkspaceFile("src/Exercise/Program.cs", "var app = WebApplication.CreateBuilder(args).Build();"),
                new WorkspaceFile("README.md", "# ASP.NET Core")), aspnetPinned(), ASPNET_STACK_TEMPLATE)
                .preview("c1", "p1", new ScaffoldPreviewRequest(refs(MAIN, TESTS),
                        new Intent("csharp", "BACKEND", "svc", "components/svc"), null));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(codes(response)).containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
        assertThat(response.diagnostics().get(0).field()).isEqualTo("technology_id");
        assertThat(response.diagnostics().get(0).repairable()).isFalse();
        assertThat(response.diagnostics().get(0).message()).isEqualTo("The pinned template lacks required files: "
                + String.join(", ", EXERCISE_SLOTS));
        assertThat(response.proposedFiles()).isEmpty();
        assertThat(response.templateSource().repository()).isEqualTo("Org/base-template-dotnet");
    }

    @Test
    void aComponentWithoutAStackIsProposedFromItsExerciseTemplateExactlyAsBefore() {
        List<WorkspaceFile> exercise = List.of(
                new WorkspaceFile("src/Exercise/Exercise.csproj", "<Project Sdk=\"Microsoft.NET.Sdk\"/>"),
                new WorkspaceFile("src/Exercise/Solution.cs", "class Solution {}"),
                new WorkspaceFile("global.json", "{\"sdk\": {\"version\": \"10.0.100\"}}"),
                new WorkspaceFile("NuGet.Config", "<configuration/>"),
                new WorkspaceFile("src/Exercise/packages.lock.json", "{}"),
                new WorkspaceFile("visible/VisibleTests.csproj", "<Project Sdk=\"Microsoft.NET.Sdk\"/>"),
                new WorkspaceFile("visible/packages.lock.json", "{}"));

        ScaffoldPreviewResponse response = toolchainService(exercise).preview("c1", "p1",
                new ScaffoldPreviewRequest(refs(MAIN, TESTS),
                        new Intent("csharp", "BACKEND", "svc", "components/svc"), null));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "tests/composition-evaluation.json",
                "components/svc/NuGet.Config", "components/svc/global.json",
                "components/svc/src/Exercise/Exercise.csproj", "components/svc/src/Exercise/Solution.cs",
                "components/svc/src/Exercise/packages.lock.json", "components/svc/visible/VisibleTests.csproj",
                "components/svc/visible/packages.lock.json", "tests/components/svc/hidden/SvcStarterTests.cs",
                "tests/components/svc/hidden/HiddenTests.csproj", "tests/components/svc/hidden/packages.lock.json");
    }

    @Test
    void aStackTemplateWithoutItsProjectDescriptorIsRefusedNamingTheDescriptor() {
        List<WorkspaceFile> withoutDescriptor = List.of(
                new WorkspaceFile("src/Exercise/Program.cs", "var app = WebApplication.CreateBuilder(args).Build();"),
                new WorkspaceFile("README.md", "# ASP.NET Core"));

        ScaffoldPreviewResponse response = toolchainService(TEMPLATE, aspnetPinned(), withoutDescriptor)
                .preview("c1", "p1", new ScaffoldPreviewRequest(refs(MAIN, TESTS),
                        new Intent("csharp", "BACKEND", "orders", "orders"), null, false, "aspnet-core"));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(codes(response)).containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
        assertThat(response.diagnostics().get(0).field()).isEqualTo("stack_id");
        assertThat(response.diagnostics().get(0).message()).contains("src/Exercise/Exercise.csproj");
        assertThat(response.proposedFiles()).isEmpty();
    }

    @Test
    void aRequestThatPicksAStackProposesTheComponentWithThatStack() {
        ScaffoldPreviewResponse response = stackService(STACK_TEMPLATE, List.of("pom.xml"))
                .preview("c1", "p1", stackedRequest("spring-boot"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "tests/composition-evaluation.json",
                "components/orders/pom.xml",
                "components/orders/src/main/java/ar/edu/utn/App.java",
                "components/api/pom.xml", ORDERS_STARTER);
        assertThat(response.proposedFiles().get(0).content())
                .contains("\"stack_id\" : \"spring-boot\"")
                .contains("\"mode\" : \"HTTP_SERVICE\"")
                .contains("\"root\" : \"components/orders\"");
    }

    @Test
    void withoutAStackIdTheComponentNamesNoStackExactlyAsToday() {
        ScaffoldPreviewResponse response = service(fresh(), false, TEMPLATE, stacks(springOn()))
                .preview("c1", "p1", new ScaffoldPreviewRequest(refs(MAIN, TESTS),
                        new Intent("java", "BACKEND", "orders", "orders"), null));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.proposedFiles().get(0).content())
                .contains("\"mode\" : \"CONSOLE\"")
                .contains("\"root\" : \"orders\"")
                .doesNotContain("stack_id");
    }

    @Test
    void aStackThisDeploymentDoesNotRunIsRefusedAndNothingIsProposed() {
        ScaffoldPreviewResponse off = service(fresh(), false, TEMPLATE, stacks(Map.of()))
                .preview("c1", "p1", stackedRequest("spring-boot"));
        ScaffoldPreviewResponse unknown = service(fresh(), false, TEMPLATE, stacks(springOn()))
                .preview("c1", "p1", stackedRequest("quarkus"));
        ScaffoldPreviewResponse legacy = service(fresh(), false, TEMPLATE, stacks(springOn()))
                .preview("c1", "p1", stackedRequest("java-console"));

        assertThat(off.status()).isEqualTo("REJECTED");
        assertThat(codes(off)).containsExactly("STACK_UNAVAILABLE");
        assertThat(off.diagnostics().get(0).message()).contains("STACK_NOT_ENABLED");
        assertThat(off.diagnostics().get(0).field()).isEqualTo("stack_id");
        assertThat(off.diagnostics().get(0).repairable()).isFalse();
        assertThat(off.proposedFiles()).isEmpty();
        assertThat(codes(unknown)).containsExactly("STACK_ID_UNKNOWN");
        assertThat(unknown.diagnostics().get(0).repairable()).isTrue();
        assertThat(unknown.proposedFiles()).isEmpty();
        assertThat(codes(legacy)).as("a legacy console stack is a valid stack id, it only has no template")
                .containsExactly("TEMPLATE_SOURCE_UNAVAILABLE");
        assertThat(legacy.diagnostics().get(0).repairable()).isFalse();
        assertThat(legacy.proposedFiles()).isEmpty();
    }

    @Test
    void aStackThatContradictsTheTechnologyIsRefusedAndNothingIsProposed() {
        ScaffoldPreviewResponse response = service(fresh(), false, TEMPLATE, stacks(springOn()))
                .preview("c1", "p1", new ScaffoldPreviewRequest(refs(MAIN, TESTS),
                        new Intent("csharp", "BACKEND", "orders", "orders"), null, false, "spring-boot"));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(codes(response)).containsExactly("STACK_TECHNOLOGY_MISMATCH");
        assertThat(response.diagnostics().get(0).field()).isEqualTo("stack_id");
        assertThat(response.proposedFiles()).isEmpty();
    }

    private static Draft draftWithAnHttpBackend() {
        return new Draft(CompositionParserTest.fixture("java-angular-v1-isomorphic.json")
                .replace("\"CONSOLE\"", "\"HTTP_SERVICE\""), null, List.of(".tpi/composition.json", "pom.xml"));
    }

    @Test
    void aSecondHttpBackendIsRefusedAndNothingIsProposed() {
        ScaffoldPreviewResponse response = service(fresh(), false, TEMPLATE, stacks(springOn()))
                .preview("c1", "p1", new ScaffoldPreviewRequest(refs(MAIN, TESTS),
                        new Intent("java", "BACKEND", "orders", "orders"), draftWithAnHttpBackend(), false,
                        "spring-boot"));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(codes(response)).containsOnly("STACK_MULTI_SERVICE_UNAVAILABLE");
        assertThat(response.diagnostics()).extracting(item -> item.componentId()).containsExactly("api", "orders");
        assertThat(response.diagnostics()).extracting(item -> item.field()).containsOnly("stack_id");
        assertThat(response.proposedFiles()).isEmpty();
    }

    @Test
    void aDeploymentThatRunsNoHttpServiceStillAddsTheBackendAsAConsole() {
        ScaffoldPreviewResponse response = service(fresh(), false).preview("c1", "p1",
                new ScaffoldPreviewRequest(refs(MAIN, TESTS), new Intent("java", "BACKEND", "orders", "orders"),
                        draftWithAnHttpBackend()));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.diagnostics()).isEmpty();
    }

    @Test
    void theSavedEvaluationGainsTheEntryOfTheAddedComponentWhenTheEditorSendsNone() throws Exception {
        savedEvaluation = FULL_SELECTION;

        ScaffoldPreviewResponse response = service(fresh(), false).preview("c1", "p1",
                new ScaffoldPreviewRequest(refs(MAIN, TESTS), new Intent("java", "BACKEND", "web-2",
                        "components/web-2"), null));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles()).extracting(file -> file.path())
                .startsWith(".tpi/composition.json", "tests/composition-evaluation.json");
        assertThat(response.proposedFiles().get(1).content())
                .contains("\"selected_components\" : [ \"api\", \"web-2\" ]")
                .contains("\"source_root\" : \"components/web-2\"");
        assertThat(response.warnings()).isEmpty();
        assertThat(NOT_SNAKE.matcher(new ObjectMapper().writeValueAsString(response)).find()).isFalse();
    }

    @Test
    void anAngularFrontendIsAddedAsASupportEntryBecauseNoRunnerGradesIt() throws Exception {
        savedEvaluation = FULL_SELECTION;

        ScaffoldPreviewResponse response = service(fresh(), false).preview("c1", "p1",
                request(refs(MAIN, TESTS), null));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles().get(1).content())
                .contains("\"selected_components\" : [ \"api\" ]")
                .contains("\"source_root\" : \"components/web-2\"");
        assertThat(response.warnings()).extracting(item -> item.code()).containsExactly("COMPONENT_NOT_SELECTED");
        assertThat(response.warnings().get(0).message()).contains("no runner grades angular");
    }

    @Test
    void theEvaluationOfTheEditorWinsAndAFullSelectionIsWarnedOnTheWire() throws Exception {
        savedEvaluation = FULL_SELECTION;
        String editor = FULL_SELECTION.replace("[\"api\"]", "[\"api\",\"web\",\"jobs\",\"docs\"]");

        ScaffoldPreviewResponse response = service(fresh(), false).preview("c1", "p1",
                request(refs(MAIN, TESTS), new Draft(null, editor, null)));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles().get(1).content())
                .contains("\"selected_components\" : [ \"api\", \"web\", \"jobs\", \"docs\" ]")
                .contains("\"component_id\" : \"web-2\"");
        assertThat(response.warnings()).extracting(item -> item.code() + ":" + item.componentId())
                .containsExactly("COMPONENT_NOT_SELECTED:web-2");
        String wire = new ObjectMapper().writeValueAsString(response);
        assertThat(wire).contains("\"warnings\":[{\"code\":\"COMPONENT_NOT_SELECTED\"");
        assertThat(NOT_SNAKE.matcher(wire).find()).isFalse();
    }
}
