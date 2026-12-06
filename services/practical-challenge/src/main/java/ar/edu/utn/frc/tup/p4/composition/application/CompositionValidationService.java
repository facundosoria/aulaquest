package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser.Parsed;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionWarning;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.composition.domain.ScoringSuites;
import ar.edu.utn.frc.tup.p4.composition.domain.V1Projection;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.CompositionProperties;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionValidationResponse;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionValidationResponse.V1ProjectionView;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Stateless verdict on the two draft files: structure, execution budget, capability of every component,
 * the private evaluation and the professor's selection. It reads nothing from Git and writes nothing, so it
 * can run on every edit; saving a draft never depends on it.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CompositionValidationService {

    /** Code of a component whose technology, function and mode cannot run here. */
    private static final String CODE_CAPABILITY = "COMPONENT_CAPABILITY_UNAVAILABLE";

    /** Answers what may run in this deployment. */
    private final CompositionCapabilityService capabilities;

    /** Configured execution budget. */
    private final CompositionLimits limits;

    /** Answers which components the grading suites score; null when this deployment wires none. */
    private ScoringSuites scoringSuites;

    /**
     * Creates the service.
     * @param capabilityService what may run here
     * @param properties the composition budget
     */
    @Autowired
    public CompositionValidationService(CompositionCapabilityService capabilityService,
            CompositionProperties properties) {
        this(capabilityService, properties.limits());
    }

    /**
     * Creates the service.
     * @param capabilityService what may run here
     * @param executionLimits the execution budget
     */
    public CompositionValidationService(CompositionCapabilityService capabilityService,
            CompositionLimits executionLimits) {
        this.capabilities = capabilityService;
        this.limits = executionLimits;
    }

    /**
     * Lets this deployment answer which components the grading suites score. Without it the verdict still warns,
     * but from the declared hidden tests only.
     * @param suites the answer of the grading contract
     */
    @Autowired(required = false)
    public void setScoringSuites(ScoringSuites suites) {
        this.scoringSuites = suites;
    }

    /**
     * Validates a draft.
     * @param compositionJson the public topology text, as the editor holds it
     * @param evaluationJson the private evaluation text, null when the draft has none
     * @return the verdict; it never repeats the content of either file
     */
    public CompositionValidationResponse validate(String compositionJson, String evaluationJson) {
        return validate(compositionJson, evaluationJson, null, null);
    }

    /**
     * Validates a draft knowing which suites score each component, so a component no suite selects is warned about
     * even when it declares hidden tests.
     * @param compositionJson the public topology text, as the editor holds it
     * @param evaluationJson the private evaluation text, null when the draft has none
     * @param gradingYaml the text of {@code tests/grading.yml}, null when the challenge has none
     * @return the verdict; it never repeats the content of either file
     */
    public CompositionValidationResponse validate(String compositionJson, String evaluationJson,
            String gradingYaml) {
        return validate(compositionJson, evaluationJson, gradingYaml, null);
    }

    /**
     * Validates a draft knowing the suites and the files of the tests branch, so a component only its unchanged
     * starter hidden test scores is warned about as {@code COMPONENT_STARTER_ONLY}.
     * @param compositionJson the public topology text, as the editor holds it
     * @param evaluationJson the private evaluation text, null when the draft has none
     * @param gradingYaml the text of {@code tests/grading.yml}, null when the challenge has none
     * @param testsContent the text of a tests branch path (null when absent); null skips the check
     * @return the verdict; it never repeats the content of any file
     */
    public CompositionValidationResponse validate(String compositionJson, String evaluationJson,
            String gradingYaml, UnaryOperator<String> testsContent) {
        ScoringSuites scoring = gradingYaml == null ? null : scoringSuites;
        Parsed<CompositionDocument> topology;
        try {
            topology = CompositionParser.parsePublic(bytes(compositionJson));
        } catch (InvalidCompositionException unreadable) {
            return answer(null, null, null, unreadable.getDiagnostics(), List.of());
        }
        List<CompositionDiagnostic> found = new ArrayList<>(CompositionValidator.validate(topology.document(), limits));
        boolean structural = found.isEmpty();
        found.addAll(capabilityProblems(topology.document()));
        found.addAll(capabilities.stackProblems(topology.document()));
        String evaluationHash = null;
        List<CompositionWarning> warnings = new ArrayList<>();
        if (structural) {
            evaluationHash = judgeEvaluation(topology.document(), evaluationJson, new Grading(gradingYaml, scoring,
                    testsContent), found, warnings);
        }
        return answer(topology, structural ? V1Projection.of(topology.document()) : null, evaluationHash, found,
                warnings);
    }

    /**
     * What the verdict knows about the grading of the draft.
     * @param yaml the text of {@code tests/grading.yml}, null when absent
     * @param scoring the components the suites score, null when unknown
     * @param testsContent the files of the tests branch, null when unknown
     */
    private record Grading(String yaml, ScoringSuites scoring, UnaryOperator<String> testsContent) {
    }

    private String judgeEvaluation(CompositionDocument topology, String evaluationJson, Grading grading,
            List<CompositionDiagnostic> found, List<CompositionWarning> warnings) {
        Parsed<EvaluationDocument> evaluation = null;
        if (evaluationJson != null && !evaluationJson.isBlank()) {
            try {
                evaluation = CompositionParser.parseEvaluation(bytes(evaluationJson));
            } catch (InvalidCompositionException unreadable) {
                found.addAll(unreadable.getDiagnostics());
                return null;
            }
            found.addAll(CompositionValidator.validate(topology, evaluation.document(), limits));
        }
        if (found.isEmpty()) {
            found.addAll(CompositionValidator.publicationBlockers(topology,
                    evaluation == null ? null : evaluation.document()));
        }
        warnings.addAll(publicationWarnings(topology, evaluation == null ? null : evaluation.document(), grading));
        return evaluation == null ? null : evaluation.rawSha256();
    }

    // Knowing the suites is what makes the warning exact; without them the validator falls back to the declared tests.
    // Knowing the tests branch too tells a component only its unchanged starter scores.
    private static List<CompositionWarning> publicationWarnings(CompositionDocument topology,
            EvaluationDocument evaluation, Grading grading) {
        if (grading.scoring() == null || evaluation == null) {
            return CompositionValidator.publicationWarnings(topology, evaluation);
        }
        return CompositionValidator.publicationWarnings(topology, evaluation,
                grading.scoring().scoredBy(grading.yaml(), evaluation),
                StarterOnlyComponents.of(topology, evaluation, grading.yaml(), grading.testsContent()));
    }

    private List<CompositionDiagnostic> capabilityProblems(CompositionDocument topology) {
        List<CompositionDiagnostic> problems = new ArrayList<>();
        for (CompositionDocument.Component component : topology.components() == null ? List.<CompositionDocument.Component>of()
                : topology.components()) {
            if (component != null && component.function() != null && component.mode() != null
                    && component.technologyId() != null) {
                capabilities.unavailableReason(component.technologyId(), component.function(), component.mode())
                        .ifPresent(reason -> problems.add(new CompositionDiagnostic(CODE_CAPABILITY, component.id(),
                                reason)));
            }
        }
        return problems;
    }

    private static byte[] bytes(String text) {
        return text == null ? new byte[0] : text.getBytes(StandardCharsets.UTF_8);
    }

    private static CompositionValidationResponse answer(Parsed<CompositionDocument> topology, V1Projection projection,
            String evaluationSha256, List<CompositionDiagnostic> found, List<CompositionWarning> warnings) {
        boolean valid = found.isEmpty();
        return new CompositionValidationResponse(valid ? "VALID" : "INVALID", valid,
                topology == null ? null : topology.rawSha256(), topology == null ? null : topology.canonicalSha256(),
                evaluationSha256, projection == null ? null : new V1ProjectionView(projection.compatible(),
                        projection.language() == null ? null : projection.language().name(),
                        projection.frontendKind() == null ? null : projection.frontendKind().name(),
                        projection.executionFunction() == null ? null : projection.executionFunction().name(),
                        projection.reason()),
                List.copyOf(found), List.copyOf(warnings));
    }
}
