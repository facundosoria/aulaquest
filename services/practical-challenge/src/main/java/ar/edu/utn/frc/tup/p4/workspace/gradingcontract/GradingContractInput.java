package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentProfileResolver.ComponentProfile;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchProfileResolver.StackState;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What every check of the grading contract may look at. It is immutable and shared by the checks, so a check keeps
 * no state of its own.
 *
 * @param descriptor the grading descriptor, with the block the validator settled on
 * @param evaluation the private composition evaluation, null when the challenge has none
 * @param composition the public composition manifest, null when the challenge has none
 * @param dispatch the profile Practical will dispatch the challenge with
 * @param derivedMapping the block the hidden test folders give, null when the caller did not compute it
 */
@SuppressWarnings("PMD.CommentSize")
public record GradingContractInput(GradingDescriptor descriptor, EvaluationDocument evaluation,
        CompositionDocument composition, DispatchExpectation dispatch, Map<String, String> derivedMapping) {

    /**
     * A content whose folder mapping was not computed, so the checks decide with the descriptor alone.
     * @param gradingDescriptor the grading descriptor
     * @param privateEvaluation the private evaluation, may be null
     * @param publicComposition the public composition, may be null
     * @param dispatchExpectation the profile Practical will dispatch with
     */
    public GradingContractInput(GradingDescriptor gradingDescriptor, EvaluationDocument privateEvaluation,
            CompositionDocument publicComposition, DispatchExpectation dispatchExpectation) {
        this(gradingDescriptor, privateEvaluation, publicComposition, dispatchExpectation, null);
    }

    /**
     * Ids of the components the evaluation selects to be graded.
     * @return the ids in evaluation order, empty without an evaluation or a selection
     */
    public List<String> selectedComponents() {
        return selectionOf(evaluation);
    }

    /**
     * Ids of the components an evaluation selects to be graded, as every check reads them.
     * @param evaluation the private evaluation, null when the challenge has none
     * @return the ids in evaluation order, empty without an evaluation or a selection
     */
    public static List<String> selectionOf(EvaluationDocument evaluation) {
        return evaluation == null || evaluation.selectedComponents() == null ? List.of()
                : evaluation.selectedComponents().stream().filter(id -> id != null && !id.isBlank()).toList();
    }

    /**
     * Ids of the components the manifest declares.
     * @return the ids, empty when the manifest is not known, so a check cannot tell declared from support
     */
    public Optional<Set<String>> declaredComponents() {
        if (composition == null || composition.components() == null) {
            return Optional.empty();
        }
        return Optional.of(composition.components().stream()
                .filter(component -> component != null && component.id() != null)
                .map(CompositionDocument.Component::id).collect(Collectors.toUnmodifiableSet()));
    }

    /**
     * The Sandbox profile Practical will ask for when it dispatches the challenge.
     * @param applies whether the challenge is graded by a Sandbox run at all; false for SQL, which is not
     * @param profile the primary profile of the job, null when none can be resolved
     * @param source what decides the profile, for the teacher (Spanish copy), such as {@code "el lenguaje Java"}
     * @param stackState what the dispatch would carry for a challenge created with a web stack
     * @param components the profile each selected component of the composition is graded with
     * @param stacksTravel whether this deployment sends the stacks of the components, so each one is graded with
     *        the profile of its own stack
     */
    public record DispatchExpectation(boolean applies, String profile, String source, StackState stackState,
            List<ComponentProfile> components, boolean stacksTravel) {

        /**
         * Copies the components so the expectation stays immutable.
         * @param applies whether the challenge is graded by a Sandbox run at all
         * @param profile the primary profile of the job, null when none can be resolved
         * @param source what decides the profile
         * @param stackState what the dispatch would carry for a challenge created with a web stack
         * @param components the profile of each selected component, null for none
         * @param stacksTravel whether this deployment sends the stacks of the components
         */
        public DispatchExpectation {
            components = immutable(components);
        }

        private static List<ComponentProfile> immutable(List<ComponentProfile> items) {
            return items == null ? List.of() : List.copyOf(items);
        }

        /**
         * An expectation of a deployment that sends the stacks of the components.
         * @param graded whether the challenge is graded by a Sandbox run at all
         * @param profileId the primary profile of the job, null when none can be resolved
         * @param decidedBy what decides the profile
         * @param carried what the dispatch would carry for a challenge created with a web stack
         * @param perComponent the profile of each selected component
         */
        public DispatchExpectation(boolean graded, String profileId, String decidedBy, StackState carried,
                List<ComponentProfile> perComponent) {
            this(graded, profileId, decidedBy, carried, perComponent, true);
        }

        /**
         * An expectation without per-component profiles.
         * @param graded whether the challenge is graded by a Sandbox run at all
         * @param profileId the primary profile of the job, null when none can be resolved
         * @param decidedBy what decides the profile
         * @param carried what the dispatch would carry for a challenge created with a web stack
         */
        public DispatchExpectation(boolean graded, String profileId, String decidedBy, StackState carried) {
            this(graded, profileId, decidedBy, carried, List.of(), true);
        }

        /**
         * An expectation whose dispatch carries every stack it needs.
         * @param graded whether the challenge is graded by a Sandbox run at all
         * @param profileId the profile, null when none can be resolved
         * @param decidedBy what decides the profile
         */
        public DispatchExpectation(boolean graded, String profileId, String decidedBy) {
            this(graded, profileId, decidedBy, StackState.CARRIED);
        }

        /**
         * An expectation for a challenge no Sandbox run grades.
         * @return the expectation
         */
        public static DispatchExpectation notApplicable() {
            return new DispatchExpectation(false, null, null, StackState.CARRIED);
        }
    }
}

