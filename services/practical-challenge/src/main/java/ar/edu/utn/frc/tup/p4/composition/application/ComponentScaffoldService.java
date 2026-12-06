package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldIntent;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldProposal;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse.BaselineView;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Draft;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Intent;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse.DiagnosticView;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse.ProposedFile;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse.TemplateSourceView;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest.TemplateRefExpectation;

import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Previews the files of a new component against the refs the professor's editor observed. It checks the
 * baseline exactly as the template save does, so a preview over a stale editor is refused instead of proposing
 * files that the save would then reject. The service only reads: Git is written solely by the ordinary template
 * save, with the same compare-and-swap, after the editor merges the proposal into its draft.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ComponentScaffoldService {

    /** Field of the intent that names the technology. */
    private static final String TECHNOLOGY_FIELD = "technology_id";

    /** Status of an accepted preview. */
    private static final String STATUS_PROPOSED = "PROPOSED";

    /** Status of a refused preview. */
    private static final String STATUS_REJECTED = "REJECTED";

    /** Where the canonical template comes from. */
    private final CanonicalTemplateSource canonical;

    /** What may run in this deployment. */
    private final CompositionCapabilityService capabilities;

    /** Immutable templates. */
    private final ComponentTemplateSources templates;

    /** Pinned templates of the web stacks. */
    private final WebStackTemplateSources stackTemplates;

    /** Required files of a toolchain layout. */
    private final ComponentLayouts layouts;

    /** Plans the files. */
    private final ComponentScaffoldPlanner planner;

    /** Source of the organization that owns the challenge the preview reads Git for. */
    private final PracticalChallengeJpaRepository challenges;

    /** Verdict of the composition files the save and the publication use, null when this deployment wires none. */
    private CompositionValidationService validation;

    /** Grading contract the save enforces, null when this deployment wires none. */
    private GradingContractService gradingContract;

    /** The completeness rule of the save, null when none is wired. */
    private ScaffoldDraftJudge.Completeness completeness;

    /** The save-time refusals the preview anticipates, null when none is wired. */
    private ScaffoldDraftJudge.SaveRefusals saveRefusals;

    /**
     * Creates the service.
     * @param canonicalSource the canonical template of a challenge
     * @param capabilityService what may run here
     * @param templateSources the pinned templates of the technologies
     * @param webStackTemplates the pinned templates of the web stacks
     * @param componentLayouts the layouts a template must satisfy
     * @param scaffoldPlanner plans the files
     * @param challengeRepository source of the challenge organization
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public ComponentScaffoldService(CanonicalTemplateSource canonicalSource,
            CompositionCapabilityService capabilityService, ComponentTemplateSources templateSources,
            WebStackTemplateSources webStackTemplates, ComponentLayouts componentLayouts,
            ComponentScaffoldPlanner scaffoldPlanner, PracticalChallengeJpaRepository challengeRepository) {
        this.canonical = canonicalSource;
        this.capabilities = capabilityService;
        this.templates = templateSources;
        this.stackTemplates = webStackTemplates;
        this.layouts = componentLayouts;
        this.planner = scaffoldPlanner;
        this.challenges = challengeRepository;
    }

    /**
     * Previews a component.
     * @param challengeId the challenge id
     * @param professorId the id of the calling professor
     * @param request the intent, the observed refs and the editor state
     * @return the proposal or the problems to repair; nothing was written
     */
    public ScaffoldPreviewResponse preview(String challengeId, String professorId, ScaffoldPreviewRequest request) {
        CanonicalTemplate template = canonical.read(challengeId, professorId);
        Baseline baseline = template.baseline();
        if (baseline == null) {
            return rejected(null, null, "BASELINE_UNAVAILABLE", null, "The challenge has no saved revision yet,"
                    + " so there is nothing to scaffold against", false);
        }
        BaselineView view = new BaselineView(baseline.versionId() == null ? null : baseline.versionId().toString(),
                baseline.mainSha(), baseline.testsSha());
        Optional<ScaffoldDiagnostic> refusal = baselineProblem(baseline, request.expectedRefs());
        if (refusal.isPresent()) {
            return rejected(view, null, refusal.get());
        }
        Intent intent = request.intent() == null ? new Intent(null, null, null, null) : request.intent();
        Optional<ExecutionFunction> function = functionOf(intent.function());
        ExecutionMode mode = function.map(item -> capabilities.modeFor(item, request.stackId()))
                .orElse(null);
        Optional<Chosen> chosen = function.flatMap(item -> capabilities.chosen(intent.technologyId(), item, mode));
        if (chosen.isEmpty()) {
            return rejected(view, null, capabilityProblem(intent.technologyId(), function.orElse(null), mode));
        }
        Draft draft = request.draft();
        String composition = Optional.ofNullable(draft).map(Draft::compositionJson)
                .orElseGet(() -> fileText(template.files(), CompositionDocument.PATH));
        Set<String> paths = Optional.ofNullable(draft).map(Draft::paths).<Set<String>>map(HashSet::new)
                .orElseGet(() -> template.files().stream().map(WorkspaceFile::path)
                        .collect(java.util.stream.Collectors.toSet()));
        PracticalChallengeEntity challenge = challenges.findByIdWithCatalog(challengeId).orElse(null);
        TemplateSource source = request.stackId() == null
                ? templates.resolve(intent.technologyId(), function.get(), backendLanguage(challenge, composition))
                : stackTemplates.resolve(request.stackId());
        UUID organizationId = Optional.ofNullable(challenge).map(PracticalChallengeEntity::getOrganizationId)
                .orElse(null);
        ScaffoldIntent scaffoldIntent = new ScaffoldIntent(intent.technologyId(), function.get(), intent.name(),
                intent.rootPath(), request.includeExamples(), request.stackId(), intent.displayName());
        String evaluation = Optional.ofNullable(draft).map(Draft::evaluationJson)
                .orElseGet(() -> fileText(template.files(), EvaluationDocument.PATH));
        ScaffoldProposal proposal = planner.plan(new ComponentScaffoldPlanner.PlanContext(scaffoldIntent,
                ImplicitEvaluation.withRootFrontendStack(composition, evaluation, capabilities::stackProblems), paths,
                chosen.get(), source,
                () -> templateFiles(source, organizationId, request.stackId()),
                requiredFiles(intent.technologyId(), function.get(), request.stackId()), capabilities::stackProblems,
                evaluation, capabilities::httpServicePort, Optional.ofNullable(challenge)
                        .map(ComponentTemplateSources::languageOf)
                        .map(language -> language.name().toLowerCase(Locale.ROOT)).orElse(null)));
        TemplateSourceView sourceView = source.verified()
                ? new TemplateSourceView(source.repository(), source.commitSha()) : null;
        if (!proposal.proposed()) {
            return new ScaffoldPreviewResponse(STATUS_REJECTED, view, sourceView, List.of(), List.of(),
                    proposal.diagnostics().stream().map(ComponentScaffoldService::diagnostic).toList());
        }
        RootComponentMove.Tree tree = new RootComponentMove.Tree(template.files(), editedContents(draft), paths);
        RootComponentMove.Applied moved = RootComponentMove.apply(proposal.files(), evaluation, tree);
        RootComponentMove.Applied applied = ScaffoldStarter.with(new RootComponentMove.Applied(
                ImplicitEvaluation.withGradingMap(moved.files(), evaluation, paths, tree::contentOf),
                moved.deletedPaths(), moved.diagnostics(), moved.warnings()), intent.name(),
                ScaffoldDraftJudge.draftOf(template.files(), draft == null ? null : draft.paths(),
                        editedContents(draft), composition), evaluation);
        applied = ScaffoldGradingProfile.aligned(applied, intent.name(),
                ScaffoldDraftJudge.draftOf(template.files(), draft == null ? null : draft.paths(),
                        editedContents(draft), composition),
                composition,
                json -> ScaffoldGradingProfile.dispatchProfileOf(challenge, gradingContract, json));
        List<ScaffoldDiagnostic> problems = applied.diagnostics().isEmpty()
                ? introducedBy(applied, challenge, template.files(), composition, evaluation, draft)
                : applied.diagnostics();
        if (!problems.isEmpty()) {
            return new ScaffoldPreviewResponse(STATUS_REJECTED, view, sourceView, List.of(), List.of(),
                    problems.stream().map(ComponentScaffoldService::diagnostic).toList());
        }
        return new ScaffoldPreviewResponse(STATUS_PROPOSED, view, sourceView,
                applied.files().stream().map(file -> new ProposedFile(file.path(), file.content())).toList(),
                applied.deletedPaths(), List.of(),
                java.util.stream.Stream.concat(proposal.warnings().stream(), applied.warnings().stream())
                        .map(ComponentScaffoldService::diagnostic).toList());
    }

    // The problems the proposal introduces in the draft, judged with the verdicts the save and the publication use.
    // The save refusals are judged over the editor's draft (saved files edited by it, minus what it deleted), with
    // the proposal applied on top and the proposed composition inside, so no provider read is needed to judge it.
    private List<ScaffoldDiagnostic> introducedBy(RootComponentMove.Applied applied,
            PracticalChallengeEntity challenge, List<WorkspaceFile> saved, String composition,
            String evaluation, Draft draft) {
        List<WorkspaceFile> drafted = ScaffoldDraftJudge.draftOf(saved,
                draft == null ? null : draft.paths(), editedContents(draft), composition);
        List<WorkspaceFile> proposed = ScaffoldDraftJudge.resulting(drafted, applied.deletedPaths(), applied.files());
        // A proposal may build on files only the draft holds (a starter an earlier add proposed), so the trees judged
        // are the draft and the draft with the proposal, not the saved revision.
        return new ScaffoldDraftJudge(validation, gradingContract, completeness, saveRefusals).introduced(
                new ScaffoldDraftJudge.Files(composition, evaluation, drafted,
                        ScaffoldDraftJudge.saveViewOf(saved, drafted)),
                new ScaffoldDraftJudge.Files(applied.files().get(0).content(),
                        ScaffoldDraftJudge.textOf(applied.files(), EvaluationDocument.PATH, evaluation),
                        proposed, ScaffoldDraftJudge.saveViewOf(saved, proposed)),
                challenge);
    }

    private static Map<String, String> editedContents(Draft draft) {
        Map<String, String> edited = new HashMap<>();
        if (draft != null && draft.files() != null) {
            draft.files().stream().filter(file -> file != null && file.path() != null && file.content() != null)
                    .forEach(file -> edited.put(file.path(), file.content()));
        }
        return edited;
    }

    /**
     * Wires the verdict the save and the publication use to judge a proposal. It is required: an application assembled
     * without it fails at startup instead of approving every proposal in silence.
     * @param validationService the stateless verdict of the composition files
     */
    @Autowired
    public void setValidation(CompositionValidationService validationService) {
        this.validation = validationService;
    }

    /**
     * Lets this deployment judge a proposal with the grading contract the save enforces.
     * @param contract the grading contract
     */
    @Autowired
    public void setGradingContract(GradingContractService contract) {
        this.gradingContract = contract;
    }


    /**
     * Lets this deployment judge a proposal with the completeness rule the save applies to a template.
     * @param workspace the workspace service whose rule the save uses
     */
    @Autowired
    public void setWorkspace(ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService workspace) {
        this.completeness = workspace::missingContentOf;
        this.saveRefusals = workspace::saveRefusalsOf;
    }
    /**
     * Files the template of the component must carry: the exercise layout of its technology when it names no stack,
     * the project descriptor of its technology when it names one. A stack template is a framework project, so it
     * carries neither the exercise main source nor the visible test scaffold of the student's starting project.
     * @param technologyId catalog technology
     * @param function the function of the component
     * @param stackId web stack the request names, null when it names none
     * @return the required files, relative to the component root
     */
    private List<String> requiredFiles(String technologyId, ExecutionFunction function, String stackId) {
        return stackId == null ? layouts.requiredFiles(technologyId, function)
                : layouts.stackRequiredFiles(technologyId, function);
    }

    /**
     * The backend language the frontend template of a component without a stack is read for: the one the composition
     * of the draft names ({@link ComponentTemplateSources#backendLanguageOf}), else the language the challenge was
     * created with. A stack component is scaffolded from the template of its stack instead, so it never receives the
     * files of a technology template that its stack does not run.
     * @param challenge the challenge whose language is the fallback
     * @param composition composition text of the draft, may be null or unreadable
     * @return the language, null when neither source names one
     */
    private ProgrammingLanguage backendLanguage(PracticalChallengeEntity challenge, String composition) {
        return ComponentTemplateSources.backendLanguage(declaredComposition(composition),
                () -> Optional.ofNullable(challenge).map(ComponentTemplateSources::languageOf).orElse(null));
    }

    private static CompositionDocument declaredComposition(String composition) {
        if (composition == null || composition.isBlank()) {
            return null;
        }
        try {
            return CompositionParser.parsePublic(composition.getBytes(StandardCharsets.UTF_8)).document();
        } catch (InvalidCompositionException unreadable) {
            return null;
        }
    }

    /**
     * Reads the files of the template the proposal came from.
     * @param source the pinned template
     * @param organizationId persisted organization the read is scoped to
     * @param stackId web stack the professor picked, null when the component names none
     * @return the public files of the template
     */
    private List<WorkspaceFile> templateFiles(TemplateSource source, UUID organizationId, String stackId) {
        return stackId == null ? templates.read(source, organizationId) : stackTemplates.read(source, organizationId);
    }

    private static Optional<ScaffoldDiagnostic> baselineProblem(Baseline baseline,
            List<TemplateRefExpectation> expected) {
        return switch (ExpectedRefs.check(baseline, expected)) {
            case CURRENT -> Optional.empty();
            case INCOMPLETE -> Optional.of(new ScaffoldDiagnostic("EXPECTED_REFS_REQUIRED", null, null,
                    "Both refs/heads/main and refs/heads/tests are required, with the zero sha for an absent branch",
                    true));
            case STALE -> Optional.of(new ScaffoldDiagnostic("BASELINE_STALE", null, null,
                    "The template changed since the editor loaded it; reload it and ask again, the draft is"
                            + " untouched", true));
        };
    }

    private static Optional<ExecutionFunction> functionOf(String name) {
        try {
            return name == null ? Optional.empty() : Optional.of(ExecutionFunction.valueOf(name));
        } catch (IllegalArgumentException unknown) {
            return Optional.empty();
        }
    }

    /**
     * Why the technology cannot be added in the mode the request implies: unsupported when the catalog has no such
     * function for it, otherwise the reason this deployment gives for that exact mode.
     * @param technologyId catalog technology
     * @param function the function, null when the request names none or an unknown one
     * @param mode the mode the request implies, null with the function
     * @return the diagnostic
     */
    private ScaffoldDiagnostic capabilityProblem(String technologyId, ExecutionFunction function, ExecutionMode mode) {
        Optional<String> reason = technologyId == null || function == null ? Optional.empty()
                : capabilities.unavailableReason(technologyId, function, mode);
        if (reason.isEmpty()) {
            return new ScaffoldDiagnostic("FUNCTION_UNSUPPORTED", TECHNOLOGY_FIELD, null,
                    "The technology cannot be used for this function", true);
        }
        return new ScaffoldDiagnostic("COMPONENT_CAPABILITY_UNAVAILABLE", TECHNOLOGY_FIELD, null, reason.get(),
                false);
    }

    private static String fileText(List<WorkspaceFile> files, String path) {
        return files.stream().filter(file -> path.equals(file.path())).map(WorkspaceFile::content).findFirst()
                .orElse(null);
    }

    private static DiagnosticView diagnostic(ScaffoldDiagnostic item) {
        return new DiagnosticView(item.code(), item.field(), item.componentId(), item.message(), item.repairable());
    }

    private static ScaffoldPreviewResponse rejected(BaselineView baseline, TemplateSourceView source,
            ScaffoldDiagnostic diagnostic) {
        return new ScaffoldPreviewResponse(STATUS_REJECTED, baseline, source, List.of(), List.of(),
                List.of(diagnostic(diagnostic)));
    }

    private static ScaffoldPreviewResponse rejected(BaselineView baseline, TemplateSourceView source, String code,
            String field, String message, boolean repairable) {
        return rejected(baseline, source, new ScaffoldDiagnostic(code, field, null, message, repairable));
    }
}
