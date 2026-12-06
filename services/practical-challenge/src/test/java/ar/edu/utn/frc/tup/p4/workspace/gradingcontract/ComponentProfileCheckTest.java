package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentProfileResolver.ComponentProfile;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchProfileResolver.StackState;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractInput.DispatchExpectation;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Each selected component is checked with the profile of its own stack, next to the primary profile of the job. */
class ComponentProfileCheckTest {

    private static final String SPRING = "java21-spring";

    private static final String VITEST = "node22-vitest";

    private final DispatchProfileCheck check = new DispatchProfileCheck();

    @Test
    void aJavaScriptChallengeWithASpringComponentAcceptsTheVitestProfile() {
        List<GradingContractProblem> problems = check(VITEST, expectation(VITEST,
                new ComponentProfile("api", "spring-boot", SPRING)), evaluation("api"));

        assertThat(problems).isEmpty();
    }

    @Test
    void distinctProfilesNeedTheSourceRootOfEverySelectedComponent() {
        List<GradingContractProblem> problems = check(VITEST, expectation(VITEST,
                new ComponentProfile("api", "spring-boot", SPRING), new ComponentProfile("lib", null, VITEST)),
                evaluationWithoutRoot("api", "lib"));

        assertThat(problems).extracting(GradingContractProblem::code)
                .containsExactly(GradingContractProblem.COMPONENT_SOURCE_ROOT_MISSING);
        assertThat(problems.get(0).message()).contains("source_root", "api", "lib", SPRING, VITEST);
    }

    @Test
    void aSingleProfileNeedsNoSourceRoot() {
        List<GradingContractProblem> problems = check("java21-junit", expectation("java21-junit",
                new ComponentProfile("api", null, "java21-junit"), new ComponentProfile("lib", null, "java21-junit")),
                evaluationWithoutRoot("api", "lib"));

        assertThat(problems).isEmpty();
    }

    @Test
    void moreThanTheGradedLimitWithDistinctProfilesIsRefused() {
        ComponentProfile[] five = {new ComponentProfile("a", "spring-boot", SPRING),
            new ComponentProfile("b", null, VITEST), new ComponentProfile("c", null, VITEST),
            new ComponentProfile("d", null, VITEST), new ComponentProfile("e", null, VITEST)};

        List<GradingContractProblem> problems = check(VITEST, expectation(VITEST, five),
                evaluation("a", "b", "c", "d", "e"));

        assertThat(problems).extracting(GradingContractProblem::code)
                .containsExactly(GradingContractProblem.COMPONENT_LIMIT_EXCEEDED);
        assertThat(problems.get(0).message()).contains("5", "4");
    }

    @Test
    void aComponentWhoseStackHasNoProfileIsUnresolvedAndNamed() {
        List<GradingContractProblem> problems = check(VITEST, expectation(VITEST,
                new ComponentProfile("billing", "cobol-batch", null)), evaluation("billing"));

        assertThat(problems).extracting(GradingContractProblem::code)
                .containsExactly(GradingContractProblem.PROFILE_UNRESOLVED);
        assertThat(problems.get(0).message()).contains("billing", "cobol-batch");
    }

    @Test
    void theDeclaredProfileStillHasToBeThePrimaryOne() {
        List<GradingContractProblem> problems = check(SPRING, expectation(VITEST,
                new ComponentProfile("api", "spring-boot", SPRING)), evaluation("api"));

        assertThat(problems).extracting(GradingContractProblem::code)
                .containsExactly(GradingContractProblem.PROFILE_MISMATCH);
    }

    @Test
    void aSelectedComponentWithoutAStackThatRunsAnotherLanguageIsRefusedAndNamed() {
        List<GradingContractProblem> problems = check("java21-junit", expectation("java21-junit",
                new ComponentProfile("api", null, "java21-junit", null, false),
                new ComponentProfile("scripts", null, "java21-junit", null, true)), evaluation("api", "scripts"));

        assertThat(problems).extracting(GradingContractProblem::code)
                .containsExactly(GradingContractProblem.COMPONENT_STACK_REQUIRED);
        assertThat(problems.get(0).message()).contains("scripts", "java21-junit").doesNotContain("'api'");
    }

    @Test
    void aStacklessComponentOfTheLanguageOfTheChallengeIsStillAccepted() {
        List<GradingContractProblem> problems = check("java21-junit", expectation("java21-junit",
                new ComponentProfile("api", null, "java21-junit")), evaluation("api"));

        assertThat(problems).isEmpty();
    }

    @Test
    void mixedProfilesFailWhenTheDeploymentDoesNotSendTheStacks() {
        List<GradingContractProblem> problems = check("java21-junit", withoutStacks("java21-junit",
                new ComponentProfile("api", null, "java21-junit"),
                new ComponentProfile("scripts", "javascript-console", "java21-junit", VITEST, false)),
                evaluation("api", "scripts"));

        assertThat(problems).extracting(GradingContractProblem::code)
                .containsExactly(GradingContractProblem.COMPONENT_STACKS_NOT_DISPATCHED);
        assertThat(problems.get(0).message()).contains("java21-junit", VITEST, "dispatch-component-stacks");
    }

    @Test
    void aSingleProfileIsAcceptedWhenTheDeploymentDoesNotSendTheStacks() {
        List<GradingContractProblem> problems = check("java21-junit", withoutStacks("java21-junit",
                new ComponentProfile("api", "java-console", "java21-junit", "java21-junit", false),
                new ComponentProfile("lib", null, "java21-junit")), evaluation("api", "lib"));

        assertThat(problems).isEmpty();
    }

    @Test
    void theLimitAppliesToAPerComponentJobEvenWhenEveryComponentRunsTheSameProfile() {
        ComponentProfile[] five = {new ComponentProfile("a", null, VITEST), new ComponentProfile("b", null, VITEST),
            new ComponentProfile("c", null, VITEST), new ComponentProfile("d", null, VITEST),
            new ComponentProfile("e", null, VITEST)};

        List<GradingContractProblem> perComponent = check(VITEST, expectation(VITEST, five),
                evaluation("a", "b", "c", "d", "e"));
        List<GradingContractProblem> wholeJob = check(VITEST, expectation(VITEST, five),
                evaluationWithoutRoot("a", "b", "c", "d", "e"));

        assertThat(perComponent).extracting(GradingContractProblem::code)
                .containsExactly(GradingContractProblem.COMPONENT_LIMIT_EXCEEDED);
        assertThat(wholeJob).isEmpty();
    }

    @Test
    void aComponentSelectedSeveralTimesCountsOnceAgainstTheLimit() {
        ComponentProfile[] repeated = {new ComponentProfile("a", "spring-boot", SPRING),
            new ComponentProfile("a", "spring-boot", SPRING), new ComponentProfile("b", null, VITEST),
            new ComponentProfile("b", null, VITEST), new ComponentProfile("c", null, VITEST)};

        List<GradingContractProblem> problems = check(VITEST, expectation(VITEST, repeated),
                evaluation("a", "b", "c"));

        assertThat(problems).isEmpty();
    }

    private List<GradingContractProblem> check(String declared, DispatchExpectation dispatch,
            EvaluationDocument evaluation) {
        return check.check(new GradingContractInput(new GradingDescriptor(declared, List.of("unit"), null),
                evaluation, null, dispatch));
    }

    private static DispatchExpectation withoutStacks(String primary, ComponentProfile... components) {
        return new DispatchExpectation(true, primary, "el lenguaje Java", StackState.CARRIED, List.of(components),
                false);
    }

    private static DispatchExpectation expectation(String primary, ComponentProfile... components) {
        return new DispatchExpectation(true, primary, "el lenguaje JavaScript", StackState.CARRIED,
                List.of(components));
    }

    private static EvaluationDocument evaluation(String... ids) {
        return parse(ids, true);
    }

    private static EvaluationDocument evaluationWithoutRoot(String... ids) {
        return parse(ids, false);
    }

    private static EvaluationDocument parse(String[] ids, boolean withRoot) {
        List<String> entries = new ArrayList<>();
        List<String> selected = new ArrayList<>();
        for (String id : ids) {
            selected.add("\"" + id + "\"");
            entries.add("{\"component_id\":\"" + id + "\","
                    + (withRoot ? "\"source_root\":\"components/" + id + "\"," : "") + "\"hidden_tests\":[]}");
        }
        String json = "{\"composition_version\":2,\"selected_components\":[" + String.join(",", selected)
                + "],\"components\":[" + String.join(",", entries) + "]}";
        return CompositionParser.parseEvaluation(json.getBytes(StandardCharsets.UTF_8)).document();
    }
}
