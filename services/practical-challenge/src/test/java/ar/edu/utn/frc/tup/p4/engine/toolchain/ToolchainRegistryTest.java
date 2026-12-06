package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests of the toolchain seam: a language resolves from the registered
 * modules, an ambiguous registration is refused, and each language declares
 * the values and the project slots the engine had hardcoded before the seam.
 */
@SuppressWarnings("PMD.CommentSize")
class ToolchainRegistryTest {

    /**
     * Binding used by the synthetic modules of these tests.
     */
    private static final ToolchainDescriptor SYNTHETIC_BINDING =
            new ToolchainDescriptor(Set.of("x"), "Main.x", "profile-x", "image-x");

    @Test
    void resolvesTheBindingOfARegisteredLanguage() {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule()));

        ToolchainDescriptor descriptor = registry.find(ProgrammingLanguage.JAVA)
                .orElseThrow().descriptor();

        assertEquals("Main.java", descriptor.defaultSolutionFile());
    }

    @Test
    void returnsTheSameToolchainInstanceOnEveryLookup() {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule()));

        assertSame(registry.find(ProgrammingLanguage.JAVA).orElseThrow(),
                registry.find(ProgrammingLanguage.JAVA).orElseThrow());
    }

    @Test
    void refusesTwoModulesClaimingTheSameLanguage() {
        List<ToolchainModule> both = List.of(moduleOf(ProgrammingLanguage.JAVA),
                moduleOf(ProgrammingLanguage.JAVA));

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> new ToolchainRegistry(both));

        assertTrue(failure.getMessage().contains("JAVA"));
    }

    @Test
    void refusesAModuleThatServesNoLanguage() {
        List<ToolchainModule> empty = List.<ToolchainModule>of(new StubModule(Set.of()));

        assertThrows(IllegalArgumentException.class, () -> new ToolchainRegistry(empty));
    }

    @Test
    void refusesAnEmptyRegistration() {
        assertThrows(IllegalArgumentException.class, () -> new ToolchainRegistry(List.of()));
    }

    @Test
    void refusesANullRegistration() {
        assertThrows(IllegalArgumentException.class, () -> new ToolchainRegistry(null));
    }

    @Test
    void doesNotResolveWithoutALanguage() {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule()));

        assertFalse(registry.find(null).isPresent());
    }

    @Test
    void doesNotResolveALayoutWithoutAToolchain() {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule()));

        assertThrows(IllegalStateException.class, () -> registry.layoutOf(null));
    }

    @Test
    void theJavaModuleDeclaresOnlyJavaAndItsOwnSlots() {
        ToolchainModule module = new JavaToolchainModule();

        assertEquals(Set.of(ProgrammingLanguage.JAVA), module.languages());
        assertEquals(JavaProjectLayout.INSTANCE, module.projectLayout());
    }

    @Test
    void theJavaScriptModuleDeclaresItsOwnSlotsAndBinding() {
        ToolchainModule module = new JavaScriptToolchainModule();

        assertEquals(Set.of(ProgrammingLanguage.JAVASCRIPT), module.languages());
        assertEquals(JavaScriptProjectLayout.INSTANCE, module.projectLayout());
        assertEquals("package.json", module.projectLayout().projectDescriptor());
    }

    @Test
    void twoLanguagesGetTheirOwnDescriptorAndLayout() {
        ToolchainRegistry registry = new ToolchainRegistry(
                List.of(new JavaToolchainModule(), new JavaScriptToolchainModule()));

        assertNotEquals(registry.find(ProgrammingLanguage.JAVA).orElseThrow().descriptor(),
                registry.find(ProgrammingLanguage.JAVASCRIPT).orElseThrow().descriptor());
        assertEquals("pom.xml", registry.layoutOf(ProgrammingLanguage.JAVA).projectDescriptor());
        assertEquals("package.json", registry.layoutOf(ProgrammingLanguage.JAVASCRIPT).projectDescriptor());
    }

    @Test
    void theJavaBindingStillDeclaresTheValuesTheEngineHadHardcoded() {
        ToolchainDescriptor descriptor = new JavaToolchainModule().descriptor();

        assertEquals(Set.of("java"), descriptor.extensions());
        assertEquals("Main.java", descriptor.defaultSolutionFile());
        assertEquals("java21-junit", descriptor.sandboxProfileId());
        assertEquals("java-21-sandbox", descriptor.sandboxImageId());
    }

    private static ToolchainModule moduleOf(ProgrammingLanguage language) {
        return new StubModule(Set.of(language));
    }

    /**
     * Module that serves a fixed set of languages.
     * @param served the languages it claims
     */
    @SuppressWarnings("PMD.CommentSize")
    private record StubModule(Set<ProgrammingLanguage> served) implements ToolchainModule {

        @Override
        public Set<ProgrammingLanguage> languages() {
            return served;
        }

        @Override
        public ToolchainDescriptor descriptor() {
            return SYNTHETIC_BINDING;
        }

        @Override
        public ProjectLayout projectLayout() {
            return JavaProjectLayout.INSTANCE;
        }
    }
}
