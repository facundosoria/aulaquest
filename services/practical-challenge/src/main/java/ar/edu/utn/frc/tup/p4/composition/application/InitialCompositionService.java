package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.application.ChallengeStacks.ChallengeStack;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldProposal;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Part;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse.BaselineView;
import ar.edu.utn.frc.tup.p4.composition.web.InitialCompositionRequest;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Draft;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse.DiagnosticView;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse.ProposedFile;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse.TemplateSourceView;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Previews the first composition of a draft that was created by the composition-aware flow, so the editor can add
 * components to it. It only reads: the professor saves the proposal through the ordinary template save and its
 * compare-and-swap. Legacy drafts are never adopted implicitly.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class InitialCompositionService {

    /** Status of an accepted preview. */
    private static final String STATUS_PROPOSED = "PROPOSED";

    /** Status of a refused preview. */
    private static final String STATUS_REJECTED = "REJECTED";

    /** Where the canonical template comes from. */
    private final CanonicalTemplateSource canonical;

    /** The stack of a challenge. */
    private final ChallengeStacks stacks;

    /** What may run in this deployment. */
    private final CompositionCapabilityService capabilities;

    /** Required files of a toolchain layout. */
    private final ComponentLayouts layouts;

    /** Plans the document. */
    private final InitialCompositionPlanner planner;

    /** Pinned templates of the web stacks, {@code null} when none can be read. */
    private final WebStackTemplateSources stackTemplates;

    /** Source of the organization that owns the challenge the stack template is read for. */
    private final PracticalChallengeJpaRepository challenges;

    /** Verdict of the composition files the save and the publication use, null when none is wired. */
    private CompositionValidationService validation;

    /** Grading contract the save enforces, null when none is wired. */
    private GradingContractService gradingContract;

    /** The completeness rule of the save, null when none is wired. */
    private ScaffoldDraftJudge.Completeness completeness;

    /** The save-time refusals the preview anticipates, null when none is wired. */
    private ScaffoldDraftJudge.SaveRefusals saveRefusals;

    /**
     * Creates a service that cannot scaffold a web stack template, which is every behavior before stacks.
     * @param canonicalSource the canonical template of a challenge
     * @param challengeStacks the stack of a challenge
     * @param capabilityService what may run here
     * @param componentLayouts the layouts a template must satisfy
     * @param initialPlanner plans the document
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public InitialCompositionService(CanonicalTemplateSource canonicalSource, ChallengeStacks challengeStacks,
            CompositionCapabilityService capabilityService, ComponentLayouts componentLayouts,
            InitialCompositionPlanner initialPlanner) {
        this(canonicalSource, challengeStacks, capabilityService, componentLayouts, initialPlanner, null, null);
    }

    /**
     * Creates the service.
     * @param canonicalSource the canonical template of a challenge
     * @param challengeStacks the stack of a challenge
     * @param capabilityService what may run here
     * @param componentLayouts the layouts a template must satisfy
     * @param initialPlanner plans the document
     * @param webStackTemplates the pinned templates of the web stacks
     * @param challengeRepository source of the challenge organization
     */
    @Autowired
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public InitialCompositionService(CanonicalTemplateSource canonicalSource, ChallengeStacks challengeStacks,
            CompositionCapabilityService capabilityService, ComponentLayouts componentLayouts,
            InitialCompositionPlanner initialPlanner, WebStackTemplateSources webStackTemplates,
            PracticalChallengeJpaRepository challengeRepository) {
        this.canonical = canonicalSource;
        this.stacks = challengeStacks;
        this.capabilities = capabilityService;
        this.layouts = componentLayouts;
        this.planner = initialPlanner;
        this.stackTemplates = webStackTemplates;
        this.challenges = challengeRepository;
    }

    /**
     * Previews the initial composition.
     * @param challengeId the challenge id
     * @param professorId the id of the calling professor
     * @param request the observed refs and the editor state
     * @return the proposal or the problems; nothing was written
     */
    public ScaffoldPreviewResponse preview(String challengeId, String professorId,
            InitialCompositionRequest request) {
        CanonicalTemplate template = canonical.read(challengeId, professorId);
        Optional<ChallengeStack> stack = stacks.of(challengeId);
        if (stack.isEmpty() || !stack.get().composed()) {
            return rejected(null, "COMPOSITION_ABSENT_LEGACY", "A challenge created before compositions is not"
                    + " adopted implicitly");
        }
        Baseline baseline = template.baseline();
        if (baseline == null) {
            return rejected(null, "BASELINE_UNAVAILABLE", "The challenge has no saved revision yet");
        }
        BaselineView view = new BaselineView(baseline.versionId() == null ? null : baseline.versionId().toString(),
                baseline.mainSha(), baseline.testsSha());
        switch (ExpectedRefs.check(baseline, request.expectedRefs())) {
            case INCOMPLETE -> {
                return rejected(view, "EXPECTED_REFS_REQUIRED", "Both refs/heads/main and refs/heads/tests are"
                        + " required, with the zero sha for an absent branch");
            }
            case STALE -> {
                return rejected(view, "BASELINE_STALE", "The template changed since the editor loaded it; reload it"
                        + " and ask again, the draft is untouched");
            }
            default -> { }
        }
        Draft draft = request.draft();
        String composition = draft != null && draft.compositionJson() != null ? draft.compositionJson()
                : fileText(template.files());
        Set<String> paths = draft != null && draft.paths() != null ? new HashSet<>(draft.paths())
                : template.files().stream().map(WorkspaceFile::path).collect(Collectors.toSet());
        String planned = request.stackId() != null ? request.stackId() : persistedStackId(challengeId);
        ScaffoldProposal proposal = planner.plan(stack.get().stack(), capabilities.capabilities().catalogVersion(),
                this::chosenFor, composition, paths, layouts,
                new InitialCompositionPlanner.StackChoice(planned, capabilities::stackProblems,
                        path -> draftFile(template.files(), path), capabilities::httpServicePort));
        if (!proposal.proposed()) {
            return new ScaffoldPreviewResponse(STATUS_REJECTED, view, null, List.of(), List.of(),
                    proposal.diagnostics().stream().map(InitialCompositionService::diagnostic).toList());
        }
        ScaffoldPreviewResponse response = request.stackId() == null
                ? new ScaffoldPreviewResponse(STATUS_PROPOSED, view, null, proposal.files().stream()
                        .map(file -> new ProposedFile(file.path(), file.content())).toList(), List.of(), List.of())
                : withStackTemplate(challengeId, view, proposal, paths, request.stackId(), request.includeExamples());
        return judged(challengeId, response, composition, template.files());
    }

    /**
     * Judges the draft the proposal produces with the verdicts the save and the publication use, so the preview never
     * proposes what they would refuse. Only the problems the proposal introduces count.
     * @param challengeId the challenge id
     * @param response the preview, returned as it is when it is already a refusal or no verdict is wired
     * @param composition the composition text of the draft before the proposal, null when it has none
     * @param saved the files of the saved revision
     * @return the preview, or a refusal with the introduced problems
     */
    private ScaffoldPreviewResponse judged(String challengeId, ScaffoldPreviewResponse response, String composition,
            List<WorkspaceFile> saved) {
        if (!STATUS_PROPOSED.equals(response.status())) {
            return response;
        }
        List<WorkspaceFile> files = response.proposedFiles().stream()
                .map(file -> new WorkspaceFile(file.path(), file.content())).toList();
        String evaluation = ScaffoldDraftJudge.textOf(saved, EvaluationDocument.PATH, null);
        List<ScaffoldDiagnostic> introduced = new ScaffoldDraftJudge(validation, gradingContract, completeness,
                saveRefusals).introduced(
                new ScaffoldDraftJudge.Files(composition, evaluation, saved),
                new ScaffoldDraftJudge.Files(files.get(0).content(),
                        ScaffoldDraftJudge.textOf(files, EvaluationDocument.PATH, evaluation),
                        ScaffoldDraftJudge.resulting(saved, List.of(), files)),
                challenges == null ? null : challenges.findByIdWithCatalog(challengeId).orElse(null));
        if (introduced.isEmpty()) {
            return response;
        }
        return new ScaffoldPreviewResponse(STATUS_REJECTED, response.baseline(), response.templateSource(),
                List.of(), List.of(), introduced.stream().map(InitialCompositionService::diagnostic).toList());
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
     * Adds the pinned template of the chosen web stack, placed under the folder of its component, to a proposal that
     * already validated. Nothing is read from Git unless the stack is available and the document is acceptable. The
     * template is a framework project, so it is judged by the project descriptor of its technology
     * ({@link ComponentLayouts#stackRequiredFiles}), exactly as an added stack component is, and never by the console
     * exercise slots ({@code Main.java}, {@code Solution.cs}) it does not carry.
     * @param challengeId the challenge whose organization scopes the read
     * @param view the baseline the proposal was made against
     * @param proposal the validated proposal, whose first file is the composition
     * @param paths every path of the draft
     * @param stackId the web stack chosen
     * @param includeExamples whether the examples the template stages are copied to the component root
     * @return the preview with the template files, or the refusal
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    private ScaffoldPreviewResponse withStackTemplate(String challengeId, BaselineView view,
            ScaffoldProposal proposal, Set<String> paths, String stackId, boolean includeExamples) {
        TemplateSource source = stackTemplates == null
                ? TemplateSource.unavailable(WebStackTemplateSources.NOT_CONFIGURED,
                        "No web stack template source is wired")
                : stackTemplates.resolve(stackId);
        if (!source.verified()) {
            return new ScaffoldPreviewResponse(STATUS_REJECTED, view, null, List.of(), List.of(), List.of(
                    new DiagnosticView(source.unavailableCode(), "stack_id", null, source.reason(), false)));
        }
        CompositionDocument document = CompositionParser.parsePublic(
                proposal.files().get(0).content().getBytes(StandardCharsets.UTF_8)).document();
        CompositionDocument.Component component = document.components().get(0);
        UUID organizationId = challenges.findById(challengeId).map(PracticalChallengeEntity::getOrganizationId)
                .orElse(null);
        StackTemplateScaffold.Result placed = StackTemplateScaffold.place(component.root(),
                stackTemplates.read(source, organizationId), paths,
                layouts.stackRequiredFiles(component.technologyId(), ExecutionFunction.BACKEND), includeExamples);
        TemplateSourceView sourceView = new TemplateSourceView(source.repository(), source.commitSha());
        if (!placed.diagnostics().isEmpty()) {
            return new ScaffoldPreviewResponse(STATUS_REJECTED, view, sourceView, List.of(), List.of(),
                    placed.diagnostics().stream().map(InitialCompositionService::diagnostic).toList());
        }
        List<ProposedFile> files = new ArrayList<>();
        // The composition first, then the files it rewrites in the draft (a frontend proxy), then the stack template.
        proposal.files().forEach(file -> files.add(new ProposedFile(file.path(), file.content())));
        placed.files().forEach(file -> files.add(new ProposedFile(file.path(), file.content())));
        return new ScaffoldPreviewResponse(STATUS_PROPOSED, view, sourceView, files, List.of(), List.of());
    }

    /**
     * The web stack the challenge was created with, when its template already lives under the component folder. The
     * editor does not send it, and the template files are already in the repository, so only the composition is
     * proposed for it.
     * @param challengeId the challenge id
     * @return the persisted stack id, or null when the challenge has none or keeps the root layout
     */
    private String persistedStackId(String challengeId) {
        if (challenges == null) {
            return null;
        }
        return challenges.findById(challengeId)
                .filter(PracticalChallengeEntity::isComponentsLayout)
                .map(PracticalChallengeEntity::getStackId)
                .filter(id -> !id.isBlank())
                .orElse(null);
    }

    private Optional<Chosen> chosenFor(Part part) {
        return capabilities.chosen(part.technologyId(), part.function(), part.mode());
    }

    // The text of a file of the canonical template, which is what the draft holds for files the editor left alone.
    private static Optional<String> draftFile(List<WorkspaceFile> files, String path) {
        return files.stream().filter(file -> path.equals(file.path())).map(WorkspaceFile::content).findFirst();
    }

    private static String fileText(List<WorkspaceFile> files) {
        return files.stream().filter(file -> CompositionDocument.PATH.equals(file.path()))
                .map(WorkspaceFile::content).findFirst().orElse(null);
    }

    private static DiagnosticView diagnostic(ScaffoldDiagnostic item) {
        return new DiagnosticView(item.code(), item.field(), item.componentId(), item.message(), item.repairable());
    }

    private static ScaffoldPreviewResponse rejected(BaselineView baseline, String code, String message) {
        return new ScaffoldPreviewResponse(STATUS_REJECTED, baseline, null, List.of(), List.of(),
                List.of(new DiagnosticView(code, null, null, message, !"COMPOSITION_ABSENT_LEGACY".equals(code)
                        && !"BASELINE_UNAVAILABLE".equals(code))));
    }
}
