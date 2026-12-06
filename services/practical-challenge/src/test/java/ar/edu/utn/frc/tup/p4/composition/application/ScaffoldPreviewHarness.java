package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.PinnedComponentTemplateSources;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Draft;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.DraftFile;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Intent;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchProfileResolver;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SpringContractStacks;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties.FrontendSettings;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties.Settings;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractMode;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractProperties;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractService;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest.TemplateRefExpectation;

import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * The add-component preview the editor calls, over a saved template, with
 * every web stack of the contract pinned, so a test of another package can
 * run preview, apply the proposal to the draft and save that draft.
 */
public final class ScaffoldPreviewHarness {

    /** Sha of the saved main branch the editor observed. */
    public static final String MAIN = "a".repeat(40);

    /** Sha of the saved tests branch the editor observed. */
    public static final String TESTS = "b".repeat(40);

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String CHALLENGE = "c1";

    private static final String JAVA_MAIN = "src/main/java/ar/edu/utn/Main.java";

    private static final String CSHARP_PROJECT = "src/Exercise/Exercise.csproj";

    private static final CompositionLimits LIMITS = new CompositionLimits(6, 2,
            CompositionLimits.DEFAULT_MAX_SELECTED_COMPONENTS);

    private static final ComponentLayouts LAYOUTS = new ComponentLayouts() {
        @Override
        public List<String> requiredFiles(String technologyId, ExecutionFunction function) {
            return stackRequiredFiles(technologyId, function);
        }

        @Override
        public List<String> stackRequiredFiles(String technologyId, ExecutionFunction function) {
            if (function == ExecutionFunction.FRONTEND) {
                return List.of("package.json");
            }
            return switch (technologyId) {
                case "java" -> List.of("pom.xml");
                case "csharp" -> List.of(CSHARP_PROJECT);
                default -> List.of("package.json");
            };
        }
    };

    private ScaffoldPreviewHarness() {
    }

    /**
     * Asks the preview to add a component, the way the add dialog does.
     * @param saved the files of both branches of the saved revision
     * @param request the request of the dialog
     * @param workspace the service whose save rules judge the proposal
     * @return the answer of the preview
     */
    public static ScaffoldPreviewResponse preview(List<WorkspaceFile> saved, ScaffoldPreviewRequest request,
            WorkspaceService workspace) {
        return preview(saved, request, workspace, FrontendKind.NONE, null);
    }

    /**
     * Asks the preview to add a component, over a challenge with the given frontend kind.
     * @param saved the files of both branches of the saved revision
     * @param request the request of the dialog
     * @param workspace the service whose save rules judge the proposal
     * @param frontendKind the frontend kind of the challenge type
     * @return the answer of the preview
     */
    public static ScaffoldPreviewResponse preview(List<WorkspaceFile> saved, ScaffoldPreviewRequest request,
            WorkspaceService workspace, FrontendKind frontendKind) {
        return preview(saved, request, workspace, frontendKind, null);
    }

    /**
     * Asks the preview to add a component with an explicit grading contract.
     * @param saved the files of both branches of the saved revision
     * @param request the request of the dialog
     * @param workspace the service whose save rules judge the proposal
     * @param contract the grading contract service
     * @return the answer of the preview
     */
    public static ScaffoldPreviewResponse preview(List<WorkspaceFile> saved, ScaffoldPreviewRequest request,
            WorkspaceService workspace, GradingContractService contract) {
        return preview(saved, request, workspace, FrontendKind.NONE, contract);
    }

    /**
     * Asks the preview to add a component with an explicit frontend kind and grading contract.
     * @param saved the files of both branches of the saved revision
     * @param request the request of the dialog
     * @param workspace the service whose save rules judge the proposal
     * @param frontendKind the frontend kind of the challenge type
     * @param contract the grading contract service
     * @return the answer of the preview
     */
    public static ScaffoldPreviewResponse preview(List<WorkspaceFile> saved, ScaffoldPreviewRequest request,
            WorkspaceService workspace, FrontendKind frontendKind, GradingContractService contract) {
        return service(saved, workspace, frontendKind, contract).preview(CHALLENGE, "p1", request);
    }

    /**
     * The request of the add dialog, observing the saved refs.
     * @param technologyId catalog technology
     * @param function BACKEND or FRONTEND
     * @param id the component id
     * @param root the folder the dialog asks for
     * @param stackId web stack picked, null for none
     * @return the request, with no draft edit
     */
    public static ScaffoldPreviewRequest add(String technologyId, String function, String id, String root,
            String stackId) {
        return new ScaffoldPreviewRequest(List.of(new TemplateRefExpectation("refs/heads/main", MAIN),
                new TemplateRefExpectation("refs/heads/tests", TESTS)),
                new Intent(technologyId, function, id, root), null, false, stackId);
    }

    /**
     * The request of the add dialog over an edited draft: the editor sends
     * its composition, its evaluation, every path it holds and the files
     * whose content differs from the saved revision.
     * @param saved the files of the saved revision
     * @param draft the files the editor holds
     * @param technologyId catalog technology
     * @param function BACKEND or FRONTEND
     * @param id the component id
     * @param root the folder the dialog asks for
     * @param stackId web stack picked, null for none
     * @return the request
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public static ScaffoldPreviewRequest addOnDraft(List<WorkspaceFile> saved, List<WorkspaceFile> draft,
            String technologyId, String function, String id, String root, String stackId) {
        Map<String, String> before = new HashMap<>();
        saved.forEach(file -> before.put(file.path(), file.content()));
        List<DraftFile> edited = draft.stream()
                .filter(file -> !java.util.Objects.equals(before.get(file.path()), file.content()))
                .map(file -> new DraftFile(file.path(), file.content())).toList();
        Draft state = new Draft(textOf(draft, CompositionDocument.PATH), textOf(draft, EvaluationDocument.PATH),
                draft.stream().map(WorkspaceFile::path).toList(), edited);
        return new ScaffoldPreviewRequest(add(technologyId, function, id, root, stackId).expectedRefs(),
                new Intent(technologyId, function, id, root), state, false, stackId);
    }

    private static String textOf(List<WorkspaceFile> files, String path) {
        return files.stream().filter(file -> path.equals(file.path())).map(WorkspaceFile::content).findFirst()
                .orElse(null);
    }

    /**
     * The draft once the editor applies a proposal: the saved files without
     * the deleted paths and with the proposed files on top.
     * @param saved the files of the saved revision
     * @param response the proposal
     * @return the files of the draft
     */
    public static List<WorkspaceFile> applied(List<WorkspaceFile> saved, ScaffoldPreviewResponse response) {
        Map<String, WorkspaceFile> tree = new LinkedHashMap<>();
        saved.forEach(file -> tree.put(file.path(), file));
        response.proposedDeletedPaths().forEach(tree::remove);
        response.proposedFiles().forEach(file -> tree.put(file.path(),
                new WorkspaceFile(file.path(), file.content())));
        return List.copyOf(tree.values());
    }

    private static ComponentScaffoldService service(List<WorkspaceFile> saved, WorkspaceService workspace) {
        return service(saved, workspace, FrontendKind.NONE, null);
    }

    private static ComponentScaffoldService service(List<WorkspaceFile> saved, WorkspaceService workspace,
            FrontendKind frontendKind, GradingContractService contract) {
        Map<String, WebStackSettings> stacks = stackPins();
        WebStackAvailabilityService availability = new WebStackAvailabilityService(
                WebStackAvailabilityServiceTestSupport::contract, definition -> Optional.empty(),
                new WebStackTemplateSources(stacks::get, (repository, commit, organization) -> List.of()),
                stacks::get);
        CompositionCapabilityService capabilities = spy(new CompositionCapabilityService(
                definition -> Optional.empty(), LIMITS, definition -> true, availability));
        // This build does not verify a TypeScript console for the add dialog; it is granted here so its starter,
        // which a save of such a component has always stored, still goes through the whole preview.
        doReturn(Optional.of(new ComponentScaffoldPlanner.Chosen("node", ExecutionMode.CONSOLE)))
                .when(capabilities).chosen("typescript", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE);
        doReturn(Optional.empty()).when(capabilities)
                .unavailableReason("typescript", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE);
        CanonicalTemplate template = new CanonicalTemplate(new Baseline(
                UUID.fromString("00000000-0000-0000-0000-000000000001"), MAIN, TESTS), saved);
        PinnedComponentTemplateSources templates = new PinnedComponentTemplateSources(
                new BaseTemplateResolver(toolchains()), "Org/base-template", SHA,
                (repository, commit, organization) -> filesOf(repository));
        PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);
        when(challenges.findByIdWithCatalog(CHALLENGE)).thenReturn(Optional.of(challengeOf(saved, frontendKind)));
        ComponentScaffoldService service = new ComponentScaffoldService((challengeId, professorId) -> template,
                capabilities, templates, new WebStackTemplateSources(stacks::get,
                        (repository, commit, organization) -> filesOf(repository)), LAYOUTS,
                new ComponentScaffoldPlanner(LIMITS), challenges);
        service.setValidation(new CompositionValidationService(capabilities, LIMITS));
        service.setWorkspace(workspace);
        if (contract != null) {
            service.setGradingContract(contract);
        }
        return service;
    }

    /**
     * Builds a real grading contract service for preview and save verification.
     *
     * @return the contract service in mode ON with component stacks dispatch enabled
     */
    public static GradingContractService gradingContract() {
        return gradingContract(true);
    }

    /**
     * Builds a real grading contract service for preview and save verification with configurable component stacks dispatch.
     *
     * @param dispatchComponentStacks whether component stacks dispatch is active
     * @return the contract service in mode ON
     */
    public static GradingContractService gradingContract(boolean dispatchComponentStacks) {
        GradingContractProperties settings = new GradingContractProperties();
        settings.setMode(GradingContractMode.ON);
        ToolchainProperties.Settings csharp = new ToolchainProperties.Settings();
        csharp.setEnabled(true);
        csharp.setSandboxProfileId("dotnet10-mstest");
        ToolchainProperties.Settings javascript = new ToolchainProperties.Settings();
        javascript.setEnabled(true);
        javascript.setSandboxProfileId("node22-vitest");
        ToolchainRegistry registry = new ToolchainRegistry(
                List.of(new JavaToolchainModule(), new CSharpToolchainModule()),
                ToolchainProperties.of(Map.of("csharp", csharp, "javascript", javascript)));
        DispatchProfileResolver resolver = new DispatchProfileResolver(registry,
                SpringContractStacks.dispatch(dispatchComponentStacks));
        return new GradingContractService(resolver, settings);
    }

    private static PracticalChallengeEntity challengeOf(List<WorkspaceFile> saved) {
        return challengeOf(saved, FrontendKind.NONE);
    }

    private static PracticalChallengeEntity challengeOf(List<WorkspaceFile> saved, FrontendKind frontendKind) {
        CompositionDocument.Component first = saved.stream()
                .filter(file -> CompositionDocument.PATH.equals(file.path()))
                .map(file -> CompositionParser.parsePublic(file.content().getBytes(StandardCharsets.UTF_8))
                        .document())
                .findFirst().orElseThrow().components().get(0);
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().challengeType(
                ChallengeTypeEntity.builder()
                        .frontendKind(frontendKind == null ? FrontendKind.NONE : frontendKind)
                        .profile(ProfileEntity.builder().language(LanguageEntity.builder()
                                .name(first.technologyId().toUpperCase(Locale.ROOT)).build()).build()).build())
                .build();
        ReflectionTestUtils.setField(challenge, "stackId", first.stackId());
        ReflectionTestUtils.setField(challenge, "componentsLayout", first.stackId() != null);
        return challenge;
    }

    private static Map<String, WebStackSettings> stackPins() {
        Map<String, WebStackSettings> pins = new HashMap<>();
        pins.put("java-console", new WebStackSettings(true, "java21-junit", "Org/java-console", SHA));
        pins.put("csharp-console", new WebStackSettings(true, "dotnet10-mstest", "Org/csharp-console", SHA));
        pins.put("spring-boot", new WebStackSettings(true, "java21-spring", "Org/spring-boot", SHA));
        pins.put("spring-boot-jpa-h2", new WebStackSettings(true, "java21-spring", "Org/spring-boot-jpa-h2", SHA));
        pins.put("aspnet-core", new WebStackSettings(true, "dotnet10-mstest", "Org/aspnet-core", SHA));
        pins.put("aspnet-core-efcore-sqlite",
                new WebStackSettings(true, "dotnet10-mstest", "Org/aspnet-efcore", SHA));
        pins.put("javascript-frontend", new WebStackSettings(true, "node22-vitest", "Org/js-frontend", SHA));
        pins.put("typescript-frontend", new WebStackSettings(true, "node22-vitest", "Org/ts-frontend", SHA));
        pins.put("javascript-console", new WebStackSettings(true, "node22-vitest", "Org/js-console", SHA));
        pins.put("typescript-console", new WebStackSettings(true, "node22-vitest", "Org/ts-console", SHA));
        return pins;
    }

    private static ToolchainProperties toolchains() {
        Map<String, FrontendSettings> pins = new HashMap<>();
        for (String kind : List.of("angular", "typescript", "javascript", "static")) {
            FrontendSettings settings = new FrontendSettings();
            settings.setBaseTemplateRepository("Org/base-template-frontend-" + kind);
            settings.setBaseTemplateCommitSha(SHA);
            pins.put(kind, settings);
        }
        return ToolchainProperties.of(Map.of("java", language(null, pins),
                "csharp", language("Org/base-template-csharp", pins),
                "javascript", language("Org/base-template-javascript", Map.of())));
    }

    private static Settings language(String baseRepository, Map<String, FrontendSettings> frontends) {
        Settings settings = new Settings();
        settings.setBaseTemplateRepository(baseRepository);
        settings.setBaseTemplateCommitSha(baseRepository == null ? null : SHA);
        settings.setFrontend(frontends);
        return settings;
    }

    private static List<WorkspaceFile> filesOf(String repository) {
        if (repository.startsWith("Org/base-template-frontend-")) {
            return List.of(new WorkspaceFile("frontend/package.json", "{}"));
        }
        return switch (repository) {
            case "Org/base-template", "Org/spring-boot", "Org/spring-boot-jpa-h2", "Org/java-console" -> List.of(
                    new WorkspaceFile("pom.xml", "<project/>"), new WorkspaceFile(JAVA_MAIN, "class Main {}"));
            case "Org/base-template-csharp", "Org/csharp-console" -> List.of(
                    new WorkspaceFile(CSHARP_PROJECT, "<Project Sdk=\"Microsoft.NET.Sdk\" />"),
                    new WorkspaceFile("src/Exercise/Solution.cs", "class Solution {}"));
            case "Org/aspnet-core", "Org/aspnet-efcore" -> List.of(
                    new WorkspaceFile(CSHARP_PROJECT, "<Project Sdk=\"Microsoft.NET.Sdk.Web\" />"),
                    new WorkspaceFile("src/Exercise/Program.cs", "var app = 1;"));
            default -> List.of(new WorkspaceFile("package.json", "{}"));
        };
    }
}
