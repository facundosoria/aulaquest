package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.composition.domain.ScoringSuites;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse.BaselineView;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse.ComponentView;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse.DependencyView;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse.EvaluationView;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse.TaskView;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse.VisibleTestView;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionValidationResponse;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Reads the composition of a challenge from the canonical refs and presents it to the professor: the public
 * topology in full and the private evaluation only as counts, so hidden test ids and paths never leave the
 * server. Nothing is stored and Git is only read, through {@link CanonicalTemplateSource}.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CompositionReadService {

    /** Composition file is absent from the template. */
    static final String ABSENT = "ABSENT";

    /** Composition file was read. */
    static final String PRESENT = "PRESENT";

    /** Composition file could not be read. */
    static final String INVALID = "INVALID";

    /** Where the canonical template comes from. */
    private final CanonicalTemplateSource source;

    /** Judges the two files. */
    private final CompositionValidationService validation;

    /**
     * Creates the service.
     * @param canonicalSource the canonical template of a challenge
     * @param validationService the verdict on the two files
     */
    public CompositionReadService(CanonicalTemplateSource canonicalSource,
            CompositionValidationService validationService) {
        this.source = canonicalSource;
        this.validation = validationService;
    }

    /**
     * Reads the composition.
     * @param challengeId the challenge id
     * @param professorId the id of the calling professor
     * @return the composition, its verdict and the baseline it was read at
     */
    public CompositionReadResponse read(String challengeId, String professorId) {
        CanonicalTemplate template = source.read(challengeId, professorId);
        Map<String, String> byPath = template.files().stream().filter(file -> file.path() != null)
                .collect(Collectors.toMap(WorkspaceFile::path, file -> file.content() == null ? "" : file.content(),
                        (first, second) -> second));
        BaselineView baseline = baselineOf(template.baseline());
        String compositionJson = byPath.get(CompositionDocument.PATH);
        if (compositionJson == null) {
            return new CompositionReadResponse(challengeId, baseline, ABSENT, null, null, null, false, null, null,
                    List.of(), List.of(), List.of());
        }
        String evaluationJson = byPath.get(EvaluationDocument.PATH);
        CompositionValidationResponse verdict = validation.validate(compositionJson, evaluationJson,
                byPath.get(ScoringSuites.GRADING_FILE), byPath::get);
        Optional<CompositionDocument> topology = parse(compositionJson);
        if (topology.isEmpty()) {
            return new CompositionReadResponse(challengeId, baseline, INVALID, null, null, null, false, null, null,
                    List.of(), verdict.diagnostics(), verdict.warnings());
        }
        Optional<EvaluationDocument> evaluation = evaluationJson == null ? Optional.empty()
                : parseEvaluation(evaluationJson);
        return new CompositionReadResponse(challengeId, baseline, PRESENT, verdict.compositionSha256(),
                verdict.compositionCanonicalSha256(), verdict.evaluationSha256(), verdict.publishable(),
                verdict.v1Projection(), evaluation.map(EvaluationDocument::selectedComponents).orElse(null),
                views(topology.get(), evaluation.orElse(null)), verdict.diagnostics(), verdict.warnings());
    }

    private static BaselineView baselineOf(Baseline baseline) {
        return baseline == null ? null : new BaselineView(
                baseline.versionId() == null ? null : baseline.versionId().toString(), baseline.mainSha(),
                baseline.testsSha());
    }

    private static Optional<CompositionDocument> parse(String json) {
        try {
            return Optional.of(CompositionParser.parsePublic(json.getBytes(StandardCharsets.UTF_8)).document());
        } catch (InvalidCompositionException unreadable) {
            return Optional.empty();
        }
    }

    private static Optional<EvaluationDocument> parseEvaluation(String json) {
        try {
            return Optional.of(CompositionParser.parseEvaluation(json.getBytes(StandardCharsets.UTF_8)).document());
        } catch (InvalidCompositionException unreadable) {
            return Optional.empty();
        }
    }

    private static List<ComponentView> views(CompositionDocument topology, EvaluationDocument evaluation) {
        List<Component> components = topology.components() == null ? List.of() : topology.components();
        Map<String, Integer> hidden = evaluation == null || evaluation.components() == null ? Map.of()
                : evaluation.components().stream().filter(item -> item != null && item.componentId() != null)
                        .collect(Collectors.toMap(EvaluationDocument.ComponentEvaluation::componentId,
                                item -> item.hiddenTests() == null ? 0 : item.hiddenTests().size(),
                                Integer::sum));
        List<String> selected = evaluation == null || evaluation.selectedComponents() == null ? List.of()
                : evaluation.selectedComponents();
        return components.stream().filter(component -> component != null)
                .map(component -> view(component, selected.contains(component.id()),
                        hidden.getOrDefault(component.id(), 0))).toList();
    }

    private static ComponentView view(Component component, boolean selected, int hiddenCount) {
        Function<Object, String> name = value -> value == null ? null : value.toString();
        return new ComponentView(component.id(), component.technologyId(), component.runtimeRef(),
                name.apply(component.function()), name.apply(component.mode()), component.root(),
                orEmpty(component.tasks()).stream()
                        .map(task -> new TaskView(task.id(), name.apply(task.kind()))).toList(),
                orEmpty(component.dependsOn()).stream().map(dependency -> new DependencyView(
                        dependency.componentId(), name.apply(dependency.kind()), dependency.proxyPrefix())).toList(),
                orEmpty(component.tests()).stream()
                        .map(test -> new VisibleTestView(test.id(), test.task(), test.path())).toList(),
                new EvaluationView(selected, hiddenCount), component.stackId(), component.displayName());
    }

    private static <T> List<T> orEmpty(List<T> items) {
        return items == null ? List.of() : items.stream().filter(item -> item != null).toList();
    }
}
