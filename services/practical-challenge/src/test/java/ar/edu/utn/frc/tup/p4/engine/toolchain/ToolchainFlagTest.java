package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The per-language flag and the property overrides of the registry: Java is
 * always on, a new language is off until the deployment turns it on, and the
 * sandbox profile and image can be renamed without touching code.
 */
class ToolchainFlagTest {

    private static final List<ToolchainModule> MODULES = List.of(new JavaToolchainModule(),
            new JavaScriptToolchainModule());

    private static ToolchainRegistry registryWith(MockEnvironment environment) {
        return new ToolchainRegistry(MODULES, ToolchainProperties.from(environment));
    }

    @Test
    void aNewLanguageIsOffWhenNothingIsConfiguredAndJavaIsOn() {
        ToolchainRegistry registry = registryWith(new MockEnvironment());

        assertTrue(registry.isEnabled(ProgrammingLanguage.JAVA));
        assertFalse(registry.isEnabled(ProgrammingLanguage.JAVASCRIPT));
        assertTrue(registry.find(ProgrammingLanguage.JAVASCRIPT).isEmpty());
        assertEquals(List.of(ProgrammingLanguage.JAVA), registry.enabledLanguages());
    }

    @Test
    void theFlagTurnsALanguageOn() {
        ToolchainRegistry registry = registryWith(
                new MockEnvironment().withProperty("app.toolchain.javascript.enabled", "true"));

        assertTrue(registry.isEnabled(ProgrammingLanguage.JAVASCRIPT));
        assertEquals(List.of(ProgrammingLanguage.JAVA, ProgrammingLanguage.JAVASCRIPT), registry.enabledLanguages());
    }

    @Test
    void javaCannotBeSwitchedOffByMistake() {
        MockEnvironment off = new MockEnvironment().withProperty("app.toolchain.java.enabled", "false");

        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> registryWith(off));

        assertTrue(failure.getMessage().contains("app.toolchain.java.enabled"));
    }

    @Test
    void javaStaysOnWhenItsFlagIsTrueOrMissing() {
        assertTrue(registryWith(new MockEnvironment().withProperty("app.toolchain.java.enabled", "true"))
                .isEnabled(ProgrammingLanguage.JAVA));
        assertTrue(registryWith(new MockEnvironment()).isEnabled(ProgrammingLanguage.JAVA));
    }

    @Test
    void withoutPropertiesJavaKeepsTheValuesItHadBeforeTheyExisted() {
        ToolchainDescriptor java = registryWith(new MockEnvironment()).find(ProgrammingLanguage.JAVA)
                .orElseThrow().descriptor();

        assertEquals("java21-junit", java.sandboxProfileId());
        assertEquals("java-21-sandbox", java.sandboxImageId());
        assertEquals("Main.java", java.defaultSolutionFile());
    }

    @Test
    void thePropertiesOverrideTheSandboxProfileAndImage() {
        ToolchainRegistry registry = registryWith(new MockEnvironment()
                .withProperty("app.toolchain.javascript.enabled", "true")
                .withProperty("app.toolchain.javascript.sandbox-profile-id", "node24-vitest")
                .withProperty("app.toolchain.javascript.sandbox-image-id", "node-24-sandbox"));

        ToolchainDescriptor node = registry.find(ProgrammingLanguage.JAVASCRIPT).orElseThrow().descriptor();

        assertEquals("node24-vitest", node.sandboxProfileId());
        assertEquals("node-24-sandbox", node.sandboxImageId());
        assertEquals("src/index.js", node.defaultSolutionFile());
        assertEquals(JavaScriptProjectLayout.INSTANCE.mainSource(), node.defaultSolutionFile());
    }

    @Test
    void aBlankOverrideKeepsTheDeclaredValue() {
        ToolchainRegistry registry = registryWith(new MockEnvironment()
                .withProperty("app.toolchain.java.sandbox-profile-id", "  "));

        assertEquals("java21-junit",
                registry.find(ProgrammingLanguage.JAVA).orElseThrow().descriptor().sandboxProfileId());
    }

    @Test
    void anOverrideOfOneLanguageDoesNotLeakToAnother() {
        ToolchainRegistry registry = registryWith(new MockEnvironment()
                .withProperty("app.toolchain.javascript.enabled", "true")
                .withProperty("app.toolchain.javascript.sandbox-profile-id", "node24-vitest"));

        assertEquals("java21-junit",
                registry.find(ProgrammingLanguage.JAVA).orElseThrow().descriptor().sandboxProfileId());
    }

    @Test
    void theLanguageKeyIsCaseInsensitive() {
        ToolchainRegistry registry = registryWith(
                new MockEnvironment().withProperty("app.toolchain.JAVASCRIPT.enabled", "true"));

        assertTrue(registry.isEnabled(ProgrammingLanguage.JAVASCRIPT));
    }

    @Test
    void requireNamesTheLanguageAndTheOnesThatAreServed() {
        ToolchainRegistry registry = registryWith(new MockEnvironment());

        UnsupportedLanguageException failure = assertThrows(UnsupportedLanguageException.class,
                () -> registry.require(ProgrammingLanguage.JAVASCRIPT));

        assertEquals("JAVASCRIPT", failure.getLanguage());
        assertEquals(List.of("JAVA"), failure.getEnabledLanguages());
        registry.require(ProgrammingLanguage.JAVA);
    }

    @Test
    void requireRejectsANullLanguage() {
        ToolchainRegistry registry = registryWith(new MockEnvironment());

        assertThrows(UnsupportedLanguageException.class, () -> registry.require(null));
    }

    @Test
    void disabledLanguageLayoutRemainsReadableButExecutionIsRejected() {
        ToolchainRegistry registry = registryWith(new MockEnvironment());

        assertSame(JavaScriptProjectLayout.INSTANCE, registry.layoutOf(ProgrammingLanguage.JAVASCRIPT));
        assertFalse(registry.isEnabled(ProgrammingLanguage.JAVASCRIPT));
        assertThrows(UnsupportedLanguageException.class, () -> registry.require(ProgrammingLanguage.JAVASCRIPT));
        assertSame(JavaProjectLayout.INSTANCE, registry.layoutOf(ProgrammingLanguage.JAVA));
    }

    @Test
    void aDuplicatedClaimIsRejectedEvenIfTheLanguageIsOff() {
        List<ToolchainModule> twice = List.of(new JavaScriptToolchainModule(), new JavaScriptToolchainModule(),
                new JavaToolchainModule());

        assertThrows(IllegalArgumentException.class,
                () -> new ToolchainRegistry(twice, ToolchainProperties.none()));
    }

    @Test
    void theRegistryBuiltWithoutPropertiesEnablesEveryModule() {
        ToolchainRegistry registry = new ToolchainRegistry(MODULES);

        assertTrue(registry.isEnabled(ProgrammingLanguage.JAVASCRIPT));
    }
}
