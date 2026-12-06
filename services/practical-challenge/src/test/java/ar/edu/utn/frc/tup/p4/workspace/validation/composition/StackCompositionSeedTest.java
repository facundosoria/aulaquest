package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionCapabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackAvailabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackContractReader;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackSettings;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackTemplateSources;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionWarning;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.CompositionProperties;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.ToolchainComponentLayouts;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A challenge created with a web stack is given the composition and the evaluation it needs to be published. */
class StackCompositionSeedTest {

    private static final String PIN = "0123456789abcdef0123456789abcdef01234567";

    private static final CompositionLimits LIMITS = new CompositionLimits(6);

    private static final Set<String> SPRING_TREE = Set.of("components/api/pom.xml",
            "components/api/src/main/java/ar/edu/utn/Application.java",
            "components/api/src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java");

    private static final Set<String> ASPNET_TREE = Set.of("components/api/src/Exercise/Exercise.csproj",
            "components/api/visible/StudentServiceTests.cs");

    private static final Map<String, WebStackSettings> STACKS = Map.of(
            "spring-boot", new WebStackSettings(true, "java21-spring", "Org/spring", PIN),
            "aspnet-core-efcore-sqlite", new WebStackSettings(true, "dotnet10-mstest", "Org/aspnet", PIN),
            "typescript-frontend", new WebStackSettings(true, "node22-vitest", null, null));

    private static StackCompositionSeed seed(Map<String, WebStackSettings> settings) {
        WebStackAvailabilityService stacks = new WebStackAvailabilityService(StackCompositionSeedTest::contract,
                definition -> Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get);
        CompositionProperties properties = mock(CompositionProperties.class);
        when(properties.limits()).thenReturn(LIMITS);
        return new StackCompositionSeed(new InitialCompositionPlanner(LIMITS),
                new CompositionCapabilityService(definition -> Optional.empty(), LIMITS, definition -> true, stacks),
                new ToolchainComponentLayouts(), properties);
    }

    private static ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract contract() {
        try (var in = StackCompositionSeedTest.class.getResourceAsStream("/fullstack/web-stacks-v1.json")) {
            return WebStackContractReader.parse(in.readAllBytes());
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static CompositionDocument composition(List<WorkspaceFile> files) {
        return CompositionParser.parsePublic(files.get(0).content().getBytes(StandardCharsets.UTF_8)).document();
    }

    private static JsonNode evaluatedComponent(List<WorkspaceFile> files) throws IOException {
        return new ObjectMapper().readTree(files.get(1).content()).path("components").get(0);
    }

    @Test
    void theSeededEvaluationTellsTheSandboxWhereTheStackComponentLives() throws IOException {
        List<WorkspaceFile> spring = seed(STACKS).files("spring-boot", ProgrammingLanguage.JAVA, FrontendKind.NONE,
                SPRING_TREE);
        List<WorkspaceFile> aspnet = seed(STACKS).files("aspnet-core-efcore-sqlite", ProgrammingLanguage.CSHARP,
                FrontendKind.NONE, ASPNET_TREE);

        assertThat(evaluatedComponent(spring).path("component_id").asText()).isEqualTo("api");
        assertThat(evaluatedComponent(spring).path("source_root").asText()).isEqualTo("components/api");
        assertThat(evaluatedComponent(aspnet).path("source_root").asText()).isEqualTo("components/api");
        assertThat(CompositionParser.parseEvaluation(aspnet.get(1).content().getBytes(StandardCharsets.UTF_8))
                .document().components().get(0).hiddenTests()).singleElement()
                .satisfies(hidden -> assertThat(hidden.path()).isEqualTo(CSHARP_STARTER_PATH));
    }

    /** Path of the MSTest starter of a C# stack component. */
    private static final String CSHARP_STARTER_PATH = "tests/components/api/hidden/ApiStarterTests.cs";

    @Test
    void aCSharpStackComponentIsSeededWithTheStarterTheProjectAndTheLockTheSandboxRestores() {
        List<WorkspaceFile> files = seed(STACKS).files("aspnet-core-efcore-sqlite", ProgrammingLanguage.CSHARP,
                FrontendKind.NONE, Set.of("components/api/src/Exercise/Exercise.csproj"));

        assertThat(files).extracting(WorkspaceFile::path).containsExactly(CompositionDocument.PATH,
                EvaluationDocument.PATH, CSHARP_STARTER_PATH, "tests/components/api/hidden/HiddenTests.csproj",
                "tests/components/api/hidden/packages.lock.json");
        assertThat(files).filteredOn(file -> file.path().endsWith("HiddenTests.csproj")).singleElement()
                .extracting(WorkspaceFile::content).asString().doesNotContain("ProjectReference");
    }

    @Test
    void aCSharpStackTemplateThatShipsItsOwnHiddenProjectKeepsIt() {
        Set<String> tree = new java.util.HashSet<>(ASPNET_TREE);
        tree.add("tests/components/api/hidden/HiddenTests.csproj");
        tree.add("tests/components/api/hidden/packages.lock.json");

        List<WorkspaceFile> files = seed(STACKS).files("aspnet-core-efcore-sqlite", ProgrammingLanguage.CSHARP,
                FrontendKind.NONE, tree);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly(CompositionDocument.PATH,
                EvaluationDocument.PATH);
    }

    @Test
    void aJavaStackComponentIsSeededWithTheStarterHiddenTestThatMakesItEvaluable() {
        List<WorkspaceFile> files = seed(STACKS).files("spring-boot", ProgrammingLanguage.JAVA, FrontendKind.NONE,
                SPRING_TREE);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly(CompositionDocument.PATH,
                EvaluationDocument.PATH, STARTER_PATH);
        assertThat(files).filteredOn(file -> STARTER_PATH.equals(file.path()))
                .singleElement().extracting(WorkspaceFile::content).isEqualTo(STARTER_CONTENT);
        assertThat(CompositionParser.parseEvaluation(files.get(1).content().getBytes(StandardCharsets.UTF_8))
                .document().components().get(0).hiddenTests()).singleElement().satisfies(hidden -> {
                    assertThat(hidden.id()).isEqualTo("starter");
                    assertThat(hidden.task()).isEqualTo("test");
                    assertThat(hidden.path()).isEqualTo(STARTER_PATH);
                });
    }

    /** Path of the starter hidden test of the stack component. */
    private static final String STARTER_PATH =
            "tests/components/api/src/test/java/ar/edu/utn/hidden/ApiStarterTest.java";

    /** Its content: a JUnit class the project builds with, passing without any student code. */
    private static final String STARTER_CONTENT = String.join("\n", "package ar.edu.utn.hidden;", "",
            "import static org.junit.jupiter.api.Assertions.assertTrue;", "",
            "import org.junit.jupiter.api.Test;", "", "class ApiStarterTest {", "",
            "    @Test", "    void theProjectRunsItsTests() {", "        assertTrue(true);", "    }", "}", "");

    @Test
    void aSpringBootChallengeGetsTheCompositionOfItsStackAndAnEvaluationThatSelectsIt() {
        List<WorkspaceFile> files = seed(STACKS).files("spring-boot", ProgrammingLanguage.JAVA, FrontendKind.NONE,
                SPRING_TREE);

        assertThat(files).extracting(WorkspaceFile::path)
                .containsExactly(CompositionDocument.PATH, EvaluationDocument.PATH, STARTER_PATH);
        CompositionDocument.Component api = composition(files).components().get(0);
        assertThat(api.id()).isEqualTo("api");
        assertThat(api.stackId()).isEqualTo("spring-boot");
        assertThat(api.mode()).isEqualTo(ExecutionMode.HTTP_SERVICE);
        assertThat(api.root()).isEqualTo("components/api");
        assertThat(api.tests()).extracting(CompositionDocument.VisibleTest::path)
                .containsExactly("components/api/src/test/java/ar/edu/utn/visible");
        assertThat(files.get(1).content()).contains("\"selected_components\"").contains("\"api\"")
                .contains("\"hidden_tests\"");
    }

    @Test
    void anAspNetChallengeDeclaresItsVisibleTestFolder() {
        List<WorkspaceFile> files = seed(STACKS).files("aspnet-core-efcore-sqlite", ProgrammingLanguage.CSHARP,
                FrontendKind.NONE, ASPNET_TREE);

        assertThat(files).hasSize(5);
        CompositionDocument.Component api = composition(files).components().get(0);
        assertThat(api.stackId()).isEqualTo("aspnet-core-efcore-sqlite");
        assertThat(api.tests()).extracting(CompositionDocument.VisibleTest::path)
                .containsExactly("components/api/visible");
    }

    private static final Set<String> SPRING_WITH_WEB_TREE = Set.of("components/api/pom.xml",
            "components/api/src/main/java/ar/edu/utn/Application.java",
            "components/api/src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java",
            "frontend/package.json", "frontend/README.md", "frontend/src/main.ts", "frontend/package-lock.json",
            "frontend/index.html", "frontend/vite.config.ts", "frontend/tsconfig.json", "frontend/vitest.config.ts");

    private static final Set<String> SPRING_WITH_ANGULAR_TREE = Set.of("components/api/pom.xml",
            "frontend/package.json", "frontend/README.md", "frontend/src/app.component.ts",
            "frontend/package-lock.json", "frontend/angular.json", "frontend/tsconfig.json",
            "frontend/tsconfig.app.json", "frontend/proxy.conf.js", "frontend/src/main.ts");

    @Test
    void aTypeScriptFrontendBesideTheStackIsSelectedAndSeededWithItsStarterToo() {
        List<WorkspaceFile> files = seed(STACKS).files("spring-boot", ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, SPRING_WITH_WEB_TREE);

        EvaluationDocument evaluation = CompositionParser.parseEvaluation(
                files.get(1).content().getBytes(StandardCharsets.UTF_8)).document();
        assertThat(evaluation.selectedComponents()).containsExactly("api", "web");
        assertThat(evaluation.components()).extracting(EvaluationDocument.ComponentEvaluation::componentId)
                .containsExactly("api", "web");
        assertThat(files).extracting(WorkspaceFile::path).contains(STARTER_PATH,
                "tests/components/web/tests/hidden/web-starter.test.ts");
    }

    @Test
    void anAngularFrontendHasNoStarterSoOnlyTheStackComponentIsSelected() {
        List<WorkspaceFile> files = seed(STACKS).files("spring-boot", ProgrammingLanguage.JAVA,
                FrontendKind.ANGULAR, SPRING_WITH_ANGULAR_TREE);

        assertThat(CompositionParser.parseEvaluation(files.get(1).content().getBytes(StandardCharsets.UTF_8))
                .document().selectedComponents()).containsExactly("api");
        assertThat(files).extracting(WorkspaceFile::path).containsExactly(CompositionDocument.PATH,
                EvaluationDocument.PATH, STARTER_PATH);
    }

    @Test
    void aJavaScriptFrontendIsSelectedWithItsStarter() {
        Map<String, WebStackSettings> stacks = new java.util.HashMap<>(STACKS);
        stacks.put("javascript-frontend", new WebStackSettings(true, "node22-vitest", null, null));
        Set<String> tree = Set.of("components/api/pom.xml",
                "components/api/src/main/java/ar/edu/utn/Application.java",
                "components/api/src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java",
                "frontend/package.json", "frontend/README.md", "frontend/src/index.js", "frontend/package-lock.json",
                "frontend/index.html", "frontend/src/style.css", "frontend/vitest.config.js");

        List<WorkspaceFile> files = seed(stacks).files("spring-boot", ProgrammingLanguage.JAVA,
                FrontendKind.JAVASCRIPT, tree);

        assertThat(CompositionParser.parseEvaluation(files.get(1).content().getBytes(StandardCharsets.UTF_8))
                .document().selectedComponents()).containsExactly("api", "web");
        assertThat(files).extracting(WorkspaceFile::path)
                .contains("tests/components/web/tests/hidden/web-starter.test.js");
    }

    @Test
    void theSeededWebComponentIsPublishableAndOnlyWarnedAsNotScoredWhileTheGradingFileScoresOnlyTheApi() {
        List<WorkspaceFile> files = seed(STACKS).files("spring-boot", ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, SPRING_WITH_WEB_TREE);
        CompositionDocument document = composition(files);
        EvaluationDocument evaluation = CompositionParser.parseEvaluation(
                files.get(1).content().getBytes(StandardCharsets.UTF_8)).document();

        assertThat(CompositionValidator.publicationBlockers(document, evaluation)).isEmpty();
        assertThat(CompositionValidator.publicationWarnings(document, evaluation, Set.of("api")))
                .extracting(CompositionWarning::code, CompositionWarning::componentId)
                .containsExactly(org.assertj.core.api.Assertions.tuple("COMPONENT_NOT_SCORED", "web"));
    }

    @Test
    void anAspNetStackWithATypeScriptFrontendSelectsApiAndWeb() {
        Set<String> tree = new java.util.HashSet<>(ASPNET_TREE);
        tree.addAll(Set.of("frontend/package.json", "frontend/README.md", "frontend/src/main.ts",
                "frontend/package-lock.json", "frontend/index.html", "frontend/vite.config.ts",
                "frontend/tsconfig.json", "frontend/vitest.config.ts"));

        List<WorkspaceFile> files = seed(STACKS).files("aspnet-core-efcore-sqlite", ProgrammingLanguage.CSHARP,
                FrontendKind.TYPESCRIPT, tree);

        assertThat(CompositionParser.parseEvaluation(files.get(1).content().getBytes(StandardCharsets.UTF_8))
                .document().selectedComponents()).containsExactly("api", "web");
        assertThat(files).extracting(WorkspaceFile::path).contains(CSHARP_STARTER_PATH,
                "tests/components/web/tests/hidden/web-starter.test.ts");
    }

    @Test
    void aStackThisDeploymentDoesNotRunSeedsNothing() {
        assertThat(seed(Map.of()).files("spring-boot", ProgrammingLanguage.JAVA, FrontendKind.NONE, SPRING_TREE))
                .isEmpty();
    }

    @Test
    void aTreeWithoutVisibleTestsSeedsTheStarterHiddenTest() {
        // The starter makes the component evaluable from creation, so the seed is not empty.
        List<WorkspaceFile> files = seed(STACKS).files("spring-boot", ProgrammingLanguage.JAVA, FrontendKind.NONE,
                Set.of("components/api/pom.xml"));

        assertThat(files).isNotEmpty();
        assertThat(files.get(1).content()).contains("\"component_id\" : \"api\"", "\"hidden_tests\" : [ {");
    }

    @Test
    void theSeededEvaluationKeepsItsExactBytes() {
        // The seed now creates the component with its starter hidden test, so the evaluation names it; before, a
        // component was seeded with no hidden test and this fixture pinned an empty list.
        List<WorkspaceFile> files = seed(STACKS).files("spring-boot", ProgrammingLanguage.JAVA, FrontendKind.NONE,
                SPRING_TREE);

        assertThat(files.get(1).content().replace("\r\n", "\n")).isEqualTo("""
                {
                  "composition_version" : 2,
                  "selected_components" : [ "api" ],
                  "components" : [ {
                    "component_id" : "api",
                    "source_root" : "components/api",
                    "hidden_tests" : [ {
                      "id" : "starter",
                      "task" : "test",
                      "path" : "tests/components/api/src/test/java/ar/edu/utn/hidden/ApiStarterTest.java"
                    } ]
                  } ]
                }
                """);
    }

    @Test
    void aTreeThatAlreadyHasACompositionIsLeftAlone() {
        Set<String> tree = new java.util.HashSet<>(SPRING_TREE);
        tree.add(CompositionDocument.PATH);

        assertThat(seed(STACKS).files("spring-boot", ProgrammingLanguage.JAVA, FrontendKind.NONE, tree)).isEmpty();
    }
}
