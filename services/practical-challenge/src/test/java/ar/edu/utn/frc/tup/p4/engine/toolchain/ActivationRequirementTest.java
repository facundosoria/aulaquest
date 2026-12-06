package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What a module declares a language needs from the deployment, and what the registry does about it. */
class ActivationRequirementTest {

    private static ToolchainRegistry registry(ToolchainModule module, MockEnvironment environment) {
        return new ToolchainRegistry(List.of(new JavaToolchainModule(), module),
                ToolchainProperties.from(environment));
    }

    @Test
    void onlyCSharpDeclaresRequirementsAndItDeclaresAllOfThem() {
        assertThat(new CSharpToolchainModule().activationRequirements(ProgrammingLanguage.CSHARP))
                .isEqualTo(EnumSet.allOf(ActivationRequirement.class));
        assertThat(new JavaToolchainModule().activationRequirements(ProgrammingLanguage.JAVA)).isEmpty();
        assertThat(new JavaScriptToolchainModule().activationRequirements(ProgrammingLanguage.JAVASCRIPT)).isEmpty();
        assertThat(new TypeScriptToolchainModule().activationRequirements(ProgrammingLanguage.TYPESCRIPT)).isEmpty();
    }

    @Test
    void csharpProfileRequirementIsCheckedAtUseInsteadOfStartup() {
        MockEnvironment environment = new MockEnvironment().withProperty("app.toolchain.csharp.enabled", "true");

        assertThat(registry(new CSharpToolchainModule(), environment).isEnabled(ProgrammingLanguage.CSHARP))
                .isTrue();
    }

    @Test
    void csharpTemplateRequirementIsCheckedAtUseInsteadOfStartup() {
        MockEnvironment environment = new MockEnvironment().withProperty("app.toolchain.csharp.enabled", "true")
                .withProperty("app.toolchain.csharp.sandbox-profile-id", "test-only-dotnet")
                .withProperty("app.toolchain.csharp.base-template-repository", "org/test-only-csharp")
                .withProperty("app.toolchain.csharp.base-template-commit-sha", "not-a-sha");

        assertThat(registry(new CSharpToolchainModule(), environment).isEnabled(ProgrammingLanguage.CSHARP))
                .isTrue();
    }

    @Test
    void theRequirementsComeFromTheModuleNotFromTheLanguageName() {
        ToolchainModule strict = new ToolchainModule() {
            private final ToolchainModule typescript = new TypeScriptToolchainModule();

            @Override
            public Set<ProgrammingLanguage> languages() {
                return typescript.languages();
            }

            @Override
            public ToolchainDescriptor descriptor() {
                return typescript.descriptor();
            }

            @Override
            public ProjectLayout projectLayout() {
                return typescript.projectLayout();
            }

            @Override
            public Set<ActivationRequirement> activationRequirements(ProgrammingLanguage language) {
                return Set.of(ActivationRequirement.PINNED_BASE_TEMPLATE);
            }
        };
        MockEnvironment off = new MockEnvironment();
        MockEnvironment on = new MockEnvironment().withProperty("app.toolchain.typescript.enabled", "true");

        assertThat(registry(strict, off).isEnabled(ProgrammingLanguage.TYPESCRIPT)).isFalse();
        assertThatThrownBy(() -> registry(strict, on)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Enabled TYPESCRIPT requires a published base-template-repository");
        assertThat(registry(new TypeScriptToolchainModule(), on).isEnabled(ProgrammingLanguage.TYPESCRIPT)).isTrue();
    }
}
