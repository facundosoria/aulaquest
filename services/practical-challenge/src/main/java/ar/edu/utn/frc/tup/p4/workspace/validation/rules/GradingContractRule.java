package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateContentFacts;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractMode;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractProblem;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractService;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Mode;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingDescriptor;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * SUP-008: the grading content breaks the contract the Sandbox enforces when it grades: the composition evaluation
 * and {@code suite_to_component} of {@code tests/grading.yml} disagree, or the descriptor declares a profile other
 * than the one Practical dispatches the challenge with. It is the same {@code GradingContractService} the editor
 * save and the publication readiness run, here for the commits that arrive by Git push, which Practical cannot
 * rewrite: it only reports, with one finding per problem.
 *
 * <p>Its severity follows {@code app.grading-contract.mode}: an {@code ERROR} in {@code on}, a {@code WARN} in
 * {@code shadow} and no finding at all in {@code off}, like the rest of the validation does under
 * {@code app.template-validation.mode}. The descriptor is also found where the tests branch kept it before the
 * canonical layout ({@code grading.yml} and {@code template/grading.yml}), which the save canonicalizes.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class GradingContractRule implements TemplateValidationRule {

    /** Stable code of this rule. */
    private static final String RULE_CODE = "SUP-008";

    /** Paths the tests branch may keep the descriptor under, before the platform canonicalizes it. */
    private static final List<String> LEGACY_DESCRIPTOR_PATHS = List.of("grading.yml", "template/grading.yml");

    /** Fixed message of every finding. */
    private static final String MESSAGE = "The grading descriptor breaks the contract the Sandbox enforces";

    /** Fixed hints, by problem code; a problem without one gets the general hint. */
    private static final Map<String, String> HINTS = Map.ofEntries(
            Map.entry(GradingContractProblem.MAPPING_MISSING, "Add suite_to_component naming every suite and its "
                    + "selected component; with one selected component, a save in the editor writes it."),
            Map.entry(GradingContractProblem.MAPPING_WITHOUT_EVALUATION,
                    "Remove suite_to_component or add tests/composition-evaluation.json."),
            Map.entry(GradingContractProblem.MAPPING_UNKNOWN_SUITE,
                    "Name only the suites grading.yml declares in suite_to_component."),
            Map.entry(GradingContractProblem.MAPPING_INCOMPLETE,
                    "Map every suite of grading.yml in suite_to_component."),
            Map.entry(GradingContractProblem.COMPONENT_UNKNOWN,
                    "Point each suite to a component the composition declares and selects."),
            Map.entry(GradingContractProblem.COMPONENT_NOT_SELECTED,
                    "Point each suite to a component selected in tests/composition-evaluation.json."),
            Map.entry(GradingContractProblem.PROFILE_MISSING, "Declare the profile Practical dispatches with."),
            Map.entry(GradingContractProblem.PROFILE_MISMATCH,
                    "Declare the profile Practical dispatches the challenge with: the one of the language toolchain "
                            + "or of the declared web stack."),
            Map.entry(GradingContractProblem.WEB_STACK_NOT_COMPOSED,
                    "Add to .tpi/composition.json a component that carries the web stack of the challenge."),
            Map.entry(GradingContractProblem.WEB_STACK_NOT_DISPATCHED,
                    "Turn on app.fullstack.dispatch-component-stacks in the deployment, or the challenge can never "
                            + "be graded."),
            Map.entry(GradingContractProblem.PROFILE_UNRESOLVED,
                    "Enable a toolchain for the language of the challenge, or give the component a stack this "
                            + "deployment runs."),
            Map.entry(GradingContractProblem.COMPONENT_SOURCE_ROOT_MISSING,
                    "Declare source_root for every selected component in tests/composition-evaluation.json: "
                            + "components graded with different profiles are graded one by one."),
            Map.entry(GradingContractProblem.COMPONENT_LIMIT_EXCEEDED,
                    "Select at most four components for grading in tests/composition-evaluation.json."),
            Map.entry(GradingContractProblem.COMPONENT_STACK_REQUIRED,
                    "Give the component a stack that runs its language (for example javascript-console or "
                            + "typescript-console), or select only components that run the language of the "
                            + "challenge."),
            Map.entry(GradingContractProblem.COMPONENT_STACKS_NOT_DISPATCHED,
                    "Turn on app.fullstack.dispatch-component-stacks in the deployment, or select only components "
                            + "that run the same grading profile."));

    /** General hint. */
    private static final String GENERAL_HINT = "Fix tests/grading.yml and the composition files so they agree.";

    /** The checks of the grading contract. */
    private final GradingContractService contract;

    /**
     * Creates the rule.
     * @param gradingContract the checks of the grading contract
     */
    public GradingContractRule(GradingContractService gradingContract) {
        this.contract = gradingContract;
    }

    @Override
    public String code() {
        return RULE_CODE;
    }

    @Override
    public Stage stage() {
        return Stage.STRUCTURE;
    }

    @Override
    public List<TemplateDiagnostic> evaluate(ValidationContext context) {
        GradingContractMode mode = contract.contractMode();
        if (mode == GradingContractMode.OFF || !context.tests().exists()) {
            return List.of();
        }
        Optional<DescriptorText> descriptor = descriptor(context);
        if (descriptor.isEmpty()) {
            return List.of();
        }
        String grading = descriptor.get().text();
        TemplateContentFacts facts = context.facts();
        String root = facts.editorRoot() == null || facts.editorRoot().isBlank() ? "" : facts.editorRoot() + "/";
        GradingContractService.Subject subject = new GradingContractService.Subject(languageOf(facts),
                facts.stackId(), grading, grading,
                context.text(context.tests(), EvaluationDocument.PATH).orElse(null),
                context.text(context.main(), root + CompositionDocument.PATH).orElse(null));
        DiagnosticSeverity severity = mode == GradingContractMode.ON
                ? DiagnosticSeverity.ERROR : DiagnosticSeverity.WARN;
        return contract.evaluate(subject, Mode.VERIFY).problems().stream()
                .map(problem -> finding(problem, severity, descriptor.get().path())).toList();
    }

    // The validation reads the descriptor wherever the tests branch keeps it: the canonical path, or the legacy ones
    // the sanitizer and the save canonicalize to it before the Sandbox ever sees them.
    private static Optional<DescriptorText> descriptor(ValidationContext context) {
        Optional<String> canonical = context.text(context.tests(), GradingDescriptor.PATH);
        if (canonical.isPresent()) {
            return Optional.of(new DescriptorText(canonical.get(), GradingDescriptor.PATH));
        }
        return LEGACY_DESCRIPTOR_PATHS.stream()
                .map(path -> context.text(context.tests(), path).map(text -> new DescriptorText(text, path)))
                .flatMap(Optional::stream)
                .findFirst();
    }

    // The dispatch reads a catalog row without a language as Java (AttemptStackLanguage); the check follows it.
    private static ProgrammingLanguage languageOf(TemplateContentFacts facts) {
        return facts.language() == null ? ProgrammingLanguage.JAVA : facts.language();
    }

    private static TemplateDiagnostic finding(GradingContractProblem problem, DiagnosticSeverity severity,
            String descriptorPath) {
        boolean aboutDescriptor = GradingDescriptor.PATH.equals(problem.path());
        String path = aboutDescriptor ? descriptorPath : problem.path();
        String branch = aboutDescriptor ? TemplateTree.TESTS : branchOf(problem.path());
        return TemplateDiagnostic.of(severity, RULE_CODE, DiagnosticCategory.INVALID_CONTENT,
                branch, path, MESSAGE, HINTS.getOrDefault(problem.code(), GENERAL_HINT))
                .withParams(Map.of("problem", problem.code()));
    }

    // The composition files live on the public branch, except the evaluation of the tests wrapper.
    private static String branchOf(String path) {
        return path != null && path.startsWith(TemplateTree.TESTS + "/") ? TemplateTree.TESTS : TemplateTree.MAIN;
    }

    /**
     * The descriptor as the push carries it.
     * @param text the text of {@code grading.yml}
     * @param path where the tests branch keeps it
     */
    private record DescriptorText(String text, String path) {
    }
}
