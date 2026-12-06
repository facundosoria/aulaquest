package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.application.ChallengeStacks;
import ar.edu.utn.frc.tup.p4.composition.application.ChallengeStacks.ChallengeStack;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentLayouts;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldProposal;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionCapabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.ExpectedRefs;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Part;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse.BaselineView;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Draft;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse.DiagnosticView;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse.ProposedFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.DetectedCompositionPlanner.Outcome;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects.Project;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Proposes the composition manifest of a challenge from the projects its repository holds. It only reads: the
 * professor reviews the proposal and saves it with the ordinary template save and its compare-and-swap, and the
 * backend validates what is saved. A challenge created before compositions is never adopted implicitly, and a draft
 * that already has a manifest is never rewritten. For a repository that version 1 describes, the proposal is the one
 * of {@code initial-preview}, which stays the authority.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public final class DetectedCompositionService {

    /** Code of a challenge created before compositions. */
    private static final String LEGACY = "COMPOSITION_ABSENT_LEGACY";

    /** Code of a draft that already has a manifest. */
    private static final String ALREADY_PRESENT = "COMPOSITION_ALREADY_PRESENT";

    /** Code of a stack that version 1 cannot express. */
    private static final String NOT_REPRESENTABLE = "STACK_NOT_REPRESENTABLE";

    /** The canonical template of a challenge. */
    private final CanonicalTemplateSource canonical;

    /** The stack of a challenge. */
    private final ChallengeStacks stacks;

    /** What may run in this deployment. */
    private final CompositionCapabilityService capabilities;

    /** Required files of a toolchain layout. */
    private final ComponentLayouts layouts;

    /** Plans the manifest of a version 1 stack. */
    private final InitialCompositionPlanner initial;

    /** Plans the manifest from the detected projects. */
    private final DetectedCompositionPlanner planner;

    /**
     * Creates the service.
     * @param canonicalSource the canonical template of a challenge
     * @param challengeStacks the stack of a challenge
     * @param capabilityService what may run here
     * @param componentLayouts the layouts a template must satisfy
     * @param initialPlanner plans the manifest of a version 1 stack
     * @param detectedPlanner plans the manifest from the detected projects
     */
    public DetectedCompositionService(CanonicalTemplateSource canonicalSource, ChallengeStacks challengeStacks,
            CompositionCapabilityService capabilityService, ComponentLayouts componentLayouts,
            InitialCompositionPlanner initialPlanner, DetectedCompositionPlanner detectedPlanner) {
        this.canonical = canonicalSource;
        this.stacks = challengeStacks;
        this.capabilities = capabilityService;
        this.layouts = componentLayouts;
        this.initial = initialPlanner;
        this.planner = detectedPlanner;
    }

    /**
     * Proposes the manifest.
     * @param challengeId the challenge id
     * @param professorId the id of the calling professor
     * @param request the observed refs, the editor state and the choices
     * @return the proposal, the questions or the problems; nothing was written
     */
    public DetectedCompositionResponse preview(String challengeId, String professorId,
            DetectedCompositionRequest request) {
        CanonicalTemplate template = canonical.read(challengeId, professorId);
        Optional<ChallengeStack> stack = stacks.of(challengeId);
        if (stack.isEmpty() || !stack.get().composed()) {
            return rejected(null, LEGACY, "A challenge created before compositions is not adopted implicitly", false);
        }
        Baseline baseline = template.baseline();
        if (baseline == null) {
            return rejected(null, "BASELINE_UNAVAILABLE", "The challenge has no saved revision yet", false);
        }
        BaselineView view = new BaselineView(baseline.versionId() == null ? null : baseline.versionId().toString(),
                baseline.mainSha(), baseline.testsSha());
        switch (ExpectedRefs.check(baseline, request.expectedRefs())) {
            case INCOMPLETE -> {
                return rejected(view, "EXPECTED_REFS_REQUIRED", "Both refs/heads/main and refs/heads/tests are "
                        + "required, with the zero sha for an absent branch", true);
            }
            case STALE -> {
                return rejected(view, "BASELINE_STALE", "The template changed since the editor loaded it; reload it "
                        + "and ask again, the draft is untouched", true);
            }
            default -> { }
        }
        Draft draft = request.draft();
        String composition = draft != null && draft.compositionJson() != null ? draft.compositionJson()
                : fileText(template.files());
        Set<String> paths = draft != null && draft.paths() != null ? new HashSet<>(draft.paths())
                : template.files().stream().map(WorkspaceFile::path).collect(Collectors.toSet());
        if (composition != null && !composition.isBlank() || paths.contains(CompositionDocument.PATH)) {
            return rejected(view, ALREADY_PRESENT, "The draft already has a composition; it is never rewritten",
                    false);
        }
        List<Project> projects = ComponentProjects.detect(paths);
        int catalogVersion = capabilities.capabilities().catalogVersion();
        Optional<DetectedCompositionResponse> versionOne = versionOne(stack.get(), catalogVersion, projects, paths,
                view);
        if (versionOne.isPresent()) {
            return versionOne.get();
        }
        Outcome outcome = planner.plan(projects, request.choices(), catalogVersion, this::chosenFor, paths);
        return new DetectedCompositionResponse(outcome.status(), view, outcome.files(), outcome.questions(),
                outcome.diagnostics());
    }

    // For a repository expressible by version 1, reuse the exact initial-preview proposal.
    private Optional<DetectedCompositionResponse> versionOne(ChallengeStack stack, int catalogVersion,
            List<Project> projects, Set<String> paths, BaselineView view) {
        ScaffoldProposal proposal = initial.plan(stack.stack(), catalogVersion, this::chosenFor, null, paths, layouts);
        if (!proposal.proposed() || proposal.files().isEmpty()) {
            // A single-project repository rejected by initial-preview remains rejected here.
            boolean refused = !proposal.proposed() && projects.size() == 1 && proposal.diagnostics().stream()
                    .noneMatch(item -> NOT_REPRESENTABLE.equals(item.code()));
            return refused ? Optional.of(new DetectedCompositionResponse(DetectedCompositionResponse.REJECTED, view,
                    List.of(), List.of(), proposal.diagnostics().stream().map(item -> new DiagnosticView(item.code(),
                            item.field(), item.componentId(), item.message(), item.repairable())).toList()))
                    : Optional.empty();
        }
        WorkspaceFile file = proposal.files().get(0);
        if (!describes(file.content(), projects)) {
            return Optional.empty();
        }
        return Optional.of(new DetectedCompositionResponse(DetectedCompositionResponse.PROPOSED, view,
                List.of(new ProposedFile(file.path(), file.content())), List.of(), List.of()));
    }

    private static boolean describes(String manifest, List<Project> projects) {
        try {
            CompositionDocument document = CompositionParser.parsePublic(manifest.getBytes(StandardCharsets.UTF_8))
                    .document();
            Set<String> declared = document.components().stream()
                    .map(component -> ComponentProjects.normalize(component.root()) + ":" + component.technologyId())
                    .collect(Collectors.toSet());
            Set<String> found = projects.stream().map(project -> project.root() + ":" + project.technologyId())
                    .collect(Collectors.toSet());
            return declared.equals(found);
        } catch (InvalidCompositionException unreadable) {
            return false;
        }
    }

    private Optional<Chosen> chosenFor(Part part) {
        return capabilities.capabilities().capabilities().stream()
                .filter(item -> item.available() && item.technologyId().equals(part.technologyId())
                        && item.function().equals(part.function().name()) && item.mode().equals(part.mode().name()))
                .findFirst().map(item -> new Chosen(item.runtimeRef(), part.mode()));
    }

    private static String fileText(List<WorkspaceFile> files) {
        return files.stream().filter(file -> CompositionDocument.PATH.equals(file.path()))
                .map(WorkspaceFile::content).findFirst().orElse(null);
    }

    private static DetectedCompositionResponse rejected(BaselineView baseline, String code, String message,
            boolean repairable) {
        return new DetectedCompositionResponse(DetectedCompositionResponse.REJECTED, baseline, List.of(), List.of(),
                List.of(new DiagnosticView(code, null, null, message, repairable)));
    }
}
