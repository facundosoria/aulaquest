package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchProfileResolver.Basis;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchProfileResolver.ExpectedProfile;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchProfileResolver.StackState;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** The profile a dispatch asks for, resolved from the content being authored with the dispatcher's own rule. */
class DispatchProfileResolverTest {

    private static final ToolchainRegistry TOOLCHAINS = new ToolchainRegistry(
            List.of(new JavaToolchainModule(), new CSharpToolchainModule()));

    @Test
    void aConsoleChallengeAsksForTheProfileOfItsLanguage() {
        ExpectedProfile expected = resolver(true).expectedProfile(ProgrammingLanguage.JAVA, null, null);

        assertThat(expected).isEqualTo(
                new ExpectedProfile(Optional.of("java21-junit"), Basis.LANGUAGE, StackState.CARRIED));
    }

    @Test
    void aWebStackChallengeAsksForItsStackProfile() {
        assertThat(resolver(true).expectedProfile(ProgrammingLanguage.JAVA, SpringContractStacks.SPRING_STACK,
                springComposition())).isEqualTo(
                new ExpectedProfile(Optional.of("java21-spring"), Basis.WEB_STACK, StackState.CARRIED));
    }

    @Test
    void aWebStackChallengeWithoutComponentStacksIsNeverDispatched() {
        assertThat(resolver(false).expectedProfile(ProgrammingLanguage.JAVA, SpringContractStacks.SPRING_STACK,
                springComposition())).isEqualTo(
                new ExpectedProfile(Optional.empty(), Basis.WEB_STACK, StackState.DISPATCH_DISABLED));
    }

    @Test
    void aWebStackChallengeWithoutAComponentCarryingTheStackIsNotDispatchable() {
        assertThat(resolver(true).expectedProfile(ProgrammingLanguage.JAVA, SpringContractStacks.SPRING_STACK, null))
                .isEqualTo(new ExpectedProfile(Optional.of("java21-spring"), Basis.WEB_STACK, StackState.NOT_COMPOSED));
        assertThat(resolver(true).expectedProfile(ProgrammingLanguage.JAVA,
                " " + SpringContractStacks.SPRING_STACK, new CompositionDocument(2, 1, List.of())).stackState())
                .isEqualTo(StackState.NOT_COMPOSED);
    }

    @Test
    void aConsoleStackIsGradedAsItsLanguage() {
        assertThat(resolver(true).expectedProfile(ProgrammingLanguage.JAVA, SpringContractStacks.CONSOLE_STACK, null)
                .profileId()).contains("java21-junit");
    }

    @Test
    void aCompositionWhoseServiceStackTravelsAsksForThatStackProfile() {
        CompositionDocument composition = springComposition();

        assertThat(resolver(true).expectedProfile(ProgrammingLanguage.JAVA, null, composition))
                .isEqualTo(new ExpectedProfile(Optional.of("java21-spring"), Basis.COMPOSITION, StackState.CARRIED));
        assertThat(resolver(false).expectedProfile(ProgrammingLanguage.JAVA, null, composition).basis())
                .isEqualTo(Basis.LANGUAGE);
    }

    @Test
    void aSpringServiceNeverDecidesThePrimaryProfileOfAChallengeInAnotherLanguage() {
        ExpectedProfile expected = resolver(true).expectedProfile(ProgrammingLanguage.CSHARP, null, springComposition());

        assertThat(expected).isEqualTo(
                new ExpectedProfile(Optional.of("dotnet10-mstest-proposed"), Basis.LANGUAGE, StackState.CARRIED));
    }

    @Test
    void theProfileOfEachSelectedComponentIsItsStackProfileOrThePrimaryOne() {
        assertThat(resolver(true).componentProfiles(springComposition(), List.of("api"), Optional.of("dotnet10-mstest"), null))
                .extracting(ComponentProfileResolver.ComponentProfile::profile).containsExactly("java21-spring");
    }

    @Test
    void aLanguageWithoutEnabledToolchainResolvesNoProfile() {
        assertThat(resolver(true).expectedProfile(ProgrammingLanguage.TYPESCRIPT, null, null).profileId()).isEmpty();
        assertThat(resolver(true).expectedProfile(null, null, null).profileId()).isEmpty();
    }

    private static CompositionDocument springComposition() {
        return new CompositionDocument(2, 1, List.of(new Component("api", "java", null, null, null, ".", null, null,
                null, SpringContractStacks.SPRING_STACK, null)));
    }

    private static DispatchProfileResolver resolver(boolean dispatchComponentStacks) {
        return new DispatchProfileResolver(TOOLCHAINS, SpringContractStacks.dispatch(dispatchComponentStacks));
    }
}
