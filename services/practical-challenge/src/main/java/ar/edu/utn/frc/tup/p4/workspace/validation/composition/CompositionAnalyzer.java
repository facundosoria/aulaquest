package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionCapabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser.Parsed;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.CompositionProperties;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.CompositionSummary;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.CompositionSummary.ProjectRef;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects.Project;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Reads the composition of a template out of the immutable validation context and asks the composition module what
 * it thinks of it. It reuses the parser, the validator and the capability service as they are and only orders their
 * answers, so no structural judgement is written twice. It reads nothing from Git: the two files were chosen by the
 * blob selection and arrive as bytes.
 */
@Component
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.SimplifyBooleanReturns"})
public final class CompositionAnalyzer {

    /** Code of a composition file that could not be read in this validation. */
    public static final String CODE_UNREAD = "COMPOSITION_UNREAD";

    /** Code of a composition file that cannot be read as a document. */
    private static final String CODE_DOCUMENT = "COMPOSITION_DOCUMENT_INVALID";

    /** Code of a component that cannot run in this deployment. */
    public static final String CODE_CAPABILITY = "COMPONENT_CAPABILITY_UNAVAILABLE";

    /** What the deployment can run. */
    private final CompositionCapabilityService capabilities;

    /** The execution budget of a composition. */
    private final CompositionLimits limits;

    /**
     * Creates the analyzer.
     * @param capabilityService what the deployment can run
     * @param properties the composition budget
     */
    public CompositionAnalyzer(CompositionCapabilityService capabilityService, CompositionProperties properties) {
        this.capabilities = capabilityService;
        this.limits = properties.limits();
    }

    /**
     * Analyzes the composition of a template.
     * @param context the immutable context of the validation
     * @return what is known about the composition
     */
    public CompositionAnalysis analyze(ValidationContext context) {
        String root = context.facts().editorRoot();
        String prefix = root == null || root.isBlank() ? "" : root + "/";
        String manifestPath = prefix + CompositionDocument.PATH;
        List<String> mainPaths = context.main().entries().stream().map(GitTreeEntry::path)
                .filter(path -> path.startsWith(prefix)).map(path -> path.substring(prefix.length())).toList();
        List<String> hiddenPaths = context.tests().entries().stream().map(GitTreeEntry::path).toList();
        List<Project> descriptorProjects = ComponentProjects.detectDescriptors(mainPaths);
        List<Project> projects = ComponentProjects.fold(descriptorProjects);
        Optional<GitTreeEntry> manifestEntry = entry(context.main(), manifestPath);
        Read<CompositionDocument> manifest = manifestEntry.map(found -> read(context, context.main(), found,
                CompositionParser::parsePublic)).orElse(Read.absent());
        Read<EvaluationDocument> evaluation = entry(context.tests(), EvaluationDocument.PATH)
                .map(found -> read(context, context.tests(), found, CompositionParser::parseEvaluation))
                .orElse(Read.absent());
        String status = manifestEntry.isEmpty() ? CompositionSummary.ABSENT
                : manifest.problems().isEmpty() ? CompositionSummary.PRESENT : CompositionSummary.INVALID;
        List<CompositionDiagnostic> structure = new ArrayList<>();
        List<CompositionDiagnostic> evaluationStructure = new ArrayList<>();
        if (manifest.document() != null) {
            structure.addAll(CompositionValidator.validate(manifest.document(), limits));
            if (structure.isEmpty()) {
                if (evaluation.document() != null) {
                    evaluationStructure.addAll(CompositionValidator.validate(manifest.document(),
                            evaluation.document(), limits));
                }
                if (evaluationStructure.isEmpty()) {
                    evaluationStructure.addAll(CompositionValidator.publicationBlockers(manifest.document(),
                            evaluation.document()));
                }
            }
        }
        List<CompositionDiagnostic> unavailable = capabilityProblems(manifest.document());
        return new CompositionAnalysis(context.facts().composed(), status, manifestPath, manifest.document(),
                evaluation.document(), manifest.rawSha256(), manifest.canonicalSha256(), evaluation.rawSha256(),
                manifest.problems(), evaluation.problems(), structure, evaluationStructure, unavailable, projects,
                descriptorProjects, mainPaths, hiddenPaths);
    }

    /**
     * Summarizes the composition for the report.
     * @param context the immutable context of the validation
     * @return the composition block of the report
     */
    public CompositionSummary summary(ValidationContext context) {
        CompositionAnalysis analysis = analyze(context);
        List<ProjectRef> covered = analysis.projects().stream().filter(project -> covered(project, analysis.document()))
                .map(CompositionAnalyzer::ref).toList();
        List<ProjectRef> uncovered = analysis.projects().stream().filter(project -> !covered(project, analysis.document()))
                .map(CompositionAnalyzer::ref).toList();
        int count = analysis.document() == null || analysis.document().components() == null ? 0
                : analysis.document().components().size();
        return new CompositionSummary(analysis.status(), analysis.compositionSha256(),
                analysis.compositionCanonicalSha256(), analysis.evaluationSha256(), count, covered, uncovered);
    }

    /**
     * Lists the normalized roots the components of a manifest declare.
     * @param document the manifest, may be null
     * @return the roots, empty when there is no manifest
     */
    public static Set<String> declaredRoots(CompositionDocument document) {
        if (document == null || document.components() == null) {
            return Set.of();
        }
        return document.components().stream().filter(component -> component != null)
                .map(component -> ComponentProjects.normalize(component.root())).collect(Collectors.toSet());
    }

    private static ProjectRef ref(Project project) {
        return new ProjectRef(project.root(), project.technologyId());
    }

    /**
     * Checks whether a component of the same technology covers a project or one of its modules.
     * @param project detected project
     * @param document declared composition
     * @return true when the project is covered
     */
    public static boolean covered(Project project, CompositionDocument document) {
        if (document == null || document.components() == null) {
            return false;
        }
        return document.components().stream().filter(component -> component != null).anyMatch(component -> {
            String root = ComponentProjects.normalize(component.root());
            if (root.equals(project.root())) {
                return true;
            }
            return ComponentProjects.runs(component.technologyId(), project.technologyId())
                    && (ComponentProjects.ROOT.equals(root) || ComponentProjects.ROOT.equals(project.root())
                    || root.startsWith(project.root() + "/") || project.root().startsWith(root + "/"));
        });
    }

    private static Optional<GitTreeEntry> entry(TemplateTree tree, String path) {
        return tree.entries().stream().filter(candidate -> path.equals(candidate.path())).findFirst();
    }

    private <T> Read<T> read(ValidationContext context, TemplateTree tree, GitTreeEntry entry,
            Function<byte[], Parsed<T>> parser) {
        if (entry.sizeBytes() != null && entry.sizeBytes() > CompositionParser.MAX_BYTES) {
            return Read.failed(new CompositionDiagnostic(CODE_DOCUMENT, null,
                    "the file is larger than " + CompositionParser.MAX_BYTES + " bytes"));
        }
        Optional<byte[]> bytes = context.blob(tree, entry.path());
        if (bytes.isEmpty()) {
            return Read.failed(new CompositionDiagnostic(CODE_UNREAD, null,
                    "the file could not be read in this validation"));
        }
        try {
            Parsed<T> parsed = parser.apply(bytes.get());
            return new Read<>(parsed.document(), parsed.rawSha256(), parsed.canonicalSha256(), List.of());
        } catch (InvalidCompositionException unreadable) {
            return new Read<>(null, null, null, unreadable.getDiagnostics());
        }
    }

    List<CompositionDiagnostic> capabilityProblems(CompositionDocument document) {
        List<CompositionDiagnostic> problems = new ArrayList<>();
        if (document == null || document.components() == null) {
            return problems;
        }
        for (CompositionDocument.Component component : document.components()) {
            if (component != null && component.function() != null && component.mode() != null
                    && component.technologyId() != null) {
                capabilities.unavailableReason(component.technologyId(), component.function(), component.mode())
                        .ifPresent(reason -> problems.add(new CompositionDiagnostic(CODE_CAPABILITY, component.id(),
                                reason)));
            }
        }
        problems.addAll(capabilities.stackProblems(document));
        return problems;
    }

    /**
     * One composition file as the validation read it.
     * @param document the parsed document, null when it was not read
     * @param rawSha256 hash of the stored bytes
     * @param canonicalSha256 hash of the canonical form
     * @param problems why it was not read, empty when it was
     * @param <T> the document type
     */
    private record Read<T>(T document, String rawSha256, String canonicalSha256, List<CompositionDiagnostic> problems) {

        static <T> Read<T> absent() {
            return new Read<>(null, null, null, List.of());
        }

        static <T> Read<T> failed(CompositionDiagnostic problem) {
            return new Read<>(null, null, null, List.of(problem));
        }
    }
}
