package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The switch of the graded frontend of a Java bug-fixing challenge: off by default, it changes nothing; on, it only
 * applies to a JavaScript or TypeScript frontend without a web stack, and it refuses the combination while the
 * deployment cannot make the frontend run in every attempt.
 */
class ChallengeLanguagePolicyGradedFrontendTest {

    private static final String SWITCH = ChallengeLanguagePolicy.BUG_FIXING_GRADED_FRONTEND_PROPERTY;

    private static ChallengeLanguagePolicy policy(MockEnvironment environment) {
        return new ChallengeLanguagePolicy(new ToolchainRegistry(List.of(new JavaToolchainModule())),
                SqlFeature.disabled(), environment);
    }

    private static MockEnvironment served() {
        return new MockEnvironment().withProperty(SWITCH, "true")
                .withProperty("app.fullstack.dispatch-component-stacks", "true")
                .withProperty("app.publication.freeze-enabled", "true")
                .withProperty("app.fullstack.stacks.typescript-frontend.enabled", "true")
                .withProperty("app.fullstack.stacks.javascript-frontend.enabled", "true");
    }

    @Test
    void offByDefaultNothingIsGradedAndNothingIsRefused() {
        ChallengeLanguagePolicy policy = policy(new MockEnvironment());

        assertThat(policy.gradesBugFixingFrontend()).isFalse();
        assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, (String) null)).isFalse();
        assertThat(policy.gradedFrontendProblem(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, (String) null)).isEmpty();
    }

    @Test
    void onItAppliesToAJavaScriptOrTypeScriptFrontendWithNoStackOrASpringBootOneOnly() {
        ChallengeLanguagePolicy policy = policy(served());

        assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, (String) null)).isTrue();
        assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.JAVASCRIPT, (String) null)).isTrue();
        assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.ANGULAR, (String) null)).isFalse();
        assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.NONE, (String) null)).isFalse();
        assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, "aspnet-core")).isFalse();
        assertThat(policy.isGradedFrontendBugFixing(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.JAVA, FrontendKind.TYPESCRIPT, (String) null)).isFalse();
        assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.CSHARP,
                FrontendKind.TYPESCRIPT, (String) null)).isFalse();
    }

    @Test
    void aServedDeploymentAcceptsTheCombination() {
        assertThat(policy(served()).gradedFrontendProblem(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, (String) null)).isEmpty();
    }

    @Test
    void withoutTheStacksOrThePublicationFreezeTheCombinationIsRefusedNamingWhatIsOff() {
        MockEnvironment environment = new MockEnvironment().withProperty(SWITCH, "true")
                .withProperty("app.fullstack.stacks.typescript-frontend.enabled", "true");

        assertThat(policy(environment).gradedFrontendProblem(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, (String) null)).hasValueSatisfying(reason -> assertThat(reason)
                .contains("app.fullstack.dispatch-component-stacks", "app.publication.freeze-enabled")
                .doesNotContain("app.fullstack.stacks.typescript-frontend.enabled"));
    }

    @Test
    void aFrontendStackThatIsOffIsNamedToo() {
        MockEnvironment environment = served().withProperty("app.fullstack.stacks.javascript-frontend.enabled",
                "false");

        assertThat(policy(environment).gradedFrontendProblem(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.JAVASCRIPT, (String) null))
                .hasValue("Bug fixing with a graded javascript frontend needs "
                        + "app.fullstack.stacks.javascript-frontend.enabled on");
    }

    @Test
    void aSpringBootStackWithAScriptFrontendIsGradedLikeNoStack() {
        ChallengeLanguagePolicy policy = policy(served());

        for (String stack : List.of("spring-boot", "spring-boot-jpa-h2")) {
            assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                    FrontendKind.TYPESCRIPT, stack)).as(stack).isTrue();
            assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                    FrontendKind.JAVASCRIPT, stack)).as(stack).isTrue();
            assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                    FrontendKind.ANGULAR, stack)).as(stack).isFalse();
            assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                    FrontendKind.NONE, stack)).as(stack).isFalse();
        }
        assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, (String) null)).isTrue();
        assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, " ")).isTrue();
    }

    @Test
    void anotherStackOrTypeOrLanguageIsNeverGraded() {
        ChallengeLanguagePolicy policy = policy(served());

        assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, "dotnet-api")).isFalse();
        assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, "python-fastapi")).isFalse();
        assertThat(policy.isGradedFrontendBugFixing(ChallengeType.REFACTORING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, "spring-boot")).isFalse();
        assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.CSHARP,
                FrontendKind.TYPESCRIPT, "spring-boot")).isFalse();
        assertThat(policy.gradedFrontendProblem(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, "dotnet-api")).isEmpty();
    }

    @Test
    void aSpringBootStackNeedsTheSamePrerequisitesAsNoStack() {
        MockEnvironment environment = new MockEnvironment().withProperty(SWITCH, "true");

        assertThat(policy(served()).gradedFrontendProblem(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, "spring-boot")).isEmpty();
        assertThat(policy(environment).gradedFrontendProblem(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, "spring-boot-jpa-h2")).hasValueSatisfying(reason -> assertThat(reason)
                .contains("app.fullstack.dispatch-component-stacks", "app.publication.freeze-enabled",
                        "app.fullstack.stacks.typescript-frontend.enabled"));
        assertThat(policy(environment).gradedFrontendProblem(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.ANGULAR, "spring-boot")).isEmpty();
    }

    @Test
    void aWebStackOtherThanSpringBootIsNotGraded() {
        ChallengeLanguagePolicy policy = policy(served());

        assertThat(policy.gradedFrontendProblem(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, "aspnet-core")).isEmpty();
        assertThat(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, "aspnet-core")).isFalse();
    }
}
