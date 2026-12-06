package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.PinnedComponentTemplateSources;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.application.SaveRefusal;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceAttemptGuard;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceRetryPolicy;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionValidationResponse;
import ar.edu.utn.frc.tup.p4.composition.web.InitialCompositionRequest;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Intent;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties.FrontendSettings;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties.Settings;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchProfileResolver;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractMode;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractProperties;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractProblem;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractService;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Mode;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Verdict;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingDescriptor;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest.TemplateRefExpectation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A preview and the save/publish agree by construction: the draft that results from applying a proposal is judged
 * with the verdicts the save and the publication use, the project in the repository root moves into its own folder
 * when the new component breaks composition version 1, and every PROPOSED preview of the technology, stack and
 * component matrix is accepted and publishable once applied.
 */
class CompositionPreviewParityTest {

    private static final CompositionLimits LIMITS = new CompositionLimits(6, 2,
            CompositionLimits.DEFAULT_MAX_SELECTED_COMPONENTS);

    private static final String MAIN = "a".repeat(40);

    private static final String TESTS = "b".repeat(40);

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String JAVA_MAIN = "src/main/java/ar/edu/utn/Main.java";

    private static final String VISIBLE_TEST = "src/test/java/ar/edu/utn/visible/MainTest.java";

    private static final String CSHARP_PROJECT = "src/Exercise/Exercise.csproj";

    private static final String CSHARP_SOLUTION = "src/Exercise/Solution.cs";

    private static final String EVALUATION = "tests/composition-evaluation.json";

    private static final ComponentLayouts LAYOUTS = new ComponentLayouts() {
        @Override
        public List<String> requiredFiles(String technologyId, ExecutionFunction function) {
            if (function == ExecutionFunction.FRONTEND) {
                return List.of("package.json");
            }
            return switch (technologyId) {
                case "java" -> List.of("pom.xml", JAVA_MAIN);
                case "csharp" -> List.of(CSHARP_PROJECT, CSHARP_SOLUTION);
                default -> List.of("package.json");
            };
        }

        @Override
        public List<String> stackRequiredFiles(String technologyId, ExecutionFunction function) {
            return switch (technologyId) {
                case "java" -> List.of("pom.xml");
                case "csharp" -> List.of(CSHARP_PROJECT);
                default -> List.of("package.json");
            };
        }
    };

    // ------------------------------------------------------------------------------------------------------------
    // Deployment
    // ------------------------------------------------------------------------------------------------------------

    private static FrontendSettings pin(String repository) {
        FrontendSettings settings = new FrontendSettings();
        settings.setBaseTemplateRepository(repository);
        settings.setBaseTemplateCommitSha(SHA);
        return settings;
    }

    private static Settings language(String baseRepository, Map<String, FrontendSettings> frontends) {
        Settings settings = new Settings();
        settings.setBaseTemplateRepository(baseRepository);
        settings.setBaseTemplateCommitSha(baseRepository == null ? null : SHA);
        settings.setFrontend(frontends);
        return settings;
    }

    private static Map<String, FrontendSettings> frontendPins(String language) {
        Map<String, FrontendSettings> pins = new HashMap<>();
        for (String kind : List.of("angular", "typescript", "javascript", "static")) {
            pins.put(kind, pin("Org/base-template-" + language + "-" + kind));
        }
        return pins;
    }

    private static ToolchainProperties toolchains() {
        return ToolchainProperties.of(Map.of(
                "java", language(null, frontendPins("java")),
                "csharp", language("Org/base-template-csharp", frontendPins("csharp")),
                "javascript", language("Org/base-template-javascript", Map.of())));
    }

    private static Map<String, WebStackSettings> stackPins() {
        Map<String, WebStackSettings> pins = new HashMap<>();
        pins.put("spring-boot", new WebStackSettings(true, "java21-spring", "Org/spring-boot", SHA));
        pins.put("spring-boot-jpa-h2", new WebStackSettings(true, "java21-spring", "Org/spring-boot-jpa-h2", SHA));
        pins.put("aspnet-core", new WebStackSettings(true, "dotnet10-mstest", "Org/aspnet-core", SHA));
        pins.put("aspnet-core-efcore-sqlite",
                new WebStackSettings(true, "dotnet10-mstest", "Org/aspnet-efcore", SHA));
        pins.put("javascript-frontend", new WebStackSettings(true, "node22-vitest", "Org/js-frontend", SHA));
        pins.put("typescript-frontend", new WebStackSettings(true, "node22-vitest", "Org/ts-frontend", SHA));
        return pins;
    }

    private static List<WorkspaceFile> filesOf(String repository) {
        if (repository.startsWith("Org/base-template-java-") || repository.startsWith("Org/base-template-csharp-")) {
            return List.of(new WorkspaceFile("frontend/package.json", "{}"));
        }
        return switch (repository) {
            case "Org/base-template", "Org/spring-boot", "Org/spring-boot-jpa-h2" -> List.of(
                    new WorkspaceFile("pom.xml", "<project/>"), new WorkspaceFile(JAVA_MAIN, "class Main {}"));
            case "Org/base-template-csharp" -> List.of(new WorkspaceFile(CSHARP_PROJECT, "<Project/>"),
                    new WorkspaceFile(CSHARP_SOLUTION, "class Solution {}"));
            case "Org/aspnet-core", "Org/aspnet-efcore" -> List.of(new WorkspaceFile(CSHARP_PROJECT, "<Project/>"),
                    new WorkspaceFile("src/Exercise/Program.cs", "var app = 1;"));
            default -> List.of(new WorkspaceFile("package.json", "{}"));
        };
    }

    private static CompositionCapabilityService capabilities() {
        Map<String, WebStackSettings> stacks = stackPins();
        WebStackAvailabilityService availability = new WebStackAvailabilityService(
                WebStackAvailabilityServiceTestSupport::contract, definition -> Optional.empty(),
                new WebStackTemplateSources(stacks::get, (repository, commit, organization) -> List.of()),
                stacks::get);
        return new CompositionCapabilityService(definition -> Optional.empty(), LIMITS, definition -> true,
                availability);
    }

    private static PracticalChallengeEntity challengeOf(List<WorkspaceFile> saved) {
        CompositionDocument.Component first = saved.stream().filter(file -> CompositionDocument.PATH.equals(file.path()))
                .map(file -> CompositionParser.parsePublic(file.content().getBytes(StandardCharsets.UTF_8)).document())
                .findFirst().orElseThrow().components().get(0);
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().challengeType(
                ChallengeTypeEntity.builder().profile(ProfileEntity.builder().language(LanguageEntity.builder()
                        .name(first.technologyId().toUpperCase(java.util.Locale.ROOT)).build()).build()).build())
                .build();
        ReflectionTestUtils.setField(challenge, "stackId", first.stackId());
        ReflectionTestUtils.setField(challenge, "componentsLayout", first.stackId() != null);
        return challenge;
    }

    private static WorkspaceService workspace() {
        return new WorkspaceService(mock(GitProviderFactory.class), mock(CourseGitConfigPort.class),
                new WorkspaceAttemptGuard(new WorkspaceGitProperties()), editorRootProperties(),
                mock(WorkspaceRetryPolicy.class), mock(AttemptJpaRepository.class),
                mock(PracticalChallengeJpaRepository.class), mock(EventPublisher.class),
                new TransactionTemplate(mock(PlatformTransactionManager.class)), mock(TeachingCourseAccessPolicy.class),
                mock(ChallengeAccessPolicy.class), new ToolchainRegistry(List.of(new JavaToolchainModule(),
                        new CSharpToolchainModule(), new JavaScriptToolchainModule())),
                mock(TemplateWriteCoordinator.class), mock(TemplateRefReader.class),
                mock(BugFixPreviewSaveGuard.class), mock(ProfessorIdentityProvider.class));
    }

    private static WorkspaceGitProperties editorRootProperties() {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setEditorRoot("");
        return properties;
    }

    // The completeness rule the template save applies, over the tree a proposal leaves.
    private static List<String> missingAfter(List<WorkspaceFile> saved, ScaffoldPreviewResponse response) {
        List<WorkspaceFile> tree = appliedTree(saved, response);
        return workspace().missingContentOf(challengeOf(saved),
                tree.stream().filter(file -> !file.path().startsWith("tests/")).toList(),
                tree.stream().filter(file -> file.path().startsWith("tests/")).toList());
    }

    private static ComponentScaffoldService service(List<WorkspaceFile> saved, GradingContractService grading) {
        CompositionCapabilityService capabilities = capabilities();
        Map<String, WebStackSettings> stacks = stackPins();
        CanonicalTemplate template = new CanonicalTemplate(new Baseline(
                UUID.fromString("00000000-0000-0000-0000-000000000001"), MAIN, TESTS), saved);
        PinnedComponentTemplateSources templates = new PinnedComponentTemplateSources(
                new BaseTemplateResolver(toolchains()), "Org/base-template", SHA,
                (repository, commit, organization) -> filesOf(repository));
        PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);
        when(challenges.findByIdWithCatalog("c1")).thenReturn(Optional.of(challengeOf(saved)));
        ComponentScaffoldService service = new ComponentScaffoldService((challengeId, professorId) -> template,
                capabilities, templates, new WebStackTemplateSources(stacks::get,
                        (repository, commit, organization) -> filesOf(repository)), LAYOUTS,
                new ComponentScaffoldPlanner(LIMITS), challenges);
        service.setValidation(new CompositionValidationService(capabilities, LIMITS));
        service.setGradingContract(grading);
        service.setWorkspace(workspace());
        return service;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Challenge shapes
    // ------------------------------------------------------------------------------------------------------------

    private static final String ROOT_TASKS = "[{\"id\": \"run\", \"kind\": \"RUN\"}, {\"id\": \"test\", "
            + "\"kind\": \"TEST\"}]";

    private static String javaConsole(String frontend) {
        return "{\"composition_version\": 2, \"catalog_version\": 1, \"components\": [ {\"id\": \"api\", "
                + "\"technology_id\": \"java\", \"runtime_ref\": \"java\", \"function\": \"BACKEND\", "
                + "\"mode\": \"CONSOLE\", \"root\": \".\", \"tasks\": " + ROOT_TASKS + ", \"depends_on\": [], "
                + "\"tests\": [{\"id\": \"unit\", \"task\": \"test\", \"path\": \"src/test/java/ar/edu/utn/visible\"}]}"
                + frontend + " ]}";
    }

    private static final String FRONTEND_DIR = ", {\"id\": \"web\", \"technology_id\": \"angular\", "
            + "\"runtime_ref\": \"node\", \"function\": \"FRONTEND\", \"mode\": \"BROWSER_DEV_SERVER\", "
            + "\"root\": \"frontend\", \"tasks\": [{\"id\": \"run\", \"kind\": \"RUN\"}], \"depends_on\": [], "
            + "\"tests\": []}";

    private static final String STACK_BORN = "{\"composition_version\": 2, \"catalog_version\": 1, "
            + "\"components\": [ {\"id\": \"api\", \"technology_id\": \"java\", \"runtime_ref\": \"java\", "
            + "\"function\": \"BACKEND\", \"mode\": \"HTTP_SERVICE\", \"root\": \"components/api\", \"tasks\": "
            + ROOT_TASKS + ", \"depends_on\": [], \"tests\": [], \"stack_id\": \"spring-boot\"} ]}";

    private static String evaluation(String sourceRoot) {
        return "{\"composition_version\": 2, \"selected_components\": [\"api\"], \"components\": [ "
                + "{\"component_id\": \"api\", \"source_root\": \"" + sourceRoot + "\", \"hidden_tests\": []} ]}";
    }

    /** A stack-born challenge: one Java HTTP backend under components/api. */
    private static List<WorkspaceFile> stackBorn() {
        return List.of(new WorkspaceFile(CompositionDocument.PATH, STACK_BORN),
                new WorkspaceFile("components/api/pom.xml", "<project/>"),
                new WorkspaceFile("components/api/src/main/java/ar/edu/utn/App.java", "class App {}"),
                new WorkspaceFile("components/api/README.md", "readme"),
                new WorkspaceFile("tests/components/api/src/test/java/ar/edu/utn/hidden/StudentHiddenTest.java",
                        "package ar.edu.utn.hidden;\npublic class StudentHiddenTest { }\n"),
                new WorkspaceFile("tests/grading.yml", GRADING.formatted("java21-spring",
                        "ar.edu.utn.hidden.StudentHiddenTest") + "suite_to_component:\n  students: api\n"),
                new WorkspaceFile(EVALUATION, evaluation("components/api")));
    }

    /** An adopted challenge: the Java console project sits in the repository root. */
    private static List<WorkspaceFile> adoptedRoot() {
        return new ArrayList<>(List.of(new WorkspaceFile(CompositionDocument.PATH, javaConsole("")),
                new WorkspaceFile("pom.xml", "<project/>"), new WorkspaceFile(JAVA_MAIN, "class Main {}"),
                new WorkspaceFile(VISIBLE_TEST, "class MainTest {}"), new WorkspaceFile("README.md", "readme"),
                new WorkspaceFile(".gitignore", "target"), new WorkspaceFile(EVALUATION, evaluation(".")),
                new WorkspaceFile(JAVA_HIDDEN, "package ar.edu.utn.hidden;\npublic class StudentHiddenTest { }\n"),
                new WorkspaceFile("tests/grading.yml", GRADING.formatted("java21-junit",
                        "ar.edu.utn.hidden.StudentHiddenTest"))));
    }

    /** A version 1 challenge: the Java console project in the root and the frontend in frontend/. */
    private static List<WorkspaceFile> rootAndFrontend() {
        List<WorkspaceFile> files = adoptedRoot();
        files.set(0, new WorkspaceFile(CompositionDocument.PATH, javaConsole(FRONTEND_DIR)));
        files.add(new WorkspaceFile("frontend/package.json", "{}"));
        return files;
    }

    private static ScaffoldPreviewRequest add(String technologyId, String function, String stackId, String root) {
        return new ScaffoldPreviewRequest(List.of(new TemplateRefExpectation("refs/heads/main", MAIN),
                new TemplateRefExpectation("refs/heads/tests", TESTS)),
                new Intent(technologyId, function, "added", root), null, false, stackId);
    }

    // ------------------------------------------------------------------------------------------------------------
    // S3: the root project moves
    // ------------------------------------------------------------------------------------------------------------

    @Test
    void addingAFrontendToAProjectInTheRootProposesTheMoveAndTheResultIsPublishable() {
        ScaffoldPreviewResponse response = service(adoptedRoot(), null).preview("c1", "p1",
                add("javascript", "FRONTEND", null, "added"));

        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedDeletedPaths()).contains("pom.xml", JAVA_MAIN, VISIBLE_TEST, "README.md");
        Map<String, String> files = byPath(response);
        assertThat(files).containsKeys("components/api/pom.xml", "components/api/" + JAVA_MAIN,
                "components/api/" + VISIBLE_TEST);
        assertThat(files).containsKey("components/api/README.md").doesNotContainKey("components/api/.gitignore");
        assertThat(missingAfter(adoptedRoot(), response)).isEmpty();
        Component api = document(files.get(CompositionDocument.PATH)).components().get(0);
        assertThat(api.root()).isEqualTo("components/api");
        assertThat(api.tests().get(0).path()).isEqualTo("components/api/src/test/java/ar/edu/utn/visible");
        assertThat(files.get(EVALUATION)).contains("\"source_root\" : \"components/api\"");
        assertThat(ComponentVisibleTests.admits(document(files.get(CompositionDocument.PATH)), "",
                "components/api/" + VISIBLE_TEST)).as("the save admits the moved visible test").isTrue();
        assertThat(appliedVerdict(adoptedRoot(), response).publishable()).as("publishable once applied").isTrue();
    }

    @Test
    void aSingleFrontendInItsOwnFolderKeepsTheVersionOneShapeAndMovesNothing() {
        ScaffoldPreviewResponse response = service(adoptedRoot(), null).preview("c1", "p1",
                add("angular", "FRONTEND", null, "frontend"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedDeletedPaths()).isEmpty();
        assertThat(byPath(response).keySet()).noneMatch(path -> path.startsWith("components/api/"));
        assertThat(document(byPath(response).get(CompositionDocument.PATH)).components().get(0).root())
                .isEqualTo(".");
    }

    @Test
    void theMoveIsRefusedWhenTheDraftHoldsFilesTheSavedRevisionDoesNot() {
        ScaffoldPreviewRequest request = new ScaffoldPreviewRequest(
                List.of(new TemplateRefExpectation("refs/heads/main", MAIN),
                        new TemplateRefExpectation("refs/heads/tests", TESTS)),
                new Intent("javascript", "FRONTEND", "added", "added"),
                new ScaffoldPreviewRequest.Draft(null, null, List.of("pom.xml", "src/Unsaved.java")), false, null);

        ScaffoldPreviewResponse response = service(adoptedRoot(), null).preview("c1", "p1", request);

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(response.diagnostics()).extracting(item -> item.code()).containsExactly("ROOT_MOVE_UNSAVED_FILES");
        assertThat(response.proposedDeletedPaths()).isEmpty();
    }

    @Test
    void aStackBornChallengeWithASpringBackendPreviewsExactlyAsBeforeWithNoDeletion() {
        ScaffoldPreviewResponse response = service(stackBorn(), null).preview("c1", "p1",
                add("java", "BACKEND", "spring-boot", "added"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedDeletedPaths()).isEmpty();
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(
                CompositionDocument.PATH, EVALUATION, "components/added/pom.xml",
                "components/added/" + JAVA_MAIN,
                "tests/components/added/src/test/java/ar/edu/utn/hidden/AddedStarterTest.java", "tests/grading.yml");
    }

    /** A no-stack challenge: the Java console project in the root and no private evaluation at all. */
    private static List<WorkspaceFile> rootWithoutEvaluation() {
        List<WorkspaceFile> files = adoptedRoot();
        files.removeIf(file -> EVALUATION.equals(file.path()));
        return files;
    }

    // The dispatch decision over the real stack contract the deployment loads, legacy console stacks included.
    private static ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch realContractDispatch() {
        ar.edu.utn.frc.tup.p4.composition.infrastructure.WebStackProperties properties =
                new ar.edu.utn.frc.tup.p4.composition.infrastructure.WebStackProperties();
        properties.setDispatchComponentStacks(true);
        return new ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch(properties,
                id -> WebStackAvailabilityServiceTestSupport.contract().stacks().stream()
                        .filter(stack -> stack.id().equals(id)).findFirst());
    }

    private static GradingContractService enforcedGrading() {
        GradingContractProperties settings = new GradingContractProperties();
        settings.setMode(GradingContractMode.ON);
        Settings csharp = new Settings();
        csharp.setEnabled(true);
        csharp.setSandboxProfileId("dotnet10-mstest");
        return new GradingContractService(new DispatchProfileResolver(
                new ToolchainRegistry(List.of(new JavaToolchainModule(), new CSharpToolchainModule()),
                        ToolchainProperties.of(Map.of("csharp", csharp))),
                realContractDispatch()), settings);
    }

    @Test
    void addingAComponentToARootWithoutEvaluationIsProposedNotSelectionRequired() {
        List<WorkspaceFile> saved = rootWithoutEvaluation();

        ScaffoldPreviewResponse response = service(saved, null).preview("c1", "p1",
                add("javascript", "FRONTEND", null, "added"));

        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.status()).isEqualTo("PROPOSED");
        Map<String, String> files = byPath(response);
        EvaluationDocument evaluation = CompositionParser.parseEvaluation(
                files.get(EVALUATION).getBytes(StandardCharsets.UTF_8)).document();
        assertThat(evaluation.selectedComponents()).containsExactly("api", "added");
        assertThat(evaluation.components()).extracting(item -> item.componentId() + "@" + item.sourceRoot())
                .containsExactly("api@components/api", "added@added");
        assertThat(files).containsKey("tests/components/api/src/test/java/ar/edu/utn/hidden/StudentHiddenTest.java");
        assertThat(response.proposedDeletedPaths()).contains(JAVA_HIDDEN);
        assertThat(files.get("tests/grading.yml")).contains("suite_to_component", "students: api");
        assertThat(files.keySet().stream().filter("tests/grading.yml"::equals)).hasSize(1);
        assertThat(appliedVerdict(saved, response).publishable()).as("publishable once applied").isTrue();
    }

    @Test
    void theSynthesizedEvaluationSatisfiesTheEnforcedGradingContract() {
        List<WorkspaceFile> saved = rootWithoutEvaluation();

        ScaffoldPreviewResponse response = service(saved, enforcedGrading()).preview("c1", "p1",
                add("java", "BACKEND", null, "added"));

        assertThat(response.diagnostics()).extracting(item -> item.code())
                .doesNotContain("GRADING_SUITE_MAPPING_MISSING").isEmpty();
        assertThat(response.status()).isEqualTo("PROPOSED");
        Map<String, String> tree = new LinkedHashMap<>();
        appliedTree(saved, response).forEach(file -> tree.put(file.path(), file.content()));
        Verdict verdict = enforcedGrading().evaluate(new GradingContractService.Subject(ProgrammingLanguage.JAVA,
                null, tree.get("tests/grading.yml"), tree.get("tests/grading.yml"), tree.get(EVALUATION),
                tree.get(CompositionDocument.PATH)), Mode.VERIFY);
        assertThat(verdict.problems()).extracting(GradingContractProblem::code)
                .doesNotContain("GRADING_SUITE_MAPPING_MISSING");
    }

    @Test
    void aSingleFrontendInItsOwnFolderOfARootWithoutEvaluationStaysGradedByTheRootAlone() {
        List<WorkspaceFile> saved = rootWithoutEvaluation();

        ScaffoldPreviewResponse response = service(saved, enforcedGrading()).preview("c1", "p1",
                add("angular", "FRONTEND", null, "frontend"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedDeletedPaths()).isEmpty();
        assertThat(byPath(response)).doesNotContainKeys(EVALUATION, "tests/grading.yml");
        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.warnings()).isEmpty();
        assertThat(appliedVerdict(saved, response).publishable()).isTrue();
    }

    // The Sandbox grades per component, against tests/components/<id>/, as soon as every selected component of the
    // evaluation declares a source_root, so an evaluation is only proposed once the hidden tests are there.
    @ParameterizedTest(name = "{0} + {1} {2} in {3}")
    @CsvSource({"java-root,angular,FRONTEND,frontend", "java-root,javascript,FRONTEND,added",
        "java-root,java,BACKEND,added", "java-root,csharp,BACKEND,added", "javascript-root,java,BACKEND,added",
        "frontend-root,javascript,BACKEND,added", "frontend-root,java,BACKEND,added"})
    void noProposedEvaluationDeclaresASourceRootWhoseHiddenTestsStayInTheVersionOneLayout(String shape,
            String technologyId, String function, String root) {
        List<WorkspaceFile> saved = switch (shape) {
            case "java-root" -> rootWithoutEvaluation();
            case "javascript-root" -> javaScriptConsoleRoot();
            default -> frontendRoot("javascript", null, RUN_ONLY, false);
        };

        ScaffoldPreviewResponse response = service(saved, null).preview("c1", "p1",
                add(technologyId, function, null, root));

        assertThat(response.status()).isEqualTo("PROPOSED");
        Map<String, String> tree = new LinkedHashMap<>();
        appliedTree(saved, response).forEach(file -> tree.put(file.path(), file.content()));
        if (!tree.containsKey(EVALUATION)) {
            assertThat(tree.get("tests/grading.yml")).doesNotContain("suite_to_component");
            return;
        }
        EvaluationDocument evaluation = CompositionParser.parseEvaluation(
                tree.get(EVALUATION).getBytes(StandardCharsets.UTF_8)).document();
        List<String> rooted = evaluation.components().stream().filter(item -> item.sourceRoot() != null)
                .map(item -> item.componentId()).toList();
        assertThat(tree.keySet()).as("no hidden test left in the version 1 layout")
                .noneMatch(path -> path.startsWith("tests/src/") || path.startsWith("tests/hidden/"));
        assertThat(tree.keySet().stream().filter(path -> path.startsWith(EvaluationDocument.HIDDEN_ROOT)))
                .allMatch(path -> rooted.stream()
                        .anyMatch(id -> path.startsWith(EvaluationDocument.HIDDEN_ROOT + id + "/")));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"no-evaluation", "with-evaluation"})
    void aBackendOfAnotherLanguageIsProposedWithItsConsoleStackAndPassesTheEnforcedGradingContract(String shape) {
        List<WorkspaceFile> saved = "no-evaluation".equals(shape) ? rootWithoutEvaluation() : adoptedRoot();

        ScaffoldPreviewResponse response = service(saved, enforcedGrading()).preview("c1", "p1",
                add("csharp", "BACKEND", null, "added"));

        assertThat(response.diagnostics()).extracting(item -> item.code())
                .doesNotContain(GradingContractProblem.COMPONENT_STACK_REQUIRED).isEmpty();
        assertThat(response.status()).isEqualTo("PROPOSED");
        Component added = document(byPath(response).get(CompositionDocument.PATH)).components().stream()
                .filter(item -> "added".equals(item.id())).findFirst().orElseThrow();
        assertThat(added.stackId()).isEqualTo("csharp-console");
        assertThat(appliedVerdict(saved, response).publishable()).isTrue();
    }

    @Test
    void aBackendOfTheLanguageOfTheChallengeStillGetsNoStack() {
        ScaffoldPreviewResponse response = service(rootWithoutEvaluation(), enforcedGrading()).preview("c1", "p1",
                add("java", "BACKEND", null, "added"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(document(byPath(response).get(CompositionDocument.PATH)).components().stream()
                .filter(item -> "added".equals(item.id())).findFirst().orElseThrow().stackId()).isNull();
    }

    // ------------------------------------------------------------------------------------------------------------
    // S6: a JavaScript or TypeScript frontend in the root keeps being graded when a component is added
    // ------------------------------------------------------------------------------------------------------------

    private static final String VITEST_GRADING = "schemaVersion: 1\nprofile: node22-vitest\nlimits:\n"
            + "  timeoutSec: 60\n  memoryMb: 512\nsuites:\n  - id: greeting\n    name: Greeting\n    points: 100\n"
            + "    visibility: score\n    select:\n      classes: [hidden/index.spec.js]\n    scoring: proportional\n";

    private static final String RUN_ONLY = "[{\"id\": \"run\", \"kind\": \"RUN\"}]";

    private static String rootFrontend(String technologyId, String stack, String tasks) {
        return "{\"composition_version\": 2, \"catalog_version\": 1, \"components\": [ {\"id\": \"web\", "
                + "\"technology_id\": \"" + technologyId + "\", \"runtime_ref\": \"node\", \"function\": "
                + "\"FRONTEND\", \"mode\": \"BROWSER_DEV_SERVER\", \"root\": \".\", \"tasks\": " + tasks
                + ", \"depends_on\": [], \"tests\": []"
                + (stack == null ? "" : ", \"stack_id\": \"" + stack + "\"") + "} ]}";
    }

    /** The production shape: a single frontend in the root, run only, with the hidden suite of the language profile. */
    private static List<WorkspaceFile> frontendRoot(String technologyId, String stack, String tasks,
            boolean withEvaluation) {
        String extension = "typescript".equals(technologyId) ? "ts" : "js";
        List<WorkspaceFile> files = new ArrayList<>(List.of(
                new WorkspaceFile(CompositionDocument.PATH, rootFrontend(technologyId, stack, tasks)),
                new WorkspaceFile("package.json", "{}"), new WorkspaceFile("README.md", "readme"),
                new WorkspaceFile("src/index." + extension, "export {};"),
                new WorkspaceFile("vite.config." + extension, "export {};"),
                new WorkspaceFile("vitest.config." + extension, "export {};"),
                new WorkspaceFile("visible/index.test." + extension, "test('x', () => {});"),
                new WorkspaceFile("tests/grading.yml", VITEST_GRADING.replace("index.spec.js",
                        "index.spec." + extension)),
                new WorkspaceFile("tests/hidden/index.spec." + extension, "test('y', () => {});")));
        if (withEvaluation) {
            files.add(new WorkspaceFile(EVALUATION, "{\"composition_version\": 2, \"selected_components\": [], "
                    + "\"components\": [ {\"component_id\": \"web\", \"source_root\": \".\", \"hidden_tests\": []} ]}"));
        }
        return files;
    }

    private static Optional<String> profileOf(Component component) {
        return new ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentProfileResolver(() -> true,
                id -> WebStackAvailabilityServiceTestSupport.contract().stacks().stream()
                        .filter(stack -> stack.id().equals(id)).findFirst())
                .profileOfComponent(component, Optional.empty());
    }

    private static Component web(ScaffoldPreviewResponse response) {
        return document(byPath(response).get(CompositionDocument.PATH)).components().stream()
                .filter(item -> "web".equals(item.id())).findFirst().orElseThrow();
    }

    @ParameterizedTest(name = "javascript frontend + {0} {1}")
    @CsvSource(nullValues = "-", value = {"javascript,BACKEND,-", "java,BACKEND,spring-boot",
        "typescript,FRONTEND,typescript-frontend"})
    void aRootFrontendWithoutEvaluationIsGivenItsFrontendStackAndStaysGraded(String addedTechnology,
            String addedFunction, String addedStack) {
        List<WorkspaceFile> saved = frontendRoot("javascript", null, RUN_ONLY, false);

        ScaffoldPreviewResponse response = service(saved, enforcedGrading()).preview("c1", "p1",
                add(addedTechnology, addedFunction, addedStack, "added"));

        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.status()).isEqualTo("PROPOSED");
        Map<String, String> files = byPath(response);
        Component web = web(response);
        assertThat(web.stackId()).isEqualTo("javascript-frontend");
        assertThat(web.tasks()).extracting(task -> task.kind().name()).containsExactly("RUN", "TEST");
        assertThat(profileOf(web)).contains("node22-vitest");
        EvaluationDocument evaluation = CompositionParser.parseEvaluation(
                files.get(EVALUATION).getBytes(StandardCharsets.UTF_8)).document();
        assertThat(evaluation.selectedComponents()).contains("web");
        assertThat(files.get("tests/grading.yml")).contains("suite_to_component", "greeting: web");
        assertThat(appliedVerdict(saved, response).publishable()).as("publishable once applied").isTrue();
        assertThat(missingAfter(saved, response)).isEmpty();
    }

    @Test
    void aRootFrontendThatAlreadyHasItsStackIsNotModified() {
        ScaffoldPreviewResponse response = service(
                frontendRoot("javascript", "javascript-frontend", ROOT_TASKS, false), null).preview("c1", "p1",
                add("javascript", "BACKEND", null, "added"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(web(response).stackId()).isEqualTo("javascript-frontend");
        assertThat(web(response).tasks()).extracting(task -> task.kind().name()).containsExactly("RUN", "TEST");
    }

    @Test
    void aStacklessAngularRootAnswersSelectionRequiredInsteadOfFailing() {
        List<WorkspaceFile> saved = frontendRoot("angular", null, RUN_ONLY, false);

        ScaffoldPreviewResponse response = service(saved, null).preview("c1", "p1",
                add("java", "BACKEND", null, "added"));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(response.diagnostics()).extracting(item -> item.code())
                .contains("EVALUATION_SELECTION_REQUIRED");
        assertThat(byPath(response)).doesNotContainKey(EVALUATION);
    }

    // The Sandbox runs a component with a source_root against the tests root tests/components/<id>/ and repacks only
    // what is below it, so Vitest reports each hidden file by its repository path minus that prefix, and a
    // select.classes entry of a Vitest suite only matches when it names exactly that path (VitestNormalizer.pick).
    private static String bundlePath(String componentId, String repositoryPath) {
        String testsRoot = EvaluationDocument.HIDDEN_ROOT + componentId + "/";
        assertThat(repositoryPath).startsWith(testsRoot);
        return repositoryPath.substring(testsRoot.length());
    }

    @SuppressWarnings("unchecked")
    private static List<String> selectors(String gradingYaml, String kind) {
        Map<String, Object> root = (Map<String, Object>) ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing
                .SafeYaml.parse(gradingYaml);
        List<String> found = new ArrayList<>();
        for (Object suite : (List<Object>) root.get("suites")) {
            Map<String, Object> select = (Map<String, Object>) ((Map<String, Object>) suite).get("select");
            if (select != null && select.get(kind) instanceof List<?> values) {
                values.forEach(value -> found.add(String.valueOf(value)));
            }
        }
        return found;
    }

    private static String appliedGrading(List<WorkspaceFile> saved, ScaffoldPreviewResponse response) {
        return appliedTree(saved, response).stream().filter(file -> "tests/grading.yml".equals(file.path()))
                .map(WorkspaceFile::content).findFirst().orElseThrow();
    }

    @Test
    void aMovedRootFrontendRewritesItsVitestSelectorInSelectClasses() {
        String extension = "js";
        List<WorkspaceFile> saved = frontendRoot("javascript", null, RUN_ONLY, false);

        ScaffoldPreviewResponse response = service(saved, null).preview("c1", "p1",
                add("javascript", "BACKEND", null, "added"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        String moved = "tests/components/web/tests/hidden/index.spec." + extension;
        assertThat(byPath(response)).containsKey(moved);
        assertThat(response.proposedDeletedPaths()).contains("tests/hidden/index.spec." + extension);
        String grading = byPath(response).get("tests/grading.yml");
        // The added backend brings its starter suite; the moved frontend keeps its own selector.
        assertThat(selectors(grading, "classes")).containsExactly("tests/hidden/index.spec." + extension,
                "hidden/added-starter.test.js");
        assertThat(selectors(grading, "classes")).first().isEqualTo(bundlePath("web", moved));
        assertThat(grading).contains("suite_to_component", "greeting: web")
                .contains("    select:\n      classes: [tests/hidden/index.spec.js]\n    scoring: proportional\n");
        assertThat(ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingDescriptor.read(grading).descriptor().orElseThrow().suiteToComponent())
                .containsExactly(Map.entry("greeting", "web"), Map.entry("added-starter", "added"));
        assertThat(appliedVerdict(saved, response).publishable()).isTrue();
    }

    /** The S1 shape: a JavaScript console project in the root, graded by Vitest over tests/hidden/. */
    private static List<WorkspaceFile> javaScriptConsoleRoot() {
        return new ArrayList<>(List.of(new WorkspaceFile(CompositionDocument.PATH, console("javascript", "node", "[]")),
                new WorkspaceFile("package.json", "{}"), new WorkspaceFile("README.md", "readme"),
                new WorkspaceFile("src/index.js", "export {};"),
                new WorkspaceFile("visible/index.test.js", "test('x', () => {});"),
                new WorkspaceFile("tests/grading.yml", VITEST_GRADING),
                new WorkspaceFile("tests/hidden/index.spec.js", "test('y', () => {});")));
    }

    @Test
    void aMovedJavaScriptConsoleRootKeepsSelectingItsHiddenSuite() {
        List<WorkspaceFile> saved = javaScriptConsoleRoot();

        ScaffoldPreviewResponse response = service(saved, null).preview("c1", "p1",
                add("java", "BACKEND", null, "added"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        String moved = "tests/components/api/hidden/index.spec.js";
        assertThat(byPath(response)).containsKey(moved);
        String grading = appliedGrading(saved, response);
        assertThat(selectors(grading, "classes")).containsExactly("hidden/index.spec.js",
                "ar.edu.utn.hidden.AddedStarterTest");
        assertThat(selectors(grading, "classes")).first().isEqualTo(bundlePath("api", moved));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"no-evaluation", "with-evaluation"})
    void javaClassSelectorsNeverChange(String shape) {
        List<WorkspaceFile> saved = "no-evaluation".equals(shape) ? rootWithoutEvaluation() : adoptedRoot();

        ScaffoldPreviewResponse response = service(saved, null).preview("c1", "p1",
                add("javascript", "FRONTEND", null, "added"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        String grading = appliedGrading(saved, response);
        assertThat(selectors(grading, "classes")).containsExactly("ar.edu.utn.hidden.StudentHiddenTest",
                "tests/hidden/added-starter.test.js");
    }

    // ------------------------------------------------------------------------------------------------------------
    // S4: the merged draft is judged with the save verdicts
    // ------------------------------------------------------------------------------------------------------------


    @Test
    void aProposalThatLeavesTheTemplateIncompleteForTheSaveIsRejectedWithTheMissingPiece() {
        WorkspaceService workspace = mock(WorkspaceService.class);
        when(workspace.missingContentOf(any(), any(), any())).thenAnswer(call -> {
            List<WorkspaceFile> main = call.getArgument(1);
            return main.stream().anyMatch(file -> file.path().contains("added/"))
                    ? List.of("components/api/pom.xml") : List.of();
        });
        ComponentScaffoldService service = service(adoptedRoot(), null);
        service.setWorkspace(workspace);

        ScaffoldPreviewResponse response = service.preview("c1", "p1", add("javascript", "FRONTEND", null, "added"));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(response.diagnostics()).extracting(item -> item.code()).containsExactly("TEMPLATE_CONTENT_INCOMPLETE");
        assertThat(response.diagnostics().get(0).message()).contains("components/api/pom.xml");
    }
    // The save refuses a test source it finds under added/, whatever it is; the real rule is WorkspaceService's.
    private static WorkspaceService refusingTestSourcesUnderAdded(List<List<WorkspaceFile>> askedWith,
            List<List<String>> askedDeletions) {
        WorkspaceService workspace = mock(WorkspaceService.class);
        when(workspace.saveRefusalsOf(any(), any(), any())).thenAnswer(call -> {
            List<WorkspaceFile> files = call.getArgument(1);
            askedWith.add(files);
            askedDeletions.add(call.getArgument(2));
            return files.stream().map(WorkspaceFile::path).filter(path -> path.startsWith("added/")).findFirst()
                    .map(path -> List.of(new SaveRefusal(PracticalErrorCode.PRACTICAL_TEST_SOURCE_MISPLACED,
                            "Test source outside the visible folders: " + path))).orElse(List.of());
        });
        return workspace;
    }

    @Test
    void aProposalWhoseTestSourcesTheSaveWouldCallMisplacedIsRejected() {
        ComponentScaffoldService service = service(stackBorn(), null);
        service.setWorkspace(refusingTestSourcesUnderAdded(new ArrayList<>(), new ArrayList<>()));

        ScaffoldPreviewResponse response = service.preview("c1", "p1", add("javascript", "FRONTEND", null, "added"));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(response.diagnostics()).singleElement().satisfies(item -> {
            assertThat(item.code()).isEqualTo("TEST_SOURCE_MISPLACED");
            assertThat(item.message()).contains("added/");
            assertThat(item.field()).isNull();
            assertThat(item.repairable()).isTrue();
        });
        assertThat(response.proposedFiles()).isEmpty();
        assertThat(response.proposedDeletedPaths()).isEmpty();
    }

    @Test
    void aRefusalTheDraftAlreadyHadDoesNotBlockTheProposal() {
        WorkspaceService workspace = mock(WorkspaceService.class);
        when(workspace.saveRefusalsOf(any(), any(), any())).thenReturn(List.of(new SaveRefusal(
                PracticalErrorCode.PRACTICAL_TEST_SOURCE_MISPLACED, "Test source outside: old/FooTest.java")));
        ComponentScaffoldService service = service(stackBorn(), null);
        service.setWorkspace(workspace);

        ScaffoldPreviewResponse response = service.preview("c1", "p1", add("javascript", "BACKEND", null, "added"));

        assertThat(response.status()).isEqualTo("PROPOSED");
    }

    @Test
    void theSaveRefusalsAreJudgedOverTheDraftNotTheSavedRevision() {
        List<List<WorkspaceFile>> askedWith = new ArrayList<>();
        List<List<String>> askedDeletions = new ArrayList<>();
        ComponentScaffoldService service = service(stackBorn(), null);
        service.setWorkspace(refusingTestSourcesUnderAdded(askedWith, askedDeletions));
        List<String> paths = new ArrayList<>(stackBorn().stream().map(WorkspaceFile::path)
                .filter(path -> !"components/api/README.md".equals(path)).toList());
        paths.add("components/api/draft-only.txt");
        ScaffoldPreviewRequest request = new ScaffoldPreviewRequest(List.of(
                new TemplateRefExpectation("refs/heads/main", MAIN), new TemplateRefExpectation("refs/heads/tests",
                        TESTS)), new Intent("javascript", "BACKEND", "added", "added"),
                new ScaffoldPreviewRequest.Draft(null, null, paths, List.of(
                        new ScaffoldPreviewRequest.DraftFile("components/api/draft-only.txt", "x"))), false, null);

        ScaffoldPreviewResponse response = service.preview("c1", "p1", request);

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(askedWith).hasSize(2);
        assertThat(askedWith).allSatisfy(files -> {
            assertThat(files).extracting(WorkspaceFile::path).contains("components/api/draft-only.txt")
                    .doesNotContain("components/api/README.md");
            assertThat(files).filteredOn(file -> CompositionDocument.PATH.equals(file.path())).hasSize(1);
        });
        assertThat(askedWith.get(0)).extracting(WorkspaceFile::path).anyMatch(path -> path.startsWith("added/"));
        assertThat(askedWith.get(0)).filteredOn(file -> CompositionDocument.PATH.equals(file.path()))
                .allSatisfy(file -> assertThat(file.content()).contains("\"added\""));
        assertThat(askedWith.get(1)).extracting(WorkspaceFile::path).noneMatch(path -> path.startsWith("added/"));
        assertThat(askedDeletions).allSatisfy(deleted -> assertThat(deleted).containsExactly("components/api/README.md"));
    }

    @Test
    void aProposalTheGradingContractWouldRefuseOnSaveIsRejectedWithItsProblem() {
        GradingContractService grading = mock(GradingContractService.class);
        when(grading.enforces()).thenReturn(true);
        when(grading.evaluate(any(), eq(Mode.VERIFY))).thenAnswer(call -> {
            String composition = ((GradingContractService.Subject) call.getArgument(0)).compositionJson();
            return composition != null && composition.contains("spring-boot")
                    ? new Verdict(List.of(new GradingContractProblem(GradingContractProblem.PROFILE_MISMATCH,
                            "declara profile 'node22-vitest', pero Practical corrige este desafío con "
                                    + "'java21-spring'", "tests/grading.yml")), null)
                    : new Verdict(List.of(), null);
        });
        List<WorkspaceFile> saved = new ArrayList<>(stackBorn());
        saved.add(new WorkspaceFile("tests/grading.yml", "profile: node22-vitest\n"));
        saved.set(0, new WorkspaceFile(CompositionDocument.PATH, STACK_BORN.replace(", \"stack_id\": \"spring-boot\"",
                "").replace("\"HTTP_SERVICE\"", "\"CONSOLE\"")));

        ScaffoldPreviewResponse rejected = service(saved, grading).preview("c1", "p1",
                add("java", "BACKEND", "spring-boot", "added"));
        ScaffoldPreviewResponse unaffected = service(saved, grading).preview("c1", "p1",
                add("javascript", "BACKEND", null, "added"));

        assertThat(rejected.status()).isEqualTo("REJECTED");
        assertThat(rejected.diagnostics()).extracting(item -> item.code())
                .containsExactly(GradingContractProblem.PROFILE_MISMATCH);
        assertThat(rejected.proposedFiles()).isEmpty();
        assertThat(unaffected.status()).isEqualTo("PROPOSED");
    }

    @Test
    void aGradingProblemTheDraftAlreadyHadDoesNotBlockTheProposal() {
        GradingContractService grading = mock(GradingContractService.class);
        when(grading.enforces()).thenReturn(true);
        when(grading.evaluate(any(), eq(Mode.VERIFY))).thenReturn(new Verdict(List.of(new GradingContractProblem(
                GradingContractProblem.PROFILE_MISMATCH, "already wrong", "tests/grading.yml")), null));

        ScaffoldPreviewResponse response = service(stackBorn(), grading).preview("c1", "p1",
                add("javascript", "BACKEND", null, "added"));

        assertThat(response.status()).isEqualTo("PROPOSED");
    }

    @Test
    void theGradingContractIsOnlyEnforcedWhereTheSaveEnforcesIt() {
        GradingContractService grading = mock(GradingContractService.class);
        when(grading.enforces()).thenReturn(false);
        when(grading.evaluate(any(), any())).thenReturn(new Verdict(List.of(new GradingContractProblem(
                GradingContractProblem.PROFILE_MISMATCH, "logged only", "tests/grading.yml")), null));

        ScaffoldPreviewResponse response = service(stackBorn(), grading).preview("c1", "p1",
                add("java", "BACKEND", "spring-boot", "added"));

        assertThat(response.status()).isEqualTo("PROPOSED");
    }

    // ------------------------------------------------------------------------------------------------------------
    // S4: parity over the technology x stack x component matrix
    // ------------------------------------------------------------------------------------------------------------

    @ParameterizedTest(name = "{0}: {1} {2} stack={3}")
    @CsvSource(nullValues = "-", value = {
        "stack-born,java,BACKEND,-", "stack-born,java,BACKEND,spring-boot", "stack-born,java,BACKEND,spring-boot-jpa-h2",
        "stack-born,csharp,BACKEND,-", "stack-born,csharp,BACKEND,aspnet-core",
        "stack-born,csharp,BACKEND,aspnet-core-efcore-sqlite", "stack-born,javascript,BACKEND,-",
        "stack-born,javascript,FRONTEND,-", "stack-born,typescript,FRONTEND,-", "stack-born,angular,FRONTEND,-",
        "stack-born,javascript,FRONTEND,javascript-frontend", "stack-born,typescript,FRONTEND,typescript-frontend",
        "stack-born,typescript,BACKEND,-",
        "root,java,BACKEND,-", "root,java,BACKEND,spring-boot", "root,java,BACKEND,spring-boot-jpa-h2",
        "root,csharp,BACKEND,-", "root,csharp,BACKEND,aspnet-core", "root,csharp,BACKEND,aspnet-core-efcore-sqlite",
        "root,javascript,BACKEND,-", "root,javascript,FRONTEND,-", "root,typescript,FRONTEND,-",
        "root,angular,FRONTEND,-", "root,javascript,FRONTEND,javascript-frontend",
        "root,typescript,FRONTEND,typescript-frontend", "root,typescript,BACKEND,-",
        "root-and-frontend,java,BACKEND,-", "root-and-frontend,java,BACKEND,spring-boot",
        "root-and-frontend,java,BACKEND,spring-boot-jpa-h2", "root-and-frontend,csharp,BACKEND,-",
        "root-and-frontend,csharp,BACKEND,aspnet-core", "root-and-frontend,csharp,BACKEND,aspnet-core-efcore-sqlite",
        "root-and-frontend,javascript,BACKEND,-", "root-and-frontend,javascript,FRONTEND,-",
        "root-and-frontend,typescript,FRONTEND,-", "root-and-frontend,angular,FRONTEND,-",
        "root-and-frontend,javascript,FRONTEND,javascript-frontend",
        "root-and-frontend,typescript,FRONTEND,typescript-frontend", "root-and-frontend,typescript,BACKEND,-",
        "no-evaluation,java,BACKEND,-", "no-evaluation,javascript,FRONTEND,-", "no-evaluation,angular,FRONTEND,-",
        "no-evaluation,typescript,BACKEND,-", "no-evaluation,csharp,BACKEND,-"
    })
    void everyProposedPreviewIsAcceptedAndPublishableOnceApplied(String shape, String technologyId, String function,
            String stackId) {
        List<WorkspaceFile> saved = switch (shape) {
            case "stack-born" -> stackBorn();
            case "root" -> adoptedRoot();
            case "no-evaluation" -> rootWithoutEvaluation();
            default -> rootAndFrontend();
        };

        ScaffoldPreviewResponse response = service(saved, null).preview("c1", "p1",
                add(technologyId, function, stackId, "added"));

        if ("PROPOSED".equals(response.status())) {
            CompositionValidationResponse verdict = appliedVerdict(saved, response);
            assertThat(verdict.diagnostics()).as("diagnostics of the applied draft").isEmpty();
            assertThat(verdict.publishable()).isTrue();
            assertThat(missingAfter(saved, response)).as("completeness the save checks").isEmpty();
        } else {
            assertThat(response.diagnostics()).as("a refusal always says why").isNotEmpty();
        }
    }

    @Test
    void theMatrixProposesTheCombinationsThePlatformOffers() {
        int proposed = 0;
        for (String shape : List.of("stack-born", "root", "root-and-frontend", "no-evaluation")) {
            List<WorkspaceFile> saved = switch (shape) {
                case "stack-born" -> stackBorn();
                case "root" -> adoptedRoot();
                case "no-evaluation" -> rootWithoutEvaluation();
                default -> rootAndFrontend();
            };
            for (String[] intent : new String[][] {{"java", "BACKEND", null}, {"java", "BACKEND", "spring-boot"},
                {"csharp", "BACKEND", "aspnet-core"}, {"javascript", "BACKEND", null},
                {"javascript", "FRONTEND", null}, {"angular", "FRONTEND", null},
                {"typescript", "FRONTEND", "typescript-frontend"}}) {
                ScaffoldPreviewResponse response = service(saved, null).preview("c1", "p1",
                        add(intent[0], intent[1], intent[2], "added"));
                assertThat(response.status()).as(shape + " + " + String.join(",", java.util.Arrays.stream(intent)
                        .map(String::valueOf).toList()) + " " + response.diagnostics()).isEqualTo("PROPOSED");
                proposed++;
            }
        }
        assertThat(proposed).isEqualTo(28);
    }

    @Test
    void aFrontendWithAnExplicitFrontendStackIsProposedAsTheBrowserDevServerOfThatStack() {
        ScaffoldPreviewResponse response = service(stackBorn(), null).preview("c1", "p1",
                add("javascript", "FRONTEND", "javascript-frontend", "added"));

        assertThat(response.diagnostics()).isEmpty();
        Component added = document(byPath(response).get(CompositionDocument.PATH)).components().get(1);
        assertThat(added.stackId()).isEqualTo("javascript-frontend");
        assertThat(added.mode().name()).isEqualTo("BROWSER_DEV_SERVER");
        assertThat(added.root()).isEqualTo("components/added");
    }

    // ------------------------------------------------------------------------------------------------------------

    private static Map<String, String> byPath(ScaffoldPreviewResponse response) {
        Map<String, String> files = new LinkedHashMap<>();
        response.proposedFiles().forEach(file -> files.put(file.path(), file.content()));
        return files;
    }

    private static CompositionDocument document(String text) {
        return CompositionParser.parsePublic(text.getBytes(StandardCharsets.UTF_8)).document();
    }

    // Applies the proposal to the saved tree the way template/sync does and asks for the verdict publication uses.
    private static CompositionValidationResponse appliedVerdict(List<WorkspaceFile> saved,
            ScaffoldPreviewResponse response) {
        Map<String, String> tree = new LinkedHashMap<>();
        saved.forEach(file -> tree.put(file.path(), file.content()));
        response.proposedDeletedPaths().forEach(tree::remove);
        response.proposedFiles().forEach(file -> tree.put(file.path(), file.content()));
        return new CompositionValidationService(capabilities(), LIMITS).validate(tree.get(CompositionDocument.PATH),
                tree.get(EVALUATION), tree.get("tests/grading.yml"));
    }

    // ------------------------------------------------------------------------------------------------------------
    // S4: the initial preview is judged too
    // ------------------------------------------------------------------------------------------------------------

    private static InitialCompositionService initial(ProgrammingLanguage language, FrontendKind kind,
            List<WorkspaceFile> saved) {
        Map<String, WebStackSettings> stacks = stackPins();
        CanonicalTemplate template = new CanonicalTemplate(new Baseline(
                UUID.fromString("00000000-0000-0000-0000-000000000001"), MAIN, TESTS), saved);
        CompositionCapabilityService capabilities = capabilities();
        InitialCompositionService service = new InitialCompositionService((challengeId, professorId) -> template,
                challengeId -> Optional.of(new ChallengeStacks.ChallengeStack(true,
                        new InitialCompositionPlanner.Stack(language, kind, null))), capabilities, LAYOUTS,
                new InitialCompositionPlanner(LIMITS), new WebStackTemplateSources(stacks::get,
                        (repository, commit, organization) -> filesOf(repository)),
                mock(PracticalChallengeJpaRepository.class));
        service.setValidation(new CompositionValidationService(capabilities, LIMITS));
        return service;
    }

    private static InitialCompositionRequest adopt(String stackId) {
        return new InitialCompositionRequest(List.of(new TemplateRefExpectation("refs/heads/main", MAIN),
                new TemplateRefExpectation("refs/heads/tests", TESTS)), null, stackId);
    }

    @Test
    void anAdoptedChallengeIsProposedAndItsAppliedDraftIsPublishable() {
        List<WorkspaceFile> saved = List.of(new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile(JAVA_MAIN, "class Main {}"), new WorkspaceFile("frontend/package.json", "{}"));

        ScaffoldPreviewResponse plain = initial(ProgrammingLanguage.JAVA, FrontendKind.ANGULAR, saved)
                .preview("c1", "p1", adopt(null));
        ScaffoldPreviewResponse stacked = initial(ProgrammingLanguage.JAVA, FrontendKind.NONE,
                List.of(new WorkspaceFile(EVALUATION, evaluation("components/api"))))
                .preview("c1", "p1", adopt("spring-boot"));

        assertThat(plain.diagnostics()).isEmpty();
        assertThat(plain.status()).isEqualTo("PROPOSED");
        assertThat(stacked.diagnostics()).isEmpty();
        assertThat(stacked.status()).isEqualTo("PROPOSED");
    }

    @Test
    void anAdoptionWithoutStackProposesOnlyTheComposition() {
        List<WorkspaceFile> saved = List.of(new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile(JAVA_MAIN, "class Main {}"), new WorkspaceFile(JAVA_HIDDEN, "class T {}"),
                new WorkspaceFile("tests/grading.yml", GRADING.formatted("java21-junit",
                        "ar.edu.utn.hidden.StudentHiddenTest")));

        ScaffoldPreviewResponse response = initial(ProgrammingLanguage.JAVA, FrontendKind.NONE, saved)
                .preview("c1", "p1", adopt(null));

        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles()).extracting(file -> file.path())
                .containsExactly(CompositionDocument.PATH).doesNotContain(EVALUATION, "tests/grading.yml");
        assertThat(response.proposedDeletedPaths()).isEmpty();
        assertThat(appliedVerdict(saved, response).publishable()).isTrue();
    }

    @Test
    void anAdoptionOfAChallengeThatAlreadyHasAnEvaluationLeavesItAlone() {
        List<WorkspaceFile> saved = List.of(new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile(JAVA_MAIN, "class Main {}"), new WorkspaceFile(EVALUATION, evaluation(".")));

        ScaffoldPreviewResponse response = initial(ProgrammingLanguage.JAVA, FrontendKind.NONE, saved)
                .preview("c1", "p1", adopt(null));

        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(CompositionDocument.PATH);
    }

    // ------------------------------------------------------------------------------------------------------------
    // S3: the private tests follow the project, and no edit is lost
    // ------------------------------------------------------------------------------------------------------------

    private static final String JAVA_HIDDEN = "tests/src/test/java/ar/edu/utn/hidden/StudentHiddenTest.java";

    private static final String GRADING = "schemaVersion: 1\nprofile: %s\nlimits:\n  timeoutSec: 60\n"
            + "  memoryMb: 512\nsuites:\n  - id: students\n    name: Students\n    points: 100\n"
            + "    visibility: score\n    select:\n      classes: [%s]\n    scoring: proportional\n";

    private static String console(String technologyId, String runtimeRef, String tests) {
        return "{\"composition_version\": 2, \"catalog_version\": 1, \"components\": [ {\"id\": \"api\", "
                + "\"technology_id\": \"" + technologyId + "\", \"runtime_ref\": \"" + runtimeRef + "\", "
                + "\"function\": \"BACKEND\", \"mode\": \"CONSOLE\", \"root\": \".\", \"tasks\": " + ROOT_TASKS
                + ", \"depends_on\": [], \"tests\": " + tests + "} ]}";
    }

    /** An adopted Java console project whose hidden tests sit in the classic tests/src layout. */
    private static List<WorkspaceFile> javaWithHiddenTests() {
        return adoptedRoot();
    }

    /** An adopted C# console project whose private MSTest project sits in the classic tests/hidden layout. */
    private static List<WorkspaceFile> csharpWithHiddenTests() {
        return new ArrayList<>(List.of(new WorkspaceFile(CompositionDocument.PATH, console("csharp", "dotnet", "[]")),
                new WorkspaceFile(CSHARP_PROJECT, "<Project/>"), new WorkspaceFile(CSHARP_SOLUTION, "class S {}"),
                new WorkspaceFile(EVALUATION, evaluation(".")),
                new WorkspaceFile("README.md", "readme"), new WorkspaceFile("global.json", "{}"),
                new WorkspaceFile("NuGet.Config", "<configuration/>"),
                new WorkspaceFile("src/Exercise/packages.lock.json", "{}"),
                new WorkspaceFile("visible/VisibleTests.csproj", "<Project/>"),
                new WorkspaceFile("visible/packages.lock.json", "{}"),
                new WorkspaceFile("tests/hidden/HiddenTests.csproj", "<Project/>"),
                new WorkspaceFile("tests/hidden/packages.lock.json", "{}"),
                new WorkspaceFile("tests/hidden/StudentTests.cs", "namespace Exercise.Hidden;\n"
                        + "public class StudentQueryTests { }\n"),
                new WorkspaceFile("tests/grading.yml", GRADING.formatted("dotnet10-mstest",
                        "Exercise.Hidden.StudentQueryTests"))));
    }

    @SuppressWarnings("unchecked")
    private static List<String> publicationLayoutProblems(List<WorkspaceFile> tree) {
        try {
            Class<?> check = Class.forName("ar.edu.utn.frc.tup.p4.publication.infrastructure.HiddenTestsLayoutCheck");
            java.lang.reflect.Method problems = check.getDeclaredMethod("problems", List.class);
            problems.setAccessible(true);
            return ((List<ar.edu.utn.frc.tup.p4.publication.domain.PublicationDiagnostic>) problems.invoke(null,
                    tree)).stream().map(item -> item.code()).toList();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static List<WorkspaceFile> appliedTree(List<WorkspaceFile> saved, ScaffoldPreviewResponse response) {
        Map<String, WorkspaceFile> tree = new LinkedHashMap<>();
        saved.forEach(file -> tree.put(file.path(), file));
        response.proposedDeletedPaths().forEach(tree::remove);
        response.proposedFiles().forEach(file -> tree.put(file.path(), new WorkspaceFile(file.path(),
                file.content())));
        return List.copyOf(tree.values());
    }

    @Test
    void theHiddenJavaTestsFollowTheMovedProjectAndThePublicationGateAcceptsTheResult() {
        List<WorkspaceFile> saved = javaWithHiddenTests();
        assertThat(publicationLayoutProblems(saved)).as("the classic layout is what the gate refuses")
                .contains("HIDDEN_TEST_OUTSIDE_COMPONENT");

        ScaffoldPreviewResponse response = service(saved, null).preview("c1", "p1",
                add("javascript", "FRONTEND", null, "added"));

        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.proposedDeletedPaths()).contains(JAVA_HIDDEN);
        assertThat(byPath(response)).containsKey("tests/components/api/src/test/java/ar/edu/utn/hidden/StudentHiddenTest.java");
        assertThat(byPath(response).get("tests/grading.yml")).contains("suite_to_component");
        List<WorkspaceFile> applied = appliedTree(saved, response);
        assertThat(publicationLayoutProblems(applied)).isEmpty();
        assertThat(missingAfter(saved, response)).isEmpty();
        assertThat(appliedVerdict(saved, response).publishable()).isTrue();
    }

    @Test
    void theHiddenCSharpProjectFollowsTheMovedProjectAndThePublicationGateAcceptsTheResult() {
        List<WorkspaceFile> saved = csharpWithHiddenTests();
        assertThat(publicationLayoutProblems(saved)).contains("HIDDEN_TEST_OUTSIDE_COMPONENT");

        ScaffoldPreviewResponse response = service(saved, null).preview("c1", "p1",
                add("javascript", "FRONTEND", null, "added"));

        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.proposedDeletedPaths()).contains("tests/hidden/HiddenTests.csproj",
                "tests/hidden/packages.lock.json", "tests/hidden/StudentTests.cs", CSHARP_PROJECT);
        assertThat(byPath(response)).containsKeys("tests/components/api/hidden/HiddenTests.csproj",
                "tests/components/api/hidden/packages.lock.json", "tests/components/api/hidden/StudentTests.cs",
                "components/api/" + CSHARP_PROJECT);
        assertThat(publicationLayoutProblems(appliedTree(saved, response))).isEmpty();
        assertThat(missingAfter(saved, response)).isEmpty();
        assertThat(appliedVerdict(saved, response).publishable()).isTrue();
    }

    @Test
    void theContentTheEditorSendsIsMovedInsteadOfTheSavedOne() {
        ScaffoldPreviewRequest request = new ScaffoldPreviewRequest(
                List.of(new TemplateRefExpectation("refs/heads/main", MAIN),
                        new TemplateRefExpectation("refs/heads/tests", TESTS)),
                new Intent("javascript", "FRONTEND", "added", "added"),
                new ScaffoldPreviewRequest.Draft(null, null,
                        java.util.stream.Stream.concat(adoptedRoot().stream().map(WorkspaceFile::path),
                                java.util.stream.Stream.of("src/main/java/ar/edu/utn/New.java")).toList(),
                        List.of(new ScaffoldPreviewRequest.DraftFile(JAVA_MAIN, "class Edited {}"),
                                new ScaffoldPreviewRequest.DraftFile("src/main/java/ar/edu/utn/New.java",
                                        "class New {}"))),
                false, null);

        ScaffoldPreviewResponse response = service(adoptedRoot(), null).preview("c1", "p1", request);

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(byPath(response).get("components/api/" + JAVA_MAIN)).isEqualTo("class Edited {}");
        assertThat(byPath(response).get("components/api/src/main/java/ar/edu/utn/New.java")).isEqualTo("class New {}");
        assertThat(byPath(response).get("components/api/pom.xml")).isEqualTo("<project/>");
        assertThat(response.proposedDeletedPaths()).contains("src/main/java/ar/edu/utn/New.java");
    }

    private static final String EXTRA_SUITE = "  - id: extra\n    name: Extra\n    points: 10\n"
            + "    visibility: score\n    select:\n      classes: [ar.edu.utn.hidden.ExtraHiddenTest]\n"
            + "    scoring: proportional\n";

    // An add to the root without evaluation whose draft sends the given grading.yml over the given paths.
    private static ScaffoldPreviewResponse addWithDraftGrading(List<WorkspaceFile> saved, List<String> paths,
            String grading) {
        return service(saved, null).preview("c1", "p1", new ScaffoldPreviewRequest(
                List.of(new TemplateRefExpectation("refs/heads/main", MAIN),
                        new TemplateRefExpectation("refs/heads/tests", TESTS)),
                new Intent("javascript", "FRONTEND", "added", "added"),
                new ScaffoldPreviewRequest.Draft(null, null, paths,
                        List.of(new ScaffoldPreviewRequest.DraftFile("tests/grading.yml", grading))), false, null));
    }

    @Test
    void theGradingDescriptorTheDraftEditedIsTheOneTheMoveMaps() {
        List<WorkspaceFile> saved = rootWithoutEvaluation();
        saved.add(new WorkspaceFile(JAVA_HIDDEN.replace("StudentHiddenTest", "ExtraHiddenTest"),
                "package ar.edu.utn.hidden;\npublic class ExtraHiddenTest { }\n"));
        String edited = GRADING.formatted("java21-junit", "ar.edu.utn.hidden.StudentHiddenTest") + EXTRA_SUITE;

        ScaffoldPreviewResponse response = addWithDraftGrading(saved,
                saved.stream().map(WorkspaceFile::path).toList(), edited);

        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.status()).isEqualTo("PROPOSED");
        String grading = byPath(response).get("tests/grading.yml");
        assertThat(grading).contains("- id: extra", "ar.edu.utn.hidden.ExtraHiddenTest");
        assertThat(GradingDescriptor.read(grading).descriptor().orElseThrow().suiteToComponent())
                .containsEntry("students", "api").containsEntry("extra", "api");
    }

    @Test
    void aGradingDescriptorOnlyTheDraftHoldsStillGetsItsSuiteMap() {
        List<WorkspaceFile> saved = rootWithoutEvaluation();
        saved.removeIf(file -> "tests/grading.yml".equals(file.path()));
        List<String> paths = java.util.stream.Stream.concat(saved.stream().map(WorkspaceFile::path),
                java.util.stream.Stream.of("tests/grading.yml")).toList();

        ScaffoldPreviewResponse response = addWithDraftGrading(saved, paths,
                GRADING.formatted("java21-junit", "ar.edu.utn.hidden.StudentHiddenTest"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(byPath(response)).containsKey(EVALUATION);
        assertThat(GradingDescriptor.read(byPath(response).get("tests/grading.yml")).descriptor().orElseThrow()
                .suiteToComponent()).containsEntry("students", "api");
    }
}
