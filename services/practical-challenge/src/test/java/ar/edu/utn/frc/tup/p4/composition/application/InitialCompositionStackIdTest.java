package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.application.ChallengeStacks.ChallengeStack;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldProposal;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Stack;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.web.InitialCompositionRequest;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest.TemplateRefExpectation;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** The initial composition may carry the stack chosen in the creation screen; without one it is unchanged. */
class InitialCompositionStackIdTest {

    private static final CompositionLimits LIMITS = new CompositionLimits(6);

    private static final String MAIN = "a".repeat(40);

    private static final String TESTS = "b".repeat(40);

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String LEGACY_OUTPUT = "{\n  \"composition_version\" : 2,\n  \"catalog_version\" : 1,\n"
            + "  \"components\" : [ {\n    \"id\" : \"api\",\n    \"technology_id\" : \"java\",\n"
            + "    \"runtime_ref\" : \"java\",\n    \"function\" : \"BACKEND\",\n    \"mode\" : \"CONSOLE\",\n"
            + "    \"root\" : \".\",\n    \"tasks\" : [ {\n      \"id\" : \"run\",\n      \"kind\" : \"RUN\"\n"
            + "    }, {\n      \"id\" : \"test\",\n      \"kind\" : \"TEST\"\n    } ],\n"
            + "    \"depends_on\" : [ ],\n    \"tests\" : [ ]\n  } ]\n}\n";

    private final InitialCompositionPlanner planner = new InitialCompositionPlanner(LIMITS);

    private static ScaffoldProposal plan(InitialCompositionPlanner planner, Stack stack, String stackId,
            java.util.function.Function<CompositionDocument, List<CompositionDiagnostic>> check) {
        return planner.plan(stack, 1,
                part -> Optional.of(new Chosen("java".equals(part.technologyId()) ? "java" : "node", part.mode())),
                null, Set.of("pom.xml", "frontend/package.json"),
                (technology, function) -> "java".equals(technology) ? List.of("pom.xml") : List.of("package.json"),
                new InitialCompositionPlanner.StackChoice(stackId, check));
    }

    private static CompositionDocument parse(ScaffoldProposal proposal) {
        return CompositionParser.parsePublic(proposal.files().get(0).content().getBytes(StandardCharsets.UTF_8))
                .document();
    }

    @Test
    void withoutAStackIdTheOutputIsByteForByteTheSameAsBefore() {
        Stack java = new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null);

        assertThat(plan(planner, java, null, document -> List.of()).files().get(0).content())
                .isEqualToNormalizingNewlines(LEGACY_OUTPUT);
        assertThat(planner.plan(java, 1, part -> Optional.of(new Chosen("java", part.mode())), null,
                Set.of("pom.xml"), (technology, function) -> List.of("pom.xml")).files().get(0).content())
                .isEqualToNormalizingNewlines(LEGACY_OUTPUT);
    }

    @Test
    void theChosenStackIsWrittenOnTheSingleComponentThatRunsAsAnHttpService() {
        ScaffoldProposal proposal = plan(planner, new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null),
                "spring-boot", document -> List.of());

        assertThat(proposal.proposed()).isTrue();
        CompositionDocument document = parse(proposal);
        assertThat(document.components()).hasSize(1);
        assertThat(document.components().get(0).stackId()).isEqualTo("spring-boot");
        assertThat(document.components().get(0).mode()).isEqualTo(ExecutionMode.HTTP_SERVICE);
        assertThat(document.components().get(0).root()).isEqualTo("components/api");
    }

    @Test
    void theFilesOfAStackComponentComeFromItsTemplateSoTheDraftNeedsNoneAtTheRoot() {
        ScaffoldProposal proposal = planner.plan(new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null), 1,
                part -> Optional.of(new Chosen("java", part.mode())), null, Set.of(),
                (technology, function) -> List.of("pom.xml"),
                new InitialCompositionPlanner.StackChoice("spring-boot", document -> List.of()));

        assertThat(proposal.proposed()).isTrue();
        assertThat(proposal.files()).hasSize(1);
    }

    @Test
    void aStackIsWrittenOnTheBackendComponentOfAChallengeWithAFrontend() {
        ScaffoldProposal proposal = plan(planner, new Stack(ProgrammingLanguage.JAVA, FrontendKind.ANGULAR, null),
                "spring-boot", document -> List.of());

        assertThat(proposal.proposed()).isTrue();
        CompositionDocument document = parse(proposal);
        assertThat(document.components()).hasSize(2);
        CompositionDocument.Component api = document.components().get(0);
        assertThat(api.id()).isEqualTo("api");
        assertThat(api.stackId()).isEqualTo("spring-boot");
        assertThat(api.mode()).isEqualTo(ExecutionMode.HTTP_SERVICE);
        assertThat(api.root()).isEqualTo("components/api");
        CompositionDocument.Component web = document.components().get(1);
        assertThat(web.id()).isEqualTo("web");
        assertThat(web.stackId()).isNull();
        assertThat(web.function()).isEqualTo(ExecutionFunction.FRONTEND);
        assertThat(web.mode()).isEqualTo(ExecutionMode.BROWSER_DEV_SERVER);
        assertThat(web.root()).isEqualTo("frontend");
    }

    @Test
    void aCSharpStackIsWrittenOnItsBackendAndKeepsTheFrontendUnderFrontend() throws Exception {
        ScaffoldProposal proposal = planner.plan(
                new Stack(ProgrammingLanguage.CSHARP, FrontendKind.ANGULAR, null), 1,
                part -> Optional.of(new Chosen("csharp".equals(part.technologyId()) ? "dotnet" : "node",
                        part.mode())),
                null, Set.of("frontend/package.json"),
                (technology, function) -> "csharp".equals(technology) ? List.of("app.csproj")
                        : List.of("package.json"),
                new InitialCompositionPlanner.StackChoice("aspnet-core", document -> List.of()));

        assertThat(proposal.proposed()).isTrue();
        CompositionDocument document = parse(proposal);
        assertThat(document.components()).hasSize(2);
        CompositionDocument.Component api = document.components().get(0);
        assertThat(api.id()).isEqualTo("api");
        assertThat(api.technologyId()).isEqualTo("csharp");
        assertThat(api.function()).isEqualTo(ExecutionFunction.BACKEND);
        assertThat(api.mode()).isEqualTo(ExecutionMode.HTTP_SERVICE);
        assertThat(api.root()).isEqualTo("components/api");
        assertThat(api.stackId()).isEqualTo("aspnet-core");
        CompositionDocument.Component web = document.components().get(1);
        assertThat(web.id()).isEqualTo("web");
        assertThat(web.technologyId()).isEqualTo("angular");
        assertThat(web.function()).isEqualTo(ExecutionFunction.FRONTEND);
        assertThat(web.mode()).isEqualTo(ExecutionMode.BROWSER_DEV_SERVER);
        assertThat(web.root()).isEqualTo("frontend");
        assertThat(web.stackId()).isNull();
    }

    @Test
    void theFrontendOfAStackChallengeStillNeedsItsLayoutFiles() {
        ScaffoldProposal proposal = planner.plan(new Stack(ProgrammingLanguage.JAVA, FrontendKind.ANGULAR, null), 1,
                part -> Optional.of(new Chosen("java".equals(part.technologyId()) ? "java" : "node", part.mode())),
                null, Set.of("pom.xml"),
                (technology, function) -> "java".equals(technology) ? List.of("pom.xml") : List.of("package.json"),
                new InitialCompositionPlanner.StackChoice("spring-boot", document -> List.of()));

        assertThat(proposal.proposed()).isFalse();
        assertThat(proposal.diagnostics()).extracting(item -> item.code())
                .containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
        assertThat(proposal.diagnostics().get(0).message()).contains("frontend/package.json");
    }

    @Test
    void aStackStillCannotStandForAFrontendOnlyComponent() {
        ScaffoldProposal proposal = plan(planner, new Stack(ProgrammingLanguage.JAVASCRIPT, FrontendKind.NONE,
                ExecutionFunction.FRONTEND), "spring-boot", document -> List.of());

        assertThat(proposal.proposed()).isFalse();
        assertThat(proposal.diagnostics()).extracting(item -> item.code())
                .containsExactly("STACK_ID_REQUIRES_SINGLE_COMPONENT");
    }

    @Test
    void theProblemsTheStackCheckReportsRefuseTheProposal() {
        ScaffoldProposal proposal = plan(planner, new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null),
                "quarkus", document -> List.of(new CompositionDiagnostic("STACK_ID_UNKNOWN", "api", "unknown")));

        assertThat(proposal.proposed()).isFalse();
        assertThat(proposal.diagnostics()).extracting(item -> item.code()).containsExactly("STACK_ID_UNKNOWN");
        assertThat(proposal.diagnostics().get(0).field()).isEqualTo("stack_id");
    }

    @Test
    void withoutAStackIdAProblemTheStackCheckReportsIsHonouredAndPointsAtTheTechnology() {
        // An initial composition without a stack id cannot carry an HTTP service: version 1 projects the backend
        // as a console program, so the multi-service limit is unreachable there. The check still runs, so any
        // other problem the deployment reports about the derived document refuses the preview.
        ScaffoldProposal proposal = planner.plan(new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null), 1,
                part -> Optional.of(new Chosen("java", part.mode())), null, Set.of("pom.xml"),
                (technology, function) -> List.of("pom.xml"),
                new InitialCompositionPlanner.StackChoice(null, document -> List.of(
                        new CompositionDiagnostic("STACK_MULTI_SERVICE_UNAVAILABLE", "api",
                                "more than 1 HTTP services are unavailable"))));

        assertThat(proposal.proposed()).isFalse();
        assertThat(proposal.diagnostics()).extracting(item -> item.code())
                .containsExactly("STACK_MULTI_SERVICE_UNAVAILABLE");
        assertThat(proposal.diagnostics().get(0).field()).isEqualTo("technology_id");
        assertThat(proposal.files()).isEmpty();
    }

    @Test
    void withoutAStackIdTheSingleConsoleBackendIsStillProposed() {
        ScaffoldProposal proposal = planner.plan(new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null), 1,
                part -> Optional.of(new Chosen("java", part.mode())), null, Set.of("pom.xml"),
                (technology, function) -> List.of("pom.xml"),
                new InitialCompositionPlanner.StackChoice(null, new ComponentStackPolicy(null)::problems));

        assertThat(proposal.proposed()).isTrue();
        assertThat(proposal.files().get(0).content()).isEqualToNormalizingNewlines(LEGACY_OUTPUT);
    }

    @Test
    void aMalformedStackIdIsRefusedByTheValidator() {
        ScaffoldProposal proposal = plan(planner, new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null),
                "Not A Stack", document -> List.of());

        assertThat(proposal.proposed()).isFalse();
        assertThat(proposal.diagnostics()).extracting(item -> item.code())
                .containsExactly("COMPOSITION_DOCUMENT_INVALID");
    }

    private static final List<WorkspaceFile> STACK_TEMPLATE = List.of(new WorkspaceFile("pom.xml", "<project/>"),
            new WorkspaceFile("src/main/App.java", "class App {}"), new WorkspaceFile("tests/Hidden.java", "x"));

    private static final List<WorkspaceFile> EXAMPLES_TEMPLATE = List.of(new WorkspaceFile("pom.xml", "<project/>"),
            new WorkspaceFile("src/main/App.java", "class App {}"),
            new WorkspaceFile("examples/src/main/java/ExampleController.java", "class ExampleController {}"),
            new WorkspaceFile("examples/README.md", "example"));

    private static InitialCompositionService service(Map<String, WebStackSettings> settings, Stack stack) {
        return service(settings, stack, STACK_TEMPLATE, List.of("pom.xml"));
    }

    private static InitialCompositionService service(Map<String, WebStackSettings> settings, Stack stack,
            List<WorkspaceFile> template, List<String> required) {
        WebStackAvailabilityService availability = new WebStackAvailabilityService(
                WebStackAvailabilityServiceTestSupport::contract, definition -> Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get);
        CompositionCapabilityService capabilities = new CompositionCapabilityService(definition -> Optional.empty(),
                LIMITS, definition -> true, availability);
        PracticalChallengeJpaRepository challenges = org.mockito.Mockito.mock(PracticalChallengeJpaRepository.class);
        Baseline baseline = new Baseline(UUID.fromString("00000000-0000-0000-0000-000000000001"), MAIN, TESTS);
        return new InitialCompositionService((challengeId, professorId) -> new CanonicalTemplate(baseline,
                List.of(new WorkspaceFile("pom.xml", "<project/>"))),
                challengeId -> Optional.of(new ChallengeStack(true, stack)), capabilities,
                (technologyId, function) -> required, new InitialCompositionPlanner(LIMITS),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> template),
                challenges);
    }

    private static InitialCompositionRequest request(String stackId) {
        return new InitialCompositionRequest(List.of(new TemplateRefExpectation("refs/heads/main", MAIN),
                new TemplateRefExpectation("refs/heads/tests", TESTS)), null, stackId);
    }

    private static InitialCompositionRequest request(String stackId, boolean includeExamples) {
        return new InitialCompositionRequest(request(stackId).expectedRefs(), null, stackId, includeExamples);
    }

    private static Map<String, WebStackSettings> springOn() {
        return Map.of("spring-boot", new WebStackSettings(true, "java21-spring", "org/t", SHA));
    }

    @Test
    void theServiceProposesTheStackWhenTheDeploymentMakesItAvailable() {
        ScaffoldPreviewResponse response = service(springOn(), new Stack(ProgrammingLanguage.JAVA,
                FrontendKind.NONE, null)).preview("c1", "p1", request("spring-boot"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles().get(0).content()).contains("\"stack_id\" : \"spring-boot\"");
    }

    @Test
    void theServiceRefusesAStackTheDeploymentDoesNotEnableOrDoesNotKnow() {
        Stack java = new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null);

        ScaffoldPreviewResponse off = service(Map.of(), java).preview("c1", "p1", request("spring-boot"));
        ScaffoldPreviewResponse unknown = service(springOn(), java).preview("c1", "p1", request("quarkus"));
        ScaffoldPreviewResponse mismatch = service(springOn(), new Stack(ProgrammingLanguage.CSHARP,
                FrontendKind.NONE, null)).preview("c1", "p1", request("spring-boot"));

        assertThat(off.status()).isEqualTo("REJECTED");
        assertThat(off.diagnostics()).extracting(item -> item.code()).containsExactly("STACK_UNAVAILABLE");
        assertThat(off.diagnostics()).extracting(item -> item.repairable()).containsExactly(false);
        assertThat(unknown.diagnostics()).extracting(item -> item.code()).containsExactly("STACK_ID_UNKNOWN");
        assertThat(unknown.diagnostics()).extracting(item -> item.repairable()).containsExactly(true);
        assertThat(mismatch.diagnostics()).extracting(item -> item.code())
                .containsExactly("STACK_TECHNOLOGY_MISMATCH");
        assertThat(mismatch.diagnostics()).extracting(item -> item.repairable()).containsExactly(true);
    }

    @Test
    void theServiceWithoutAStackIdStillProposesTheLegacyConsoleComponent() {
        ScaffoldPreviewResponse response = service(springOn(), new Stack(ProgrammingLanguage.JAVA,
                FrontendKind.NONE, null)).preview("c1", "p1", request(null));

        assertThat(response.proposedFiles().get(0).content()).isEqualToNormalizingNewlines(LEGACY_OUTPUT);
    }

    @Test
    void theStackTemplateIsScaffoldedUnderTheFolderOfTheComponentWithoutItsPrivateFiles() {
        ScaffoldPreviewResponse response = service(springOn(), new Stack(ProgrammingLanguage.JAVA,
                FrontendKind.NONE, null)).preview("c1", "p1", request("spring-boot"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(".tpi/composition.json",
                "components/api/pom.xml", "components/api/src/main/App.java");
        assertThat(response.proposedFiles().get(0).content()).contains("\"root\" : \"components/api\"");
        assertThat(response.templateSource().repository()).isEqualTo("org/t");
        assertThat(response.templateSource().commitSha()).isEqualTo(SHA);
    }

    @Test
    void aStackTemplateThatLacksItsLayoutFilesOrCollidesWithTheDraftIsRefused() {
        Stack java = new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null);

        ScaffoldPreviewResponse lacking = service(springOn(), java, STACK_TEMPLATE, List.of("pom.xml", "mvnw"))
                .preview("c1", "p1", request("spring-boot"));
        ScaffoldPreviewResponse collides = service(springOn(), java).preview("c1", "p1", new InitialCompositionRequest(
                request("spring-boot").expectedRefs(), new ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest
                        .Draft(null, null, List.of("pom.xml", "components/api/pom.xml")), "spring-boot"));

        assertThat(lacking.status()).isEqualTo("REJECTED");
        assertThat(lacking.diagnostics()).extracting(item -> item.code()).containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
        assertThat(collides.diagnostics()).extracting(item -> item.code()).containsExactly("PATH_EXISTS");
    }

    @Test
    void withoutAStackIdNoTemplateIsReadAndOnlyTheCompositionIsProposed() {
        ScaffoldPreviewResponse response = service(springOn(), new Stack(ProgrammingLanguage.JAVA,
                FrontendKind.NONE, null)).preview("c1", "p1", request(null));

        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(".tpi/composition.json");
        assertThat(response.templateSource()).isNull();
    }

    @Test
    void theExamplesOfTheStackTemplateAreCopiedAtTheirStrippedPathsWhenAsked() {
        ScaffoldPreviewResponse response = service(springOn(), new Stack(ProgrammingLanguage.JAVA,
                FrontendKind.NONE, null), EXAMPLES_TEMPLATE, List.of("pom.xml"))
                .preview("c1", "p1", request("spring-boot", true));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "components/api/README.md", "components/api/pom.xml",
                "components/api/src/main/App.java", "components/api/src/main/java/ExampleController.java");
        assertThat(response.proposedFiles()).extracting(file -> file.path())
                .noneMatch(path -> path.startsWith("components/api/examples/"));
        assertThat(response.proposedFiles().stream()
                .filter(file -> file.path().endsWith("ExampleController.java"))
                .map(file -> file.content())).containsExactly("class ExampleController {}");
    }

    @Test
    void withoutTheFlagNoExampleFileIsCopiedAndTheFileSetIsTheSameAsBefore() {
        Stack java = new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null);

        ScaffoldPreviewResponse today = service(springOn(), java).preview("c1", "p1", request("spring-boot"));
        ScaffoldPreviewResponse withExamples = service(springOn(), java, EXAMPLES_TEMPLATE, List.of("pom.xml"))
                .preview("c1", "p1", request("spring-boot"));

        assertThat(today.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "components/api/pom.xml", "components/api/src/main/App.java");
        assertThat(withExamples.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "components/api/pom.xml", "components/api/src/main/App.java");
    }

    @Test
    void aTemplateWithoutExamplesIsAcceptedWithTheFlagOnAndAddsNothing() {
        ScaffoldPreviewResponse response = service(springOn(), new Stack(ProgrammingLanguage.JAVA,
                FrontendKind.NONE, null)).preview("c1", "p1", request("spring-boot", true));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(
                ".tpi/composition.json", "components/api/pom.xml", "components/api/src/main/App.java");
    }

    @Test
    void anExampleThatCollidesWithTheDraftIsRefusedNotOverwritten() {
        ScaffoldPreviewResponse response = service(springOn(), new Stack(ProgrammingLanguage.JAVA,
                FrontendKind.NONE, null), EXAMPLES_TEMPLATE, List.of("pom.xml")).preview("c1", "p1",
                new InitialCompositionRequest(request("spring-boot", true).expectedRefs(),
                        new ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Draft(null, null,
                                List.of("components/api/src/main/java/ExampleController.java")),
                        "spring-boot", true));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(response.diagnostics()).extracting(item -> item.code()).containsExactly("PATH_EXISTS");
        assertThat(response.proposedFiles()).isEmpty();
    }

    private static final Map<String, WebStackSettings> BOTH_ON = Map.of(
            "spring-boot", new WebStackSettings(true, "java21-spring", "org/t", SHA),
            "aspnet-core", new WebStackSettings(true, "dotnet10-mstest", "org/t", SHA));

    private static PracticalChallengeEntity persisted(String stackId, boolean componentsLayout) {
        return PracticalChallengeEntity.builder().id("c1").stackId(stackId).componentsLayout(componentsLayout)
                .build();
    }

    /** A service whose challenge row carries the given stack and whose template reads are counted. */
    private static InitialCompositionService persistedService(Stack stack, PracticalChallengeEntity row,
            AtomicInteger templateReads, List<String> required) {
        WebStackAvailabilityService availability = new WebStackAvailabilityService(
                WebStackAvailabilityServiceTestSupport::contract, definition -> Optional.empty(),
                new WebStackTemplateSources(BOTH_ON::get, (repository, commit, organization) -> List.of()),
                BOTH_ON::get);
        CompositionCapabilityService capabilities = new CompositionCapabilityService(definition -> Optional.empty(),
                LIMITS, definition -> true, availability);
        PracticalChallengeJpaRepository challenges = org.mockito.Mockito.mock(PracticalChallengeJpaRepository.class);
        org.mockito.Mockito.when(challenges.findById("c1")).thenReturn(Optional.ofNullable(row));
        Baseline baseline = new Baseline(UUID.fromString("00000000-0000-0000-0000-000000000001"), MAIN, TESTS);
        return new InitialCompositionService((challengeId, professorId) -> new CanonicalTemplate(baseline,
                List.of(new WorkspaceFile("components/api/pom.xml", "<project/>"))),
                challengeId -> Optional.of(new ChallengeStack(true, stack)), capabilities,
                (technologyId, function) -> required, new InitialCompositionPlanner(LIMITS),
                new WebStackTemplateSources(BOTH_ON::get, (repository, commit, organization) -> {
                    templateReads.incrementAndGet();
                    return STACK_TEMPLATE;
                }), challenges);
    }

    private static InitialCompositionRequest draftRequest(String stackId, String... paths) {
        return new InitialCompositionRequest(request(null).expectedRefs(),
                new ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Draft(null, null,
                        List.of(paths)), stackId);
    }

    @Test
    void aChallengeWithAPersistedStackAndComponentsLayoutProposesOnlyTheCompositionWithoutAStackId() {
        AtomicInteger reads = new AtomicInteger();
        ScaffoldPreviewResponse response = persistedService(new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE,
                null), persisted("spring-boot", true), reads, List.of("pom.xml"))
                .preview("c1", "p1", draftRequest(null, "components/api/pom.xml", "components/api/src/main/App.java"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(".tpi/composition.json");
        assertThat(response.proposedFiles().get(0).content()).contains("\"stack_id\" : \"spring-boot\"")
                .contains("\"root\" : \"components/api\"").contains("\"mode\" : \"HTTP_SERVICE\"");
        assertThat(response.templateSource()).isNull();
        assertThat(reads.get()).isZero();
    }

    @Test
    void theSameHoldsForAnAspNetStackSoTheFixIsNotCSharpSpecific() {
        AtomicInteger reads = new AtomicInteger();
        ScaffoldPreviewResponse response = persistedService(new Stack(ProgrammingLanguage.CSHARP,
                FrontendKind.NONE, null), persisted("aspnet-core", true), reads, List.of("app.csproj"))
                .preview("c1", "p1", draftRequest(null, "components/api/src/Exercise/Exercise.csproj"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(".tpi/composition.json");
        assertThat(response.proposedFiles().get(0).content()).contains("\"stack_id\" : \"aspnet-core\"")
                .contains("\"technology_id\" : \"csharp\"").contains("\"root\" : \"components/api\"");
        assertThat(reads.get()).isZero();
    }

    @Test
    void theFrontendOfAPersistedStackChallengeKeepsItsFolderAndItsOwnLayoutCheck() {
        AtomicInteger reads = new AtomicInteger();
        InitialCompositionService service = persistedService(new Stack(ProgrammingLanguage.JAVA,
                FrontendKind.ANGULAR, null), persisted("spring-boot", true), reads, List.of("package.json"));

        ScaffoldPreviewResponse proposed = service.preview("c1", "p1",
                draftRequest(null, "components/api/pom.xml", "frontend/package.json"));
        ScaffoldPreviewResponse incomplete = service.preview("c1", "p1",
                draftRequest(null, "components/api/pom.xml"));

        assertThat(proposed.status()).isEqualTo("PROPOSED");
        assertThat(proposed.proposedFiles()).extracting(file -> file.path()).containsExactly(".tpi/composition.json");
        assertThat(proposed.proposedFiles().get(0).content()).contains("\"stack_id\" : \"spring-boot\"")
                .contains("\"root\" : \"components/api\"").contains("\"root\" : \"frontend\"");
        assertThat(incomplete.status()).isEqualTo("REJECTED");
        assertThat(incomplete.diagnostics()).extracting(item -> item.code())
                .containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
        assertThat(reads.get()).isZero();
    }

    @Test
    void aChallengeWithoutAPersistedStackOrWithoutComponentsLayoutKeepsTodaysBehavior() {
        Stack java = new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null);

        for (PracticalChallengeEntity row : new PracticalChallengeEntity[] {persisted(null, true),
            persisted("spring-boot", false), null}) {
            ScaffoldPreviewResponse response = persistedService(java, row, new AtomicInteger(), List.of("pom.xml"))
                    .preview("c1", "p1", draftRequest(null, "components/api/pom.xml"));

            assertThat(response.status()).isEqualTo("REJECTED");
            assertThat(response.diagnostics()).extracting(item -> item.code())
                    .containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
        }
        ScaffoldPreviewResponse root = persistedService(java, persisted(null, true), new AtomicInteger(),
                List.of("pom.xml")).preview("c1", "p1", draftRequest(null, "pom.xml"));
        assertThat(root.proposedFiles().get(0).content()).isEqualToNormalizingNewlines(LEGACY_OUTPUT);
    }

    @Test
    void anExplicitStackIdKeepsItsPreviousProposalEvenWhenTheRowCarriesAnotherStack() {
        AtomicInteger reads = new AtomicInteger();
        ScaffoldPreviewResponse response = persistedService(new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE,
                null), persisted("aspnet-core", true), reads, List.of("pom.xml"))
                .preview("c1", "p1", draftRequest("spring-boot", "pom.xml"));

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles()).extracting(file -> file.path()).containsExactly(".tpi/composition.json",
                "components/api/pom.xml", "components/api/src/main/App.java");
        assertThat(response.proposedFiles().get(0).content()).contains("spring-boot").doesNotContain("aspnet-core");
        assertThat(reads.get()).isEqualTo(1);
    }

    @Test
    void aPersistedStackTheDeploymentNoLongerEnablesKeepsTheStackDiagnostics() {
        PracticalChallengeEntity row = persisted("spring-boot", true);
        InitialCompositionService off = new InitialCompositionService(
                (challengeId, professorId) -> new CanonicalTemplate(new Baseline(
                        UUID.fromString("00000000-0000-0000-0000-000000000001"), MAIN, TESTS), List.of()),
                challengeId -> Optional.of(new ChallengeStack(true, new Stack(ProgrammingLanguage.JAVA,
                        FrontendKind.NONE, null))),
                new CompositionCapabilityService(definition -> Optional.empty(), LIMITS, definition -> true,
                        new WebStackAvailabilityService(WebStackAvailabilityServiceTestSupport::contract,
                                definition -> Optional.empty(), new WebStackTemplateSources(id -> null,
                                        (repository, commit, organization) -> List.of()), id -> null)),
                (technologyId, function) -> List.of("pom.xml"), new InitialCompositionPlanner(LIMITS), null,
                challengesReturning(row));

        ScaffoldPreviewResponse response = off.preview("c1", "p1", draftRequest(null, "components/api/pom.xml"));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(response.diagnostics()).extracting(item -> item.code()).containsExactly("STACK_UNAVAILABLE");
    }

    private static PracticalChallengeJpaRepository challengesReturning(PracticalChallengeEntity row) {
        PracticalChallengeJpaRepository challenges = org.mockito.Mockito.mock(PracticalChallengeJpaRepository.class);
        org.mockito.Mockito.when(challenges.findById("c1")).thenReturn(Optional.of(row));
        return challenges;
    }
}
