package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The answer for one concrete combination, which the catalog publishes and creation enforces: composability of
 * the frontend and a base template that the creation resolver finds, bound templates first.
 */
class ChallengeCompositionAvailabilityTest {

    private static final ChallengeType ALGORITHMS = ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS;
    private static final FrontendStackAvailabilityPort ONLY_JAVASCRIPT = language -> language
            == ProgrammingLanguage.JAVA ? List.of(FrontendKind.NONE, FrontendKind.JAVASCRIPT)
            : List.of(FrontendKind.NONE);
    private static final FrontendStackAvailabilityPort JAVA_AND_CSHARP_ANGULAR = language ->
            language == ProgrammingLanguage.JAVA || language == ProgrammingLanguage.CSHARP
                    ? List.of(FrontendKind.NONE, FrontendKind.ANGULAR)
                    : List.of(FrontendKind.NONE);

    private static MockEnvironment csharpFrontendTemplate() {
        return new MockEnvironment()
                .withProperty("app.toolchain.csharp.frontend.angular.base-template-repository", "org/csharp-angular");
    }

    private static WorkspaceGitProperties globalTemplate() {
        WorkspaceGitProperties git = new WorkspaceGitProperties();
        git.getGithub().setBaseTemplateRepository("org/base-template");
        git.getGithub().setBaseTemplateCommitSha("a".repeat(40));
        return git;
    }

    private static ChallengeTypeEntity bound(String repository) {
        return ChallengeTypeEntity.builder().id("row").templateRepositoryUrl(repository).build();
    }

    private static ChallengeCompositionAvailability availability(FrontendStackAvailabilityPort stacks,
            MockEnvironment environment, PracticalChallengeCatalog bindings, WorkspaceGitProperties git) {
        return new ChallengeCompositionAvailability(stacks, ToolchainProperties.from(environment), bindings, git);
    }

    @Test
    void aFrontendTheStackCannotComposeIsRefusedWhateverTheTemplates() {
        PracticalChallengeCatalog bindings = mock(PracticalChallengeCatalog.class);
        when(bindings.findType(ALGORITHMS, ProgrammingLanguage.JAVA, FrontendKind.ANGULAR))
                .thenReturn(Optional.of(bound("org/java-angular")));
        ChallengeCompositionAvailability composition = availability(ONLY_JAVASCRIPT, new MockEnvironment(),
                bindings, globalTemplate());

        assertThat(composition.composabilityProblem(ProgrammingLanguage.JAVA, FrontendKind.ANGULAR))
                .contains("Angular frontend stack is not configured for composition");
        assertThat(composition.unavailableReason(ALGORITHMS, ProgrammingLanguage.JAVA, FrontendKind.ANGULAR))
                .contains("Angular frontend stack is not configured for composition");
        assertThat(composition.composabilityProblem(ProgrammingLanguage.JAVA, FrontendKind.JAVASCRIPT)).isEmpty();
    }

    @Test
    void theStaticFrontendIsRefusedEvenWhenTheStackWouldComposeIt() {
        ChallengeCompositionAvailability composition = availability(language -> List.of(FrontendKind.values()),
                new MockEnvironment(), null, globalTemplate());

        assertThat(composition.composabilityProblem(ProgrammingLanguage.JAVA, FrontendKind.STATIC))
                .contains("The frontend_kind 'STATIC' is no longer offered for new challenges");
        assertThat(composition.composabilityProblem(ProgrammingLanguage.JAVA, FrontendKind.ANGULAR)).isEmpty();
    }

    @Test
    void aPartiallyBoundLanguageIsJudgedPerChallengeType() {
        PracticalChallengeCatalog bindings = mock(PracticalChallengeCatalog.class);
        when(bindings.findType(ALGORITHMS, ProgrammingLanguage.JAVA, FrontendKind.JAVASCRIPT))
                .thenReturn(Optional.of(bound("org/java-javascript")));
        when(bindings.findType(ChallengeType.SOKOBAN_CODE_GATES, ProgrammingLanguage.JAVA, FrontendKind.JAVASCRIPT))
                .thenReturn(Optional.empty());
        ChallengeCompositionAvailability composition = availability(ONLY_JAVASCRIPT, new MockEnvironment(),
                bindings, globalTemplate());

        assertThat(composition.unavailableReason(ALGORITHMS, ProgrammingLanguage.JAVA, FrontendKind.JAVASCRIPT))
                .isEmpty();
        assertThat(composition.unavailableReason(ChallengeType.SOKOBAN_CODE_GATES, ProgrammingLanguage.JAVA,
                FrontendKind.JAVASCRIPT)).contains("JavaScript base template is not configured for this challenge type");
    }

    @Test
    void aFrontendSettingResolvesEveryTypeWithoutAnyBinding() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.toolchain.java.frontend.javascript.base-template-repository", "org/java-javascript");
        ChallengeCompositionAvailability composition = availability(ONLY_JAVASCRIPT, environment, null,
                globalTemplate());

        assertThat(composition.unavailableReason(ALGORITHMS, ProgrammingLanguage.JAVA, FrontendKind.JAVASCRIPT))
                .isEmpty();
        assertThat(composition.unavailableReason(ChallengeType.SOKOBAN_CODE_GATES, ProgrammingLanguage.JAVA,
                FrontendKind.JAVASCRIPT)).isEmpty();
    }

    @Test
    void aJavaChallengeResolvesAShippedTemplateEvenWithoutTheGlobalOneOrABinding() {
        PracticalChallengeCatalog bindings = mock(PracticalChallengeCatalog.class);
        when(bindings.findType(ALGORITHMS, ProgrammingLanguage.JAVA, FrontendKind.NONE))
                .thenReturn(Optional.of(bound("org/java-row")));

        assertThat(availability(ONLY_JAVASCRIPT, new MockEnvironment(), null, globalTemplate())
                .unavailableReason(ALGORITHMS, ProgrammingLanguage.JAVA, FrontendKind.NONE)).isEmpty();
        assertThat(availability(ONLY_JAVASCRIPT, new MockEnvironment(), bindings, null)
                .unavailableReason(ALGORITHMS, ProgrammingLanguage.JAVA, FrontendKind.NONE)).isEmpty();
        // Java ships its own verified pair, so a deployment that configures nothing can still create one.
        assertThat(availability(ONLY_JAVASCRIPT, new MockEnvironment(), null, null)
                .unavailableReason(ALGORITHMS, ProgrammingLanguage.JAVA, FrontendKind.NONE)).isEmpty();
    }

    @Test
    void aLanguageWithoutAShippedPinOrABindingIsStillReportedAsNotConfigured() {
        assertThat(availability(ONLY_JAVASCRIPT, new MockEnvironment(), null, globalTemplate())
                .unavailableReason(ALGORITHMS, ProgrammingLanguage.TYPESCRIPT, FrontendKind.NONE))
                .contains("TypeScript base template is not configured for this challenge type");
        assertThat(availability(ONLY_JAVASCRIPT, new MockEnvironment(), null, null)
                .unavailableReason(ALGORITHMS, ProgrammingLanguage.TYPESCRIPT, FrontendKind.NONE))
                .contains("TypeScript base template is not configured for this challenge type");
    }

    @Test
    void anIncompleteLanguagePinIsReportedAsSuchWhileABoundTemplateStillWins() {
        MockEnvironment incomplete = new MockEnvironment()
                .withProperty("app.toolchain.javascript.base-template-repository", "org/custom");
        PracticalChallengeCatalog bindings = mock(PracticalChallengeCatalog.class);
        when(bindings.findType(ALGORITHMS, ProgrammingLanguage.JAVASCRIPT, FrontendKind.NONE))
                .thenReturn(Optional.of(bound("org/row")));

        assertThat(availability(ONLY_JAVASCRIPT, incomplete, null, globalTemplate())
                .unavailableReason(ALGORITHMS, ProgrammingLanguage.JAVASCRIPT, FrontendKind.NONE))
                .contains("JavaScript base template pin is incomplete: repository and commit must be set together");
        assertThat(availability(ONLY_JAVASCRIPT, incomplete, bindings, globalTemplate())
                .unavailableReason(ALGORITHMS, ProgrammingLanguage.JAVASCRIPT, FrontendKind.NONE)).isEmpty();
    }

    @Test
    void withoutAWiredStackCreationDoesNotRejectButThePublishedAnswerDoes() {
        ChallengeCompositionAvailability composition = availability(null, new MockEnvironment(), null,
                globalTemplate());

        assertThat(composition.composabilityProblem(ProgrammingLanguage.JAVA, FrontendKind.ANGULAR)).isEmpty();
        assertThat(composition.unavailableReason(ALGORITHMS, ProgrammingLanguage.JAVA, FrontendKind.ANGULAR))
                .contains("Angular frontend stack is not configured for composition");
        assertThat(composition.unavailableReason(ALGORITHMS, ProgrammingLanguage.JAVA, FrontendKind.NONE)).isEmpty();
    }

    @Test
    void aRefactoringChallengeRejectsEveryFrontendBeforeStackOrTemplate() {
        ChallengeCompositionAvailability composition = availability(ONLY_JAVASCRIPT, new MockEnvironment(),
                null, globalTemplate());

        assertThat(composition.unavailableReason(ChallengeType.REFACTORING, ProgrammingLanguage.JAVA,
                FrontendKind.JAVASCRIPT)).contains("The challenge type REFACTORING does not accept a frontend_kind");
        assertThat(composition.unavailableReason(ChallengeType.REFACTORING, ProgrammingLanguage.JAVA,
                FrontendKind.ANGULAR)).contains("The challenge type REFACTORING does not accept a frontend_kind");
        assertThat(composition.unavailableReason(ChallengeType.REFACTORING, ProgrammingLanguage.JAVA,
                FrontendKind.NONE)).isEmpty();
    }

    @Test
    void aFrontendComposesWithACsharpBackendAndStillRefusesALanguageThatCannotRunOne() {
        ChallengeCompositionAvailability composition = availability(JAVA_AND_CSHARP_ANGULAR,
                csharpFrontendTemplate(), null, globalTemplate());

        assertThat(composition.composabilityProblem(ProgrammingLanguage.CSHARP, FrontendKind.ANGULAR)).isEmpty();
        assertThat(composition.unavailableReason(ALGORITHMS, ProgrammingLanguage.CSHARP, FrontendKind.ANGULAR))
                .isEmpty();
        assertThat(composition.composabilityProblem(ProgrammingLanguage.JAVASCRIPT, FrontendKind.ANGULAR))
                .hasValueSatisfying(reason -> assertThat(reason).contains("Java or C#")
                        .doesNotContain("app.toolchain"));
        assertThat(composition.unavailableReason(ALGORITHMS, ProgrammingLanguage.TYPESCRIPT, FrontendKind.NONE))
                .hasValueSatisfying(reason -> assertThat(reason).doesNotContain("app.toolchain"));
    }

    @Test
    void aCsharpFrontendResolvesTheTemplateBoundToTheChallengeType() {
        PracticalChallengeCatalog bindings = mock(PracticalChallengeCatalog.class);
        when(bindings.findType(ALGORITHMS, ProgrammingLanguage.CSHARP, FrontendKind.ANGULAR))
                .thenReturn(Optional.of(bound("org/csharp-angular")));

        assertThat(availability(JAVA_AND_CSHARP_ANGULAR, new MockEnvironment(), bindings, globalTemplate())
                .templateProblem(ALGORITHMS, ProgrammingLanguage.CSHARP, FrontendKind.ANGULAR)).isEmpty();
        verify(bindings).findType(ALGORITHMS, ProgrammingLanguage.CSHARP, FrontendKind.ANGULAR);
    }

    @Test
    void aCsharpFrontendWithoutItsOwnPinIsRefusedAndNeverReadsTheJavaOne() {
        MockEnvironment javaOnly = new MockEnvironment()
                .withProperty("app.toolchain.java.frontend.angular.base-template-repository", "org/java-angular");

        assertThat(availability(JAVA_AND_CSHARP_ANGULAR, javaOnly, null, globalTemplate())
                .templateProblem(ALGORITHMS, ProgrammingLanguage.CSHARP, FrontendKind.ANGULAR))
                .hasValueSatisfying(reason -> assertThat(reason).contains("Angular frontend base template")
                        .doesNotContain("app.toolchain"));
    }
}
