package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The text of a starter hidden test, per technology. A component is created with a
 * test the template it is scaffolded from already satisfies, so it never owes a
 * failing test to the student who just started.
 */
final class StarterTestSources {

    /** Package of the hidden tests of a Java component, as the legacy wrapper uses. */
    private static final String JAVA_PACKAGE = "ar.edu.utn.hidden";

    /** Folder of that package below the test source root of the component. */
    static final String JAVA_DIRECTORY = "src/test/java/ar/edu/utn/hidden";

    /** Folder of the Vitest files of a component, as the Node wrapper overlays them. */
    static final String JAVASCRIPT_DIRECTORY = "hidden";

    /** Suffix of the class and the file of a Java starter test. */
    private static final String JAVA_SUFFIX = "StarterTest";

    /** Suffix of the file of a Vitest starter test. */
    private static final String JAVASCRIPT_SUFFIX = "-starter.test.js";

    /** Suffix of the file of a TypeScript Vitest starter test. */
    private static final String TYPESCRIPT_SUFFIX = "-starter.test.ts";

    /** Folder of the private MSTest project, as the .NET bundle reads it. */
    static final String CSHARP_DIRECTORY = "hidden";

    /** Namespace of the hidden tests of a C# component. */
    private static final String CSHARP_NAMESPACE = "Exercise.Hidden";

    /** Suffix of the class and the file of a C# starter test. */
    private static final String CSHARP_SUFFIX = "StarterTests";

    /** Name of the private MSTest project the Sandbox builds. */
    private static final String CSHARP_PROJECT = "HiddenTests.csproj";

    /** Name of its lock file, restored in locked mode. */
    private static final String CSHARP_LOCK = "packages.lock.json";

    /** Classpath folder of the descriptors copied from the Sandbox. */
    private static final String CSHARP_RESOURCES = "/composition/starters/csharp/";

    private StarterTestSources() {
    }

    /**
     * The C# descriptors, read on the first C# starter: a build that
     * lacks them fails only that starter, never a Java or Vitest one.
     */
    private static final class CSharpDescriptors {

        /** Project and lock of a console component, by file name. */
        static final Map<String, String> CONSOLE = descriptors("console");

        /** Project and lock of an HTTP service, by file name. */
        static final Map<String, String> WEB = descriptors("web");
    }

    /**
     * The file of the Java starter, relative to the component root.
     * @param componentId the component id
     * @return the relative path of the JUnit class
     */
    static String javaFile(String componentId) {
        return JAVA_DIRECTORY + "/" + className(componentId) + JAVA_SUFFIX + ".java";
    }

    /**
     * The JUnit class of the Java starter.
     * @param componentId the component id
     * @return the source, ending in a newline
     */
    static String javaSource(String componentId) {
        return String.join("\n", "package " + JAVA_PACKAGE + ";", "",
                "import static org.junit.jupiter.api.Assertions.assertTrue;", "",
                "import org.junit.jupiter.api.Test;", "", "class " + className(componentId) + JAVA_SUFFIX + " {", "",
                "    @Test", "    void theProjectRunsItsTests() {", "        assertTrue(true);", "    }", "}", "");
    }

    /**
     * The file of the JavaScript starter, relative to the component root.
     * @param componentId the component id
     * @return the relative path of the Vitest file
     */
    static String javaScriptFile(String componentId) {
        return JAVASCRIPT_DIRECTORY + "/" + componentId + JAVASCRIPT_SUFFIX;
    }

    /**
     * The Vitest file of the JavaScript starter.
     * @param componentId the component id
     * @return the source, ending in a newline
     */
    static String javaScriptSource(String componentId) {
        return String.join("\n", "import { describe, expect, it } from 'vitest';", "",
                "describe('" + componentId + " starter contract', () => {", "",
                "  it('runs the project tests', () => {", "    expect(true).toBe(true);", "  });", "});", "");
    }

    /**
     * The file of the TypeScript starter, relative to the component root.
     * @param componentId the component id
     * @return the relative path of the Vitest file
     */
    static String typeScriptFile(String componentId) {
        return JAVASCRIPT_DIRECTORY + "/" + componentId + TYPESCRIPT_SUFFIX;
    }

    /**
     * The file of the C# starter, relative to the component root.
     * @param componentId the component id
     * @return the relative path of the MSTest class
     */
    static String cSharpFile(String componentId) {
        return CSHARP_DIRECTORY + "/" + className(componentId) + CSHARP_SUFFIX + ".cs";
    }

    /**
     * The MSTest class of the C# starter, unique per component, so a
     * suite that selects it belongs to one component folder.
     * @param componentId the component id
     * @return the source, ending in a newline
     */
    static String cSharpSource(String componentId) {
        return String.join("\n", "using Microsoft.VisualStudio.TestTools.UnitTesting;", "",
                "namespace " + CSHARP_NAMESPACE + ";", "", "[TestClass]",
                "public class " + className(componentId) + CSHARP_SUFFIX, "{", "    [TestMethod]",
                "    public void TheProjectRunsItsTests()", "    {", "        Assert.IsTrue(true);", "    }", "}", "");
    }

    /**
     * The project and lock file a C# starter builds with, relative to
     * the component root: the console pair references the student
     * project, the web pair tests a running service and does not.
     * @param web true for an HTTP service
     * @return the descriptor and its lock file
     */
    static List<WorkspaceFile> cSharpSupport(boolean web) {
        Map<String, String> pair = web ? CSharpDescriptors.WEB : CSharpDescriptors.CONSOLE;
        return pair.entrySet().stream()
                .map(entry -> new WorkspaceFile(CSHARP_DIRECTORY + "/" + entry.getKey(), entry.getValue()))
                .toList();
    }

    private static Map<String, String> descriptors(String variant) {
        Map<String, String> pair = new LinkedHashMap<>();
        pair.put(CSHARP_PROJECT, resource(CSHARP_RESOURCES + variant + "/" + CSHARP_PROJECT));
        pair.put(CSHARP_LOCK, resource(CSHARP_RESOURCES + variant + "/" + CSHARP_LOCK));
        return Collections.unmodifiableMap(pair);
    }

    private static String resource(String path) {
        try (InputStream in = StarterTestSources.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing starter resource " + path);
            }
            // A Windows checkout may turn LF into CRLF; the Sandbox
            // restores the LF bytes, so they are what is written.
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * The class name of a component id: each part between hyphens
     * capitalized. A repeated hyphen leaves an empty part, written as an
     * underscore, so {@code my--api} never takes the class of {@code my-api}.
     * @param componentId the component id
     * @return the class name
     */
    private static String className(String componentId) {
        StringBuilder name = new StringBuilder();
        for (String part : componentId.split("-")) {
            if (part.isEmpty()) {
                name.append('_');
            } else {
                name.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return name.toString();
    }
}
