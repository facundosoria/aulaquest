package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractInput.DispatchExpectation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Checks the grading content of a challenge against the contract the Sandbox enforces when it grades, so a teacher
 * finds out while authoring instead of after the students submit. It is pure: it reads the texts it is given and
 * runs every {@link GradingContractCheck} on them.
 *
 * <p>In {@link Mode#NORMALIZE} it may also settle the {@code suite_to_component} block first, when the explicit
 * data leave exactly one valid block ({@link SuiteComponentMapping}): the block is written when it is absent, and
 * rewritten or removed only when the teacher did not change it in this save, so a block the teacher wrote is never
 * overwritten; if it is wrong the checks reject it instead. {@link Mode#VERIFY} only reports.
 */
@SuppressWarnings("PMD.CommentSize")
public final class GradingContractValidator {

    /** The checks, run in order; each one is independent of the others. */
    private final List<GradingContractCheck> checks;

    /**
     * Creates a validator.
     * @param contractChecks the checks to run
     */
    public GradingContractValidator(List<GradingContractCheck> contractChecks) {
        this.checks = List.copyOf(contractChecks);
    }

    /**
     * The validator with every rule of the contract.
     * @return the validator
     */
    public static GradingContractValidator standard() {
        return new GradingContractValidator(List.of(new SuiteComponentMappingCheck(), new DispatchProfileCheck()));
    }

    /**
     * Validates, and in {@link Mode#NORMALIZE} settles the derived block.
     * @param request the content
     * @return the problems and, when the descriptor has to change, its new text
     */
    public Verdict validate(Request request) {
        if (request.gradingYaml() == null) {
            return new Verdict(request.readProblems(), null);
        }
        GradingDescriptor.Readout readout = GradingDescriptor.read(request.gradingYaml());
        List<GradingContractProblem> problems = new ArrayList<>(request.readProblems());
        readout.problems().forEach(problem -> problems.add(
                new GradingContractProblem(GradingContractProblem.DESCRIPTOR_UNREADABLE, problem)));
        if (!problems.isEmpty()) {
            return new Verdict(problems, null);
        }
        Optional<GradingDescriptor> read = readout.descriptor();
        if (read.isEmpty()) {
            // Every read problem is already in the list above; a descriptor without problems is not a state this
            // readout can produce, so nothing is checked instead of failing the whole flow.
            return new Verdict(problems, null);
        }
        GradingDescriptor descriptor = read.get();
        GradingContractInput input = new GradingContractInput(descriptor, request.evaluation(), request.composition(),
                request.dispatch(), request.derivedMapping());
        String rewritten = null;
        if (request.mode() == Mode.NORMALIZE) {
            Optional<Settled> settled = settle(input, request.previousGradingYaml());
            if (settled.isPresent()) {
                input = new GradingContractInput(descriptor.withMapping(settled.get().mapping()), input.evaluation(),
                        input.composition(), input.dispatch(), input.derivedMapping());
                rewritten = settled.get().mapping() == null ? SuiteToComponentBlock.remove(request.gradingYaml())
                        : SuiteToComponentBlock.write(request.gradingYaml(), settled.get().mapping());
            }
        }
        for (GradingContractCheck check : checks) {
            problems.addAll(check.check(input));
        }
        return new Verdict(problems, rewritten);
    }

    // The block the data determine, when the current one differs and Practical may replace it.
    private static Optional<Settled> settle(GradingContractInput input, String previousYaml) {
        Map<String, String> current = input.descriptor().suiteToComponent();
        Optional<Map<String, String>> determined = SuiteComponentMapping.determined(input);
        if (determined.isEmpty() && input.evaluation() != null) {
            return Optional.empty();
        }
        Map<String, String> target = determined.orElse(null);
        if (Objects.equals(current, target)) {
            return Optional.empty();
        }
        boolean untouched = current == null || previousYaml != null && GradingDescriptor.read(previousYaml)
                .descriptor().map(previous -> Objects.equals(previous.suiteToComponent(), current)).orElse(false);
        return untouched ? Optional.of(new Settled(target)) : Optional.empty();
    }

    private record Settled(Map<String, String> mapping) {
    }

    /** What the caller lets the validator do. */
    public enum Mode {

        /** The editor save and the provisioning: the determined block may be written. */
        NORMALIZE,

        /** The publication readiness and the Git push: nothing is written, every gap is reported. */
        VERIFY
    }

    /**
     * The content to validate.
     * @param gradingYaml the text of {@code tests/grading.yml}, null when the challenge has none
     * @param previousGradingYaml the text before this save, null when there was none; pass the same text as
     *        {@code gradingYaml} when nobody is editing it, as the provisioning does
     * @param evaluation the private composition evaluation, null when the challenge has none
     * @param composition the public composition manifest, null when the challenge has none
     * @param dispatch the profile Practical will dispatch the challenge with
     * @param readProblems problems found reading the other inputs, such as an unreadable evaluation
     * @param mode what the validator may do
     * @param derivedMapping the block the hidden test folders give, null when the caller did not compute it
     */
    public record Request(String gradingYaml, String previousGradingYaml, EvaluationDocument evaluation,
            CompositionDocument composition, DispatchExpectation dispatch, List<GradingContractProblem> readProblems,
            Mode mode, Map<String, String> derivedMapping) {

        /**
         * A request whose folder mapping was not computed, so the checks decide with the descriptor alone.
         * @param descriptorText the text of the descriptor
         * @param previousText its text before this save
         * @param privateEvaluation the private evaluation, may be null
         * @param publicComposition the public composition, may be null
         * @param expectedDispatch the expected dispatch profile
         * @param problems the problems of reading the files
         * @param validatorMode what the validator may do
         */
        public Request(String descriptorText, String previousText, EvaluationDocument privateEvaluation,
                CompositionDocument publicComposition, DispatchExpectation expectedDispatch,
                List<GradingContractProblem> problems, Mode validatorMode) {
            this(descriptorText, previousText, privateEvaluation, publicComposition, expectedDispatch, problems,
                    validatorMode, null);
        }

        /** Copies the problems. */
        public Request {
            readProblems = List.copyOf(readProblems);
        }
    }

    /**
     * The outcome of a validation.
     * @param problems every problem found, empty when the content satisfies the contract
     * @param rewrittenGradingYaml the new text of {@code tests/grading.yml}, null when it stays as it is
     */
    public record Verdict(List<GradingContractProblem> problems, String rewrittenGradingYaml) {

        /** Copies the problems. */
        public Verdict {
            problems = List.copyOf(problems);
        }

        /**
         * Tells whether the content satisfies the contract.
         * @return true without problems
         */
        public boolean satisfied() {
            return problems.isEmpty();
        }

        /**
         * The new text of the descriptor.
         * @return the text, empty when it stays as it is
         */
        public Optional<String> rewrite() {
            return Optional.ofNullable(rewrittenGradingYaml);
        }

        /**
         * The problems as lines of the list a rejected save answers.
         * @return one line per problem
         */
        public List<String> missingPieces() {
            return problems.stream().map(GradingContractProblem::asMissingPiece).toList();
        }
    }
}

