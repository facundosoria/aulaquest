package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.CompositionSummary;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects.Project;

import java.util.List;

/**
 * What the validation learned about the composition of one template: the two files, how they were read, what the
 * composition module says about them and the projects the public branch holds. Each rule computes it from the same
 * immutable context; the selected file bytes are already cached by the validator.
 *
 * @param composed whether the challenge was created by the composition-aware flow
 * @param status state of the manifest: {@link CompositionSummary#ABSENT}, {@link CompositionSummary#PRESENT} or
 *        {@link CompositionSummary#INVALID}
 * @param manifestPath path of the manifest on the public branch
 * @param document the parsed manifest, null unless it was read
 * @param evaluation the parsed private evaluation, null unless it was read
 * @param compositionSha256 SHA-256 of the stored manifest
 * @param compositionCanonicalSha256 SHA-256 of its canonical form
 * @param evaluationSha256 SHA-256 of the stored evaluation
 * @param manifestProblems why the manifest cannot be read, empty when it can
 * @param evaluationProblems why the private evaluation cannot be read, empty when it can
 * @param structure what the composition module finds wrong with the manifest or its evaluation
 * @param evaluationStructure what it finds wrong with the evaluation against the manifest
 * @param capabilities components whose technology, function and mode cannot run in this deployment
 * @param projects the projects of the public branch
 * @param descriptorProjects every folder with a project descriptor, including nested modules
 * @param mainPaths the paths of the public branch below the editor root
 * @param hiddenPaths the paths of the private branch
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record CompositionAnalysis(boolean composed, String status, String manifestPath, CompositionDocument document,
        EvaluationDocument evaluation, String compositionSha256, String compositionCanonicalSha256,
        String evaluationSha256, List<CompositionDiagnostic> manifestProblems,
        List<CompositionDiagnostic> evaluationProblems, List<CompositionDiagnostic> structure,
        List<CompositionDiagnostic> evaluationStructure, List<CompositionDiagnostic> capabilities,
        List<Project> projects, List<Project> descriptorProjects, List<String> mainPaths, List<String> hiddenPaths) {

    /**
     * Copies the lists so the analysis stays immutable.
     * @param composed whether the challenge was created by the composition-aware flow
     * @param status state of the manifest
     * @param manifestPath path of the manifest on the public branch
     * @param document the parsed manifest
     * @param evaluation the parsed private evaluation
     * @param compositionSha256 hash of the stored manifest
     * @param compositionCanonicalSha256 hash of its canonical form
     * @param evaluationSha256 hash of the stored evaluation
     * @param manifestProblems why the manifest cannot be read
     * @param evaluationProblems why the evaluation cannot be read
     * @param structure what the composition module finds wrong with the manifest
     * @param evaluationStructure what it finds wrong with the evaluation
     * @param capabilities components that cannot run here
     * @param projects the projects of the public branch
     * @param descriptorProjects every folder with a project descriptor
     * @param mainPaths the paths of the public branch below the editor root
     * @param hiddenPaths the paths of the private branch
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public CompositionAnalysis {
        manifestProblems = List.copyOf(manifestProblems);
        evaluationProblems = List.copyOf(evaluationProblems);
        structure = List.copyOf(structure);
        evaluationStructure = List.copyOf(evaluationStructure);
        capabilities = List.copyOf(capabilities);
        projects = List.copyOf(projects);
        descriptorProjects = List.copyOf(descriptorProjects);
        mainPaths = List.copyOf(mainPaths);
        hiddenPaths = List.copyOf(hiddenPaths);
    }

    /**
     * Tells whether the composition rules apply: the challenge was created with compositions or the template already
     * holds a manifest. A legacy challenge without a manifest is never adopted silently.
     * @return true when the rules apply
     */
    public boolean applies() {
        return composed || !CompositionSummary.ABSENT.equals(status);
    }

    /**
     * Tells whether the manifest was read, so rules can compare it with the repository.
     * @return true when the manifest parsed
     */
    public boolean hasDocument() {
        return document != null;
    }

    /**
     * Tells whether the manifest parsed and has no structural problem, the precondition of the comparisons.
     * @return true when the document is sound
     */
    public boolean isSound() {
        return document != null && structure.isEmpty() && document.components() != null;
    }
}
