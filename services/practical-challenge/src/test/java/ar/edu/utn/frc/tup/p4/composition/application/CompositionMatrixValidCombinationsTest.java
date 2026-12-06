package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.application.ChallengeStacks.ChallengeStack;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Stack;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.PinnedComponentTemplateSources;
import ar.edu.utn.frc.tup.p4.composition.web.InitialCompositionRequest;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Intent;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties.FrontendSettings;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties.Settings;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest.TemplateRefExpectation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The combinations the live composition matrix of 2026-11-09 proved valid must be proposed with the right mode,
 * template and root, and the ones that are wrong must stay refused. Every row here is a row of that matrix.
 */
class CompositionMatrixValidCombinationsTest {

    /** The budget of the deployment the matrix ran on: two HTTP services (COMPOSITION_MAX_HTTP_SERVICES). */
    private static final CompositionLimits LIMITS = new CompositionLimits(6, 2,
            CompositionLimits.DEFAULT_MAX_SELECTED_COMPONENTS);

    private static final String MAIN = "a".repeat(40);

    private static final String TESTS = "b".repeat(40);

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String JAVA_MAIN = "src/main/java/ar/edu/utn/Main.java";

    private static final String CSHARP_SOLUTION = "src/Exercise/Solution.cs";

    private static final String CSHARP_PROJECT = "src/Exercise/Exercise.csproj";

    /** Exercise layout of a technology: the console starting point of a student. */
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

    private final List<String> templateReads = new ArrayList<>();

    // ------------------------------------------------------------------------------------------------------------
    // Deployment: the frontend pins of application.yml (java and csharp sections), the backend base templates and
    // the four planned web stacks, all pinned.
    // ------------------------------------------------------------------------------------------------------------

    private static FrontendSettings pin(String repository, String sha) {
        FrontendSettings settings = new FrontendSettings();
        settings.setBaseTemplateRepository(repository);
        settings.setBaseTemplateCommitSha(sha);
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
            pins.put(kind, pin("Org/base-template-" + language + "-" + kind, SHA));
        }
        return pins;
    }

    private static ToolchainProperties toolchains(Map<String, FrontendSettings> csharpFrontends) {
        return ToolchainProperties.of(Map.of(
                "java", language(null, frontendPins("java")),
                "csharp", language("Org/base-template-csharp", csharpFrontends),
                "javascript", language("Org/base-template-javascript", Map.of())));
    }

    private static Map<String, WebStackSettings> stackPins() {
        return Map.of("spring-boot", new WebStackSettings(true, "java21-spring", "Org/spring-boot", SHA),
                "spring-boot-jpa-h2", new WebStackSettings(true, "java21-spring", "Org/spring-boot-jpa-h2", SHA),
                "aspnet-core", new WebStackSettings(true, "dotnet10-mstest", "Org/aspnet-core", SHA),
                "aspnet-core-efcore-sqlite", new WebStackSettings(true, "dotnet10-mstest", "Org/aspnet-efcore", SHA));
    }

    /** The files of every pinned template: a technology template keeps its frontend in {@code frontend/}. */
    private List<WorkspaceFile> filesOf(String repository) {
        templateReads.add(repository);
        if (repository.startsWith("Org/base-template-java-") || repository.startsWith("Org/base-template-csharp-")) {
            return List.of(new WorkspaceFile("frontend/package.json", "{\"from\":\"" + repository + "\"}"));
        }
        return switch (repository) {
            case "Org/base-template", "Org/spring-boot", "Org/spring-boot-jpa-h2" -> List.of(
                    new WorkspaceFile("pom.xml", "<project/>"), new WorkspaceFile(JAVA_MAIN, "class Main {}"));
            case "Org/base-template-csharp" -> List.of(new WorkspaceFile(CSHARP_PROJECT, "<Project/>"),
                    new WorkspaceFile(CSHARP_SOLUTION, "class Solution {}"));
            case "Org/aspnet-core", "Org/aspnet-efcore" -> List.of(new WorkspaceFile(CSHARP_PROJECT, "<Project/>"),
                    new WorkspaceFile("src/Exercise/Program.cs", "var app = 1;"));
            case "Org/stack-without-descriptor" -> List.of(new WorkspaceFile("src/Exercise/Program.cs", "x"));
            default -> List.of(new WorkspaceFile("package.json", "{}"));
        };
    }

    private CompositionCapabilityService capabilities(Map<String, WebStackSettings> stacks, boolean httpRuns) {
        WebStackAvailabilityService availability = new WebStackAvailabilityService(
                WebStackAvailabilityServiceTestSupport::contract, definition -> Optional.empty(),
                new WebStackTemplateSources(stacks::get, (repository, commit, organization) -> List.of()),
                stacks::get);
        return new CompositionCapabilityService(definition -> Optional.empty(), LIMITS, definition -> httpRuns,
                availability);
    }

    // ------------------------------------------------------------------------------------------------------------
    // scaffold-preview on a challenge that already has a composition
    // ------------------------------------------------------------------------------------------------------------

    /** The spring-boot challenge of the matrix: one Java HTTP backend, no frontend. */
    private static final String JAVA_CHALLENGE = composition("java", "java", "spring-boot");

    /** The aspnet-core-efcore-sqlite challenge of the matrix: one C# HTTP backend with an Angular frontend. */
    private static final String CSHARP_CHALLENGE = composition("csharp", "dotnet", "aspnet-core-efcore-sqlite")
            .replace("} ]", "}, {\"id\": \"web\", \"technology_id\": \"angular\", \"runtime_ref\": \"node\", "
                    + "\"function\": \"FRONTEND\", \"mode\": \"BROWSER_DEV_SERVER\", \"root\": \"frontend\", "
                    + "\"tasks\": [{\"id\": \"run\", \"kind\": \"RUN\"}], \"depends_on\": [], \"tests\": []} ]");

    /** A standalone JavaScript console challenge: its language has no frontend pin section. */
    private static final String JAVASCRIPT_CHALLENGE = "{\"composition_version\": 2, \"catalog_version\": 1, "
            + "\"components\": [ {\"id\": \"api\", \"technology_id\": \"javascript\", \"runtime_ref\": \"node\", "
            + "\"function\": \"BACKEND\", \"mode\": \"CONSOLE\", \"root\": \".\", \"tasks\": [{\"id\": \"run\", "
            + "\"kind\": \"RUN\"}, {\"id\": \"test\", \"kind\": \"TEST\"}], \"depends_on\": [], \"tests\": []} ]}";

    private static String composition(String technologyId, String runtimeRef, String stackId) {
        return "{\"composition_version\": 2, \"catalog_version\": 1, \"components\": [ {\"id\": \"api\", "
                + "\"technology_id\": \"" + technologyId + "\", \"runtime_ref\": \"" + runtimeRef + "\", "
                + "\"function\": \"BACKEND\", \"mode\": \"HTTP_SERVICE\", \"root\": \"components/api\", "
                + "\"tasks\": [{\"id\": \"run\", \"kind\": \"RUN\"}, {\"id\": \"test\", \"kind\": \"TEST\"}], "
                + "\"depends_on\": [], \"tests\": [], \"stack_id\": \"" + stackId + "\"} ]}";
    }

    private ComponentScaffoldService scaffold(String challengeComposition, ToolchainProperties toolchains,
            Map<String, WebStackSettings> stacks, boolean httpRuns, PracticalChallengeJpaRepository challenges) {
        CanonicalTemplate template = new CanonicalTemplate(baseline(), List.of(
                new WorkspaceFile(CompositionDocument.PATH, challengeComposition)));
        PinnedComponentTemplateSources templates = new PinnedComponentTemplateSources(
                new BaseTemplateResolver(toolchains), "Org/base-template", SHA,
                (repository, commit, organization) -> filesOf(repository));
        return new ComponentScaffoldService((challengeId, professorId) -> template, capabilities(stacks, httpRuns),
                templates, new WebStackTemplateSources(stacks::get,
                        (repository, commit, organization) -> filesOf(repository)), LAYOUTS,
                new ComponentScaffoldPlanner(LIMITS), challenges);
    }

    private static PracticalChallengeJpaRepository challengesIn(String language) {
        PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);
        when(challenges.findByIdWithCatalog(any())).thenReturn(Optional.of(
                ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity.builder()
                        .challengeType(ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity.builder()
                                .profile(ar.edu.utn.frc.tup.p4.entities.ProfileEntity.builder()
                                        .language(ar.edu.utn.frc.tup.p4.entities.LanguageEntity.builder()
                                                .name(language.toUpperCase(java.util.Locale.ROOT)).build()).build())
                                .build()).build()));
        return challenges;
    }

    private ComponentScaffoldService scaffold(String challengeComposition, PracticalChallengeJpaRepository challenges) {
        return scaffold(challengeComposition, toolchains(frontendPins("csharp")), stackPins(), true, challenges);
    }

    private ComponentScaffoldService scaffold(String challengeComposition) {
        return scaffold(challengeComposition, toolchains(frontendPins("csharp")), stackPins(), true,
                mock(PracticalChallengeJpaRepository.class));
    }

    private static ScaffoldPreviewRequest add(String technologyId, String function, String stackId) {
        return new ScaffoldPreviewRequest(refs(), new Intent(technologyId, function, "added", "added"), null, false,
                stackId);
    }

    private static Component added(ScaffoldPreviewResponse response) {
        return document(response).components().stream().filter(component -> "added".equals(component.id()))
                .findFirst().orElseThrow();
    }

    @ParameterizedTest(name = "{0} challenge + {1} {2} stack={3} -> {4} from {5}")
    @CsvSource(nullValues = "-", value = {
        "java,java,BACKEND,-,CONSOLE,Org/base-template,added",
        "java,csharp,BACKEND,-,CONSOLE,Org/base-template-csharp,added",
        "java,javascript,BACKEND,-,CONSOLE,Org/base-template-javascript,added",
        "java,java,BACKEND,spring-boot,HTTP_SERVICE,Org/spring-boot,components/added",
        "java,java,BACKEND,spring-boot-jpa-h2,HTTP_SERVICE,Org/spring-boot-jpa-h2,components/added",
        "java,csharp,BACKEND,aspnet-core,HTTP_SERVICE,Org/aspnet-core,components/added",
        "java,csharp,BACKEND,aspnet-core-efcore-sqlite,HTTP_SERVICE,Org/aspnet-efcore,components/added",
        "java,angular,FRONTEND,-,BROWSER_DEV_SERVER,Org/base-template-java-angular,added",
        "java,typescript,FRONTEND,-,BROWSER_DEV_SERVER,Org/base-template-java-typescript,added",
        "java,javascript,FRONTEND,-,BROWSER_DEV_SERVER,Org/base-template-java-javascript,added",
        "csharp,java,BACKEND,-,CONSOLE,Org/base-template,added",
        "csharp,csharp,BACKEND,-,CONSOLE,Org/base-template-csharp,added",
        "csharp,javascript,BACKEND,-,CONSOLE,Org/base-template-javascript,added",
        "csharp,java,BACKEND,spring-boot,HTTP_SERVICE,Org/spring-boot,components/added",
        "csharp,csharp,BACKEND,aspnet-core,HTTP_SERVICE,Org/aspnet-core,components/added",
        "csharp,angular,FRONTEND,-,BROWSER_DEV_SERVER,Org/base-template-csharp-angular,added",
        "csharp,typescript,FRONTEND,-,BROWSER_DEV_SERVER,Org/base-template-csharp-typescript,added",
        "csharp,javascript,FRONTEND,-,BROWSER_DEV_SERVER,Org/base-template-csharp-javascript,added",
        "javascript,angular,FRONTEND,-,BROWSER_DEV_SERVER,Org/base-template-java-angular,added",
        "javascript,typescript,FRONTEND,-,BROWSER_DEV_SERVER,Org/base-template-java-typescript,added",
        "javascript,javascript,FRONTEND,-,BROWSER_DEV_SERVER,Org/base-template-java-javascript,added"
    })
    void everyValidComponentIsProposedWithItsModeTemplateAndRoot(String challenge, String technologyId,
            String function, String stackId, String mode, String repository, String root) {
        ScaffoldPreviewResponse response = scaffold(challengeOf(challenge), challengesIn(challenge)).preview("c1",
                "p1", add(technologyId, function, stackId));

        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.status()).isEqualTo("PROPOSED");
        Component component = added(response);
        assertThat(component.mode().name()).isEqualTo(mode);
        assertThat(component.root()).isEqualTo(root);
        // A console backend added without a stack to a challenge of another language is named after its console
        // stack, so the Sandbox grades it with its own profile; one of the language of the challenge is not.
        String expectedStack = stackId == null && "BACKEND".equals(function) && !technologyId.equals(challenge)
                ? technologyId + "-console" : stackId;
        assertThat(component.stackId()).isEqualTo(expectedStack);
        assertThat(response.templateSource().repository()).isEqualTo(repository);
        assertThat(templateReads).containsExactly(repository);
    }

    private static String challengeOf(String language) {
        return switch (language) {
            case "java" -> JAVA_CHALLENGE;
            case "csharp" -> CSHARP_CHALLENGE;
            default -> JAVASCRIPT_CHALLENGE;
        };
    }

    @ParameterizedTest(name = "{0} + {1} is refused with {2}")
    @CsvSource({"csharp,spring-boot,STACK_TECHNOLOGY_MISMATCH", "java,aspnet-core,STACK_TECHNOLOGY_MISMATCH",
            "csharp,spring-boot-jpa-h2,STACK_TECHNOLOGY_MISMATCH",
            "java,aspnet-core-efcore-sqlite,STACK_TECHNOLOGY_MISMATCH"})
    void aStackOfAnotherTechnologyIsStillRefused(String technologyId, String stackId, String code) {
        ScaffoldPreviewResponse response = scaffold(JAVA_CHALLENGE).preview("c1", "p1",
                add(technologyId, "BACKEND", stackId));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(response.diagnostics()).extracting(item -> item.code()).containsExactly(code);
        assertThat(response.proposedFiles()).isEmpty();
    }

    @Test
    void aStackTemplateWithoutItsDescriptorIsStillRefused() {
        Map<String, WebStackSettings> stacks = new HashMap<>(stackPins());
        stacks.put("aspnet-core", new WebStackSettings(true, "dotnet10-mstest", "Org/stack-without-descriptor", SHA));

        ScaffoldPreviewResponse response = scaffold(JAVA_CHALLENGE, toolchains(frontendPins("csharp")), stacks, true,
                mock(PracticalChallengeJpaRepository.class)).preview("c1", "p1", add("csharp", "BACKEND",
                "aspnet-core"));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(response.diagnostics()).extracting(item -> item.code()).containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
        assertThat(response.diagnostics().get(0).message()).contains(CSHARP_PROJECT);
    }

    @Test
    void aBackendWithAStackInADeploymentThatServesNoHttpIsRefusedWithTheReasonOfThatMode() {
        ScaffoldPreviewResponse response = scaffold(JAVA_CHALLENGE, toolchains(frontendPins("csharp")), stackPins(),
                false, mock(PracticalChallengeJpaRepository.class)).preview("c1", "p1",
                add("java", "BACKEND", "spring-boot"));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(response.diagnostics()).extracting(item -> item.code())
                .containsExactly("COMPONENT_CAPABILITY_UNAVAILABLE");
        assertThat(response.diagnostics().get(0).message()).startsWith("HTTP_SERVICE needs a java toolchain");
    }

    @Test
    void aBackendWithoutAStackIsAConsoleEvenWhereNoHttpServiceRuns() {
        ScaffoldPreviewResponse response = scaffold(JAVA_CHALLENGE, toolchains(frontendPins("csharp")), stackPins(),
                false, mock(PracticalChallengeJpaRepository.class)).preview("c1", "p1", add("java", "BACKEND", null));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(added(response).mode().name()).isEqualTo("CONSOLE");
    }

    @Test
    void aCSharpFrontendSectionWithoutARepositoryIsAnExplicitUnavailableSourceNotTheJavaTemplate() {
        Map<String, FrontendSettings> csharp = frontendPins("csharp");
        csharp.put("angular", pin("", ""));

        ScaffoldPreviewResponse response = scaffold(CSHARP_CHALLENGE, toolchains(csharp), stackPins(), true,
                mock(PracticalChallengeJpaRepository.class)).preview("c1", "p1", add("angular", "FRONTEND", null));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(response.diagnostics()).extracting(item -> item.code()).containsExactly("TEMPLATE_SOURCE_UNAVAILABLE");
        assertThat(templateReads).isEmpty();
    }

    @Test
    void aCSharpFrontendPinWithoutAFullCommitIsRefusedAsAMissingPin() {
        Map<String, FrontendSettings> csharp = frontendPins("csharp");
        csharp.put("typescript", pin("Org/base-template-csharp-typescript", "main"));

        ScaffoldPreviewResponse response = scaffold(CSHARP_CHALLENGE, toolchains(csharp), stackPins(), true,
                mock(PracticalChallengeJpaRepository.class)).preview("c1", "p1", add("typescript", "FRONTEND", null));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(response.diagnostics()).extracting(item -> item.code()).containsExactly("TEMPLATE_PIN_MISSING");
    }

    @Test
    void aDraftWhoseCompositionCannotBeReadFallsBackToTheLanguageOfTheChallenge() {
        PracticalChallengeEntity csharpChallenge = challengeIn("CSHARP");
        PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);
        when(challenges.findByIdWithCatalog("c1")).thenReturn(Optional.of(csharpChallenge));
        ScaffoldPreviewRequest request = new ScaffoldPreviewRequest(refs(), new Intent("angular", "FRONTEND", "added",
                "added"), new ScaffoldPreviewRequest.Draft("not json", null, List.of()), false, null);

        ScaffoldPreviewResponse response = scaffold(CSHARP_CHALLENGE, toolchains(frontendPins("csharp")), stackPins(),
                true, challenges).preview("c1", "p1", request);

        assertThat(response.templateSource().repository()).isEqualTo("Org/base-template-csharp-angular");
    }

    private static PracticalChallengeEntity challengeIn(String languageName) {
        LanguageEntity language = mock(LanguageEntity.class);
        when(language.getName()).thenReturn(languageName);
        ProfileEntity profile = mock(ProfileEntity.class);
        when(profile.getLanguage()).thenReturn(language);
        ChallengeTypeEntity type = mock(ChallengeTypeEntity.class);
        when(type.getProfile()).thenReturn(profile);
        PracticalChallengeEntity challenge = mock(PracticalChallengeEntity.class);
        when(challenge.getChallengeType()).thenReturn(type);
        return challenge;
    }

    // ------------------------------------------------------------------------------------------------------------
    // initial-preview on a challenge created without .tpi/composition.json
    // ------------------------------------------------------------------------------------------------------------

    private InitialCompositionService initial(Stack stack, Map<String, WebStackSettings> stacks) {
        CanonicalTemplate template = new CanonicalTemplate(baseline(), List.of(
                new WorkspaceFile("pom.xml", "<project/>"), new WorkspaceFile(JAVA_MAIN, "class Main {}"),
                new WorkspaceFile(CSHARP_PROJECT, "<Project/>"), new WorkspaceFile(CSHARP_SOLUTION, "class S {}"),
                new WorkspaceFile("frontend/package.json", "{}")));
        return new InitialCompositionService((challengeId, professorId) -> template,
                challengeId -> Optional.of(new ChallengeStack(true, stack)), capabilities(stacks, true), LAYOUTS,
                new InitialCompositionPlanner(LIMITS), new WebStackTemplateSources(stacks::get,
                        (repository, commit, organization) -> filesOf(repository)),
                mock(PracticalChallengeJpaRepository.class));
    }

    private static InitialCompositionRequest adopt(String stackId) {
        return new InitialCompositionRequest(refs(), null, stackId);
    }

    @ParameterizedTest(name = "{0} + {1} without a stack -> api {2} at the root, frontend {3}")
    @CsvSource(nullValues = "-", value = {
        "JAVA,NONE,java,-", "JAVA,ANGULAR,java,angular", "JAVA,JAVASCRIPT,java,javascript",
        "JAVA,TYPESCRIPT,java,typescript", "CSHARP,NONE,csharp,-", "CSHARP,ANGULAR,csharp,angular",
        "CSHARP,JAVASCRIPT,csharp,javascript", "CSHARP,TYPESCRIPT,csharp,typescript"
    })
    void everyChallengeWithoutAStackIsAdoptedAsAConsoleBackendAtTheRootAndItsFrontend(ProgrammingLanguage language,
            FrontendKind kind, String backend, String frontend) {
        ScaffoldPreviewResponse response = initial(new Stack(language, kind, null), stackPins())
                .preview("c1", "p1", adopt(null));

        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.status()).isEqualTo("PROPOSED");
        List<Component> components = document(response).components();
        assertThat(components.get(0).technologyId()).isEqualTo(backend);
        assertThat(components.get(0).mode().name()).isEqualTo("CONSOLE");
        assertThat(components.get(0).root()).isEqualTo(".");
        if (frontend == null) {
            assertThat(components).hasSize(1);
        } else {
            assertThat(components).hasSize(2);
            assertThat(components.get(1).technologyId()).isEqualTo(frontend);
            assertThat(components.get(1).root()).isEqualTo("frontend");
        }
    }

    @ParameterizedTest(name = "{0} + {1} with {2} -> api HTTP_SERVICE from {3}")
    @CsvSource({
        "JAVA,NONE,spring-boot,Org/spring-boot", "JAVA,NONE,spring-boot-jpa-h2,Org/spring-boot-jpa-h2",
        "JAVA,ANGULAR,spring-boot,Org/spring-boot", "JAVA,JAVASCRIPT,spring-boot-jpa-h2,Org/spring-boot-jpa-h2",
        "CSHARP,NONE,aspnet-core,Org/aspnet-core", "CSHARP,NONE,aspnet-core-efcore-sqlite,Org/aspnet-efcore",
        "CSHARP,ANGULAR,aspnet-core-efcore-sqlite,Org/aspnet-efcore"
    })
    void everyChallengeWithAStackIsAdoptedFromThePinnedStackTemplateJudgedByItsDescriptor(
            ProgrammingLanguage language, FrontendKind kind, String stackId, String repository) {
        ScaffoldPreviewResponse response = initial(new Stack(language, kind, null), stackPins())
                .preview("c1", "p1", adopt(stackId));

        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.status()).isEqualTo("PROPOSED");
        Component api = document(response).components().get(0);
        assertThat(api.mode().name()).isEqualTo("HTTP_SERVICE");
        assertThat(api.root()).isEqualTo("components/api");
        assertThat(api.stackId()).isEqualTo(stackId);
        assertThat(response.templateSource().repository()).isEqualTo(repository);
    }

    @Test
    void anAdoptedStackTemplateWithoutItsDescriptorIsStillRefused() {
        Map<String, WebStackSettings> stacks = new HashMap<>(stackPins());
        stacks.put("aspnet-core", new WebStackSettings(true, "dotnet10-mstest", "Org/stack-without-descriptor", SHA));

        ScaffoldPreviewResponse response = initial(new Stack(ProgrammingLanguage.CSHARP, FrontendKind.NONE, null),
                stacks).preview("c1", "p1", adopt("aspnet-core"));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(response.diagnostics()).extracting(item -> item.code()).containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
    }

    @ParameterizedTest(name = "{0} + {1} is refused with {2}")
    @CsvSource({"CSHARP,spring-boot", "JAVA,aspnet-core", "CSHARP,spring-boot-jpa-h2", "JAVA,aspnet-core-efcore-sqlite"})
    void anAdoptionWithTheStackOfAnotherLanguageIsStillRefused(ProgrammingLanguage language, String stackId) {
        ScaffoldPreviewResponse response = initial(new Stack(language, FrontendKind.NONE, null), stackPins())
                .preview("c1", "p1", adopt(stackId));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(response.diagnostics()).extracting(item -> item.code()).containsExactly("STACK_TECHNOLOGY_MISMATCH");
    }

    @Test
    void aTypeScriptChallengeIsStillNotRepresentable() {
        ScaffoldPreviewResponse response = initial(new Stack(ProgrammingLanguage.TYPESCRIPT, FrontendKind.NONE, null),
                stackPins()).preview("c1", "p1", adopt(null));

        assertThat(response.diagnostics()).extracting(item -> item.code()).containsExactly("STACK_NOT_REPRESENTABLE");
    }

    // ------------------------------------------------------------------------------------------------------------

    private static Baseline baseline() {
        return new Baseline(UUID.fromString("00000000-0000-0000-0000-000000000001"), MAIN, TESTS);
    }

    private static List<TemplateRefExpectation> refs() {
        return List.of(new TemplateRefExpectation("refs/heads/main", MAIN),
                new TemplateRefExpectation("refs/heads/tests", TESTS));
    }

    private static CompositionDocument document(ScaffoldPreviewResponse response) {
        return CompositionParser.parsePublic(response.proposedFiles().get(0).content()
                .getBytes(StandardCharsets.UTF_8)).document();
    }
}
