package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchProfileResolver;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SpringContractStacks;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractService.Subject;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Mode;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Verdict;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractSamples.CSHARP_COMPOSITION;
import static ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractSamples.CSHARP_EVALUATION;
import static ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractSamples.CSHARP_GRADING_BEFORE_FIX;
import static ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractSamples.SPRING_COMPOSITION;
import static ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractSamples.SPRING_GRADING;
import static org.assertj.core.api.Assertions.assertThat;

/** The service resolves the dispatch profile and parses the composition files before running the contract. */
class GradingContractServiceTest {

    private final GradingContractService service = service(GradingContractMode.ON);

    // C# is graded with the profile the deployment agreed with the Sandbox, as on the server.
    private static ToolchainProperties deployment() {
        ToolchainProperties.Settings csharp = new ToolchainProperties.Settings();
        csharp.setEnabled(true);
        csharp.setSandboxProfileId("dotnet10-mstest");
        return ToolchainProperties.of(Map.of("csharp", csharp));
    }

    private static GradingContractService service(GradingContractMode mode) {
        return service(mode, true);
    }

    private static GradingContractService service(GradingContractMode mode, boolean dispatchComponentStacks) {
        GradingContractProperties settings = new GradingContractProperties();
        settings.setMode(mode);
        return new GradingContractService(new DispatchProfileResolver(
                new ToolchainRegistry(List.of(new JavaToolchainModule(), new CSharpToolchainModule()), deployment()),
                SpringContractStacks.dispatch(dispatchComponentStacks)), settings);
    }

    @Test
    void theRealCsharpCompositionGetsItsBlockDerivedOnSave() {
        Verdict verdict = service.evaluate(new Subject(ProgrammingLanguage.CSHARP, "aspnet-core-efcore-sqlite",
                CSHARP_GRADING_BEFORE_FIX, CSHARP_GRADING_BEFORE_FIX, CSHARP_EVALUATION, CSHARP_COMPOSITION),
                Mode.NORMALIZE);

        assertThat(verdict.problems()).isEmpty();
        assertThat(GradingDescriptor.read(verdict.rewrite().orElseThrow()).descriptor().orElseThrow()
                .suiteToComponent()).isEqualTo(Map.of("students", "api"));
    }

    @Test
    void theRealSpringDescriptorIsRefusedOnAJavaConsoleChallenge() {
        Verdict verdict = service.evaluate(new Subject(ProgrammingLanguage.JAVA, null, SPRING_GRADING,
                SPRING_GRADING, null, null), Mode.VERIFY);

        assertThat(verdict.problems()).extracting(GradingContractProblem::code)
                .containsExactly(GradingContractProblem.PROFILE_MISMATCH);
        assertThat(verdict.problems().get(0).message()).contains("java21-junit", "el lenguaje Java");
    }

    @Test
    void theRealSpringDescriptorIsAcceptedOnASpringStackChallengeWhoseCompositionCarriesTheStack() {
        Verdict verdict = service.evaluate(new Subject(ProgrammingLanguage.JAVA, SpringContractStacks.SPRING_STACK,
                SPRING_GRADING, SPRING_GRADING, null, SPRING_COMPOSITION), Mode.VERIFY);

        assertThat(verdict.satisfied()).isTrue();
    }

    @Test
    void theRealSpringStackChallengeWithoutCompositionIsRefusedBecauseItWouldNeverRun() {
        Verdict verdict = service.evaluate(new Subject(ProgrammingLanguage.JAVA, SpringContractStacks.SPRING_STACK,
                SPRING_GRADING, SPRING_GRADING, null, null), Mode.VERIFY);

        assertThat(verdict.problems()).extracting(GradingContractProblem::code)
                .containsExactly(GradingContractProblem.WEB_STACK_NOT_COMPOSED);
        assertThat(verdict.problems().get(0).message()).contains("el stack spring-boot", ".tpi/composition.json");
    }

    @Test
    void theRealSpringStackChallengeIsRefusedWhenTheDeploymentDoesNotDispatchStacks() {
        Verdict verdict = service(GradingContractMode.ON, false).evaluate(new Subject(ProgrammingLanguage.JAVA,
                SpringContractStacks.SPRING_STACK, SPRING_GRADING, SPRING_GRADING, null, SPRING_COMPOSITION),
                Mode.VERIFY);

        assertThat(verdict.problems()).extracting(GradingContractProblem::code)
                .containsExactly(GradingContractProblem.WEB_STACK_NOT_DISPATCHED);
        assertThat(verdict.problems().get(0).message()).contains("app.fullstack.dispatch-component-stacks");
    }

    @Test
    void itStartsInShadowWithoutEnforcingAnything() {
        GradingContractProperties settings = new GradingContractProperties();
        GradingContractService defaults = new GradingContractService(new DispatchProfileResolver(
                new ToolchainRegistry(List.of(new JavaToolchainModule(), new CSharpToolchainModule()), deployment()),
                SpringContractStacks.dispatch(true)), settings);

        assertThat(settings.getMode()).isEqualTo(GradingContractMode.SHADOW);
        assertThat(defaults.contractMode()).isEqualTo(GradingContractMode.SHADOW);
        assertThat(defaults.enforces()).isFalse();
    }

    @Test
    void anUnreadableEvaluationIsReportedInsteadOfIgnored() {
        Verdict verdict = service.evaluate(new Subject(ProgrammingLanguage.CSHARP, null, CSHARP_GRADING_BEFORE_FIX,
                null, "{not json", null), Mode.NORMALIZE);

        assertThat(verdict.problems()).extracting(GradingContractProblem::code)
                .containsExactly(GradingContractProblem.COMPOSITION_UNREADABLE);
        assertThat(verdict.missingPieces()).singleElement().asString()
                .startsWith("tests/composition-evaluation.json: ");
        assertThat(verdict.rewrite()).isEmpty();
    }

    @Test
    void aChallengeWithoutADescriptorIsNotBlockedByAnUnreadableEvaluation() {
        Verdict verdict = service.evaluate(new Subject(ProgrammingLanguage.CSHARP, null, null, null, "{not json",
                "{not json"), Mode.NORMALIZE);

        assertThat(verdict.satisfied()).isTrue();
        assertThat(verdict.rewrite()).isEmpty();
    }

    @Test
    void shadowReportsTheProblemsWithoutRewritingAnything() {
        Verdict derivable = service(GradingContractMode.SHADOW).evaluate(new Subject(ProgrammingLanguage.CSHARP,
                "aspnet-core-efcore-sqlite", CSHARP_GRADING_BEFORE_FIX, CSHARP_GRADING_BEFORE_FIX, CSHARP_EVALUATION,
                CSHARP_COMPOSITION), Mode.NORMALIZE);
        Verdict mismatch = service(GradingContractMode.SHADOW).evaluate(new Subject(ProgrammingLanguage.JAVA, null,
                SPRING_GRADING, SPRING_GRADING, null, null), Mode.NORMALIZE);

        assertThat(derivable.problems()).extracting(GradingContractProblem::code)
                .containsExactly(GradingContractProblem.MAPPING_MISSING);
        assertThat(derivable.rewrite()).isEmpty();
        assertThat(mismatch.problems()).extracting(GradingContractProblem::code)
                .containsExactly(GradingContractProblem.PROFILE_MISMATCH);
        assertThat(mismatch.rewrite()).isEmpty();
        assertThat(service(GradingContractMode.SHADOW).enforces()).isFalse();
    }

    @Test
    void offEvaluatesNothing() {
        Verdict verdict = service(GradingContractMode.OFF).evaluate(new Subject(ProgrammingLanguage.JAVA, null,
                SPRING_GRADING, SPRING_GRADING, null, null), Mode.NORMALIZE);

        assertThat(verdict.satisfied()).isTrue();
        assertThat(verdict.rewrite()).isEmpty();
        assertThat(service(GradingContractMode.OFF).enforces()).isFalse();
        assertThat(service(GradingContractMode.ON).enforces()).isTrue();
    }

    @Test
    void anSqlChallengeIsNotHeldToADispatchProfile() {
        assertThat(service.evaluate(new Subject(ProgrammingLanguage.SQL, null, SPRING_GRADING, null, null, null),
                Mode.VERIFY).satisfied()).isTrue();
    }

    @Test
    void findsAFileByItsExactPath() {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("tests/other.yml", "x"),
                new WorkspaceFile("tests/grading.yml", "y"));

        assertThat(GradingContractService.contentOf(files, "tests/grading.yml")).isEqualTo("y");
        assertThat(GradingContractService.contentOf(files, "grading.yml")).isNull();
        assertThat(GradingContractService.contentOf(null, "grading.yml")).isNull();
    }

    @Test
    void dispatchProfileIsTheLanguageProfileWithoutAServiceStack() {
        assertThat(service.dispatchProfile(ProgrammingLanguage.JAVA, null, null))
                .contains("java21-junit");
    }

    @Test
    void dispatchProfileIsTheServiceStackProfileOfTheChallengeLanguage() {
        assertThat(service.dispatchProfile(ProgrammingLanguage.JAVA, null, SPRING_COMPOSITION))
                .contains("java21-spring");
    }

    @Test
    void dispatchProfileFallsBackToLanguageProfileWhenComponentStacksDispatchIsDisabled() {
        GradingContractService noStackDispatch = service(GradingContractMode.ON, false);
        assertThat(noStackDispatch.dispatchProfile(ProgrammingLanguage.JAVA, null, SPRING_COMPOSITION))
                .contains("java21-junit");
    }

    @Test
    void dispatchProfileIgnoresAServiceOfAnotherLanguage() {
        assertThat(service.dispatchProfile(ProgrammingLanguage.CSHARP, null, SPRING_COMPOSITION))
                .contains("dotnet10-mstest");
    }

    @Test
    void dispatchProfileIsAnsweredWhateverTheContractMode() {
        GradingContractService off = service(GradingContractMode.OFF);
        GradingContractService shadow = service(GradingContractMode.SHADOW);

        assertThat(off.dispatchProfile(ProgrammingLanguage.JAVA, null, SPRING_COMPOSITION))
                .contains("java21-spring");
        assertThat(shadow.dispatchProfile(ProgrammingLanguage.JAVA, null, SPRING_COMPOSITION))
                .contains("java21-spring");
    }

    @Test
    void dispatchProfileIsEmptyForAnUnreadableComposition() {
        assertThat(service.dispatchProfile(ProgrammingLanguage.JAVA, null, "{ unreadable json"))
                .isEmpty();
        assertThat(service.dispatchProfile(ProgrammingLanguage.JAVA, null, ""))
                .isEmpty();
        assertThat(service.dispatchProfile(ProgrammingLanguage.JAVA, null, "   "))
                .isEmpty();
        assertThat(service.dispatchProfile(null, null, SPRING_COMPOSITION))
                .isEmpty();
        assertThat(service.dispatchProfile(ProgrammingLanguage.SQL, null, SPRING_COMPOSITION))
                .isEmpty();
    }
}
