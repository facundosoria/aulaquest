package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionDraftValidationRequest;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionDraftValidationResponse;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse.BaselineView;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.springframework.stereotype.Service;

/**
 * Judges the draft of a challenge editor: the stateless verdict of {@link CompositionValidationService} plus
 * whether the editor still sits on the canonical refs. A stale editor is still judged, because validation never
 * blocks saving; the flag only tells the editor that the save would be refused until it reloads.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CompositionDraftValidationService {

    /** The descriptor whose suites decide which component scores, on the private branch. */
    private static final String GRADING_PATH = "tests/grading.yml";

    /** Where the canonical refs come from. */
    private final CanonicalTemplateSource canonical;

    /** The stateless verdict. */
    private final CompositionValidationService validation;

    /**
     * Creates the service.
     * @param canonicalSource the canonical template of a challenge
     * @param validationService the stateless verdict
     */
    public CompositionDraftValidationService(CanonicalTemplateSource canonicalSource,
            CompositionValidationService validationService) {
        this.canonical = canonicalSource;
        this.validation = validationService;
    }

    /**
     * Judges a draft.
     * @param challengeId the challenge id
     * @param professorId the id of the calling professor
     * @param request the draft files and the refs the editor observed
     * @return the verdict and whether the editor is current
     */
    public CompositionDraftValidationResponse validate(String challengeId, String professorId,
            CompositionDraftValidationRequest request) {
        CanonicalTemplate template = canonical.read(challengeId, professorId);
        Baseline baseline = template.baseline();
        BaselineView view = baseline == null ? null : new BaselineView(
                baseline.versionId() == null ? null : baseline.versionId().toString(), baseline.mainSha(),
                baseline.testsSha());
        boolean current = baseline != null
                && ExpectedRefs.check(baseline, request.expectedRefs()) == ExpectedRefs.Verdict.CURRENT;
        return new CompositionDraftValidationResponse(view, current,
                validation.validate(request.compositionJson(), request.evaluationJson(),
                        contentOf(template, GRADING_PATH), path -> contentOf(template, path)));
    }

    /**
     * A file of the canonical template, such as {@code tests/grading.yml}, so the verdict knows which suites score
     * each component instead of trusting the declared hidden tests, and which starters are still unchanged.
     * @param template the template files of the challenge
     * @param path the repository path
     * @return the text of the file, null when the challenge has none
     */
    private static String contentOf(CanonicalTemplate template, String path) {
        return template.files().stream()
                .filter(file -> file != null && path.equals(normalized(file.path())))
                .map(WorkspaceFile::content).filter(content -> content != null).findFirst().orElse(null);
    }

    private static String normalized(String path) {
        return path == null ? null : path.replace('\\', '/');
    }
}
