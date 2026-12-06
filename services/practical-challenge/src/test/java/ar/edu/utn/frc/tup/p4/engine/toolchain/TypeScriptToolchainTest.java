package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The plain TypeScript toolchain: its own module and layout, off by
 * default, on the same Node and Vitest runtime as JavaScript.
 */
class TypeScriptToolchainTest {

    private static final List<ToolchainModule> MODULES = List.of(new JavaToolchainModule(),
            new JavaScriptToolchainModule(), new TypeScriptToolchainModule());

    private static ToolchainRegistry registry(MockEnvironment environment) {
        return new ToolchainRegistry(MODULES, ToolchainProperties.from(environment));
    }

    @Test
    void itIsOffUntilItsFlagIsSet() {
        ToolchainRegistry off = registry(new MockEnvironment());
        ToolchainRegistry on = registry(new MockEnvironment().withProperty("app.toolchain.typescript.enabled", "true"));

        assertFalse(off.isEnabled(ProgrammingLanguage.TYPESCRIPT));
        assertTrue(on.isEnabled(ProgrammingLanguage.TYPESCRIPT));
        assertFalse(on.isEnabled(ProgrammingLanguage.JAVASCRIPT));
    }

    @Test
    void itRunsOnTheNodeVitestRuntimeAndTakesThePlainSourceAsItsDefaultFile() {
        ToolchainDescriptor descriptor = new TypeScriptToolchainModule().descriptor();

        assertEquals("node22-vitest", descriptor.sandboxProfileId());
        assertEquals("node-22-sandbox", descriptor.sandboxImageId());
        assertEquals("src/index.ts", descriptor.defaultSolutionFile());
        assertEquals(Set.of("ts", "mts", "cts"), descriptor.extensions());
    }

    @Test
    void theSandboxProfileCanBeRenamedByProperty() {
        ToolchainRegistry registry = registry(new MockEnvironment()
                .withProperty("app.toolchain.typescript.enabled", "true")
                .withProperty("app.toolchain.typescript.sandbox-profile-id", "node24-angular"));

        assertEquals("node24-angular",
                registry.find(ProgrammingLanguage.TYPESCRIPT).orElseThrow().descriptor().sandboxProfileId());
    }

    @Test
    void javaScriptAndTypeScriptDoNotShareAModuleNorALayout() {
        ToolchainRegistry registry = registry(new MockEnvironment()
                .withProperty("app.toolchain.javascript.enabled", "true")
                .withProperty("app.toolchain.typescript.enabled", "true"));

        assertNotSame(registry.find(ProgrammingLanguage.JAVASCRIPT).orElseThrow(),
                registry.find(ProgrammingLanguage.TYPESCRIPT).orElseThrow());
        assertSame(TypeScriptProjectLayout.INSTANCE, registry.layoutOf(ProgrammingLanguage.TYPESCRIPT));
        assertSame(JavaScriptProjectLayout.INSTANCE, registry.layoutOf(ProgrammingLanguage.JAVASCRIPT));
    }

    @Test
    void theLayoutIsThePlainTypeScriptShape() {
        ProjectLayout layout = TypeScriptProjectLayout.INSTANCE;

        assertEquals("package.json", layout.projectDescriptor());
        assertEquals("README.md", layout.readme());
        assertEquals("src/index.ts", layout.mainSource());
        assertEquals("tests/hidden", layout.hiddenTestsRoot());
        assertEquals("visible", layout.visibleTestsDirectory());
        assertEquals(Set.of("ts", "mts", "cts"), layout.testSourceExtensions());
        assertEquals(List.of(".spec.ts", ".test.ts", ".spec.mts", ".test.mts", ".spec.cts", ".test.cts"),
                layout.testSourceNameEndings());
        assertFalse(layout.legacyStarterLayout());
        assertEquals(List.of("tsconfig.json"), layout.additionalRequiredFiles());
        assertTrue(layout.isTestSourceName("src/app/app.component.spec.ts"));
        assertTrue(layout.isTestSourceName("src/app/util.test.ts"));
        assertFalse(layout.isTestSourceName("src/app/app.component.ts"));
        assertTrue(layout.isSourceFile("src/app/app.component.ts"));
        assertFalse(layout.isSourceFile("src/app/app.component.html"));
    }

    @Test
    void javaAndJavaScriptKeepNoAdditionalFile() {
        assertTrue(JavaProjectLayout.INSTANCE.additionalRequiredFiles().isEmpty());
        assertTrue(JavaScriptProjectLayout.INSTANCE.additionalRequiredFiles().isEmpty());
    }
}
