package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects.Project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Detection of the component projects a template declares through its descriptors. */
class ComponentProjectsTest {

    @Test
    void detectsOneProjectPerDescriptorKindAndOrdersThemByRootThenTechnology() {
        List<Project> found = ComponentProjects.detectDescriptors(List.of(
                "web/angular.json", "web/package.json", "pom.xml", "api/App.csproj", "web/tsconfig.json"));

        assertEquals(List.of(
                new Project(".", "java", "pom.xml"),
                new Project("api", "csharp", "App.csproj"),
                new Project("web", "angular", "angular.json")), found);
    }

    @Test
    void tellsTypescriptFromJavascriptByTheTsconfig() {
        assertEquals(List.of(new Project("a", "javascript", "package.json")),
                ComponentProjects.detectDescriptors(List.of("a/package.json")));
        assertEquals(List.of(new Project("a", "typescript", "package.json")),
                ComponentProjects.detectDescriptors(List.of("a/package.json", "a/tsconfig.json")));
        assertEquals(List.of(), ComponentProjects.detectDescriptors(List.of("a/tsconfig.json")));
    }

    @Test
    void prefersASolutionOverAProjectFileAndKeepsTheFirstProjectFileOtherwise() {
        assertEquals(List.of(new Project("s", "csharp", "All.sln")),
                ComponentProjects.detectDescriptors(List.of("s/A.csproj", "s/All.sln", "s/B.csproj")));
        assertEquals(List.of(new Project("s", "csharp", "A.csproj")),
                ComponentProjects.detectDescriptors(List.of("s/A.csproj", "s/B.csproj")));
        assertEquals(List.of(new Project("s", "csharp", "All.sln")),
                ComponentProjects.detectDescriptors(List.of("s/All.sln", "s/B.csproj")));
    }

    @Test
    void ignoresDotnetTestProjectsButNotJavaOnes() {
        assertEquals(List.of(), ComponentProjects.detectDescriptors(List.of("test/App.csproj")));
        assertEquals(List.of(), ComponentProjects.detectDescriptors(List.of("src/Api.Tests/Api.csproj")));
        assertEquals(List.of(), ComponentProjects.detectDescriptors(List.of("src/Api.test/Api.csproj")));
        assertEquals(List.of(new Project("src/Contest", "csharp", "A.csproj")),
                ComponentProjects.detectDescriptors(List.of("src/Contest/A.csproj")));
        assertEquals(List.of(new Project("api.tests", "java", "pom.xml")),
                ComponentProjects.detectDescriptors(List.of("api.tests/pom.xml")));
    }

    @Test
    void skipsGeneratedAndToolFoldersAtAnyDepthIgnoringCase() {
        assertEquals(List.of(), ComponentProjects.detectDescriptors(List.of(
                "node_modules/x/package.json", "a/Target/pom.xml", "b/.git/pom.xml", "tests/pom.xml",
                "c/DIST/package.json", ".tpi/pom.xml")));
    }

    @Test
    void normalisesBackslashesAndIgnoresNullOrEmptyPaths() {
        assertEquals(List.of(new Project("api", "java", "pom.xml")),
                ComponentProjects.detectDescriptors(Arrays.asList("api\\pom.xml", null, "")));
    }

    @Test
    void foldsAModuleIntoTheProjectOfTheSameTechnologyThatContainsIt() {
        assertEquals(List.of(new Project(".", "java", "pom.xml")),
                ComponentProjects.detect(List.of("pom.xml", "api/pom.xml", "api/core/pom.xml")));
        assertEquals(List.of(new Project("api", "java", "pom.xml"), new Project("api2", "java", "pom.xml")),
                ComponentProjects.detect(List.of("api/pom.xml", "api2/pom.xml")));
        assertEquals(List.of(new Project(".", "java", "pom.xml"), new Project("web", "angular", "angular.json")),
                ComponentProjects.detect(List.of("pom.xml", "web/angular.json")));
    }

    @Test
    void keepsTwoProjectsWithTheSameRootAndTechnologyWhenFoldingExplicitLists() {
        Project first = new Project("api", "java", "pom.xml");

        assertEquals(List.of(first, first), ComponentProjects.fold(List.of(first, first)));
    }

    @Test
    void capsTheProjectsAtTheMaximum() {
        assertEquals(ComponentProjects.MAX_PROJECTS, ComponentProjects.detect(descriptors(50)).size());
        assertEquals(ComponentProjects.MAX_PROJECTS, ComponentProjects.detect(descriptors(51)).size());
        assertEquals(49, ComponentProjects.detect(descriptors(49)).size());
    }

    @Test
    void decidesWhetherADeclaredTechnologyRunsOnTheDetectedOne() {
        assertTrue(ComponentProjects.runs("java", "java"));
        assertTrue(ComponentProjects.runs("javascript", "typescript"));
        assertFalse(ComponentProjects.runs("typescript", "javascript"));
        assertFalse(ComponentProjects.runs("java", "csharp"));
        assertFalse(ComponentProjects.runs(null, "java"));
        assertFalse(ComponentProjects.runs("java", null));
        assertFalse(ComponentProjects.runs(null, null));
    }

    @Test
    void tellsWhetherARootHasFiles() {
        assertTrue(ComponentProjects.hasFiles(List.of("a.txt"), "."));
        assertFalse(ComponentProjects.hasFiles(List.of(), "."));
        assertTrue(ComponentProjects.hasFiles(List.of("api/Main.java"), "api"));
        assertFalse(ComponentProjects.hasFiles(List.of("api2/Main.java"), "api"));
        assertFalse(ComponentProjects.hasFiles(List.of("api"), "api"));
        assertFalse(ComponentProjects.hasFiles(Arrays.asList(null, "web/a"), "api"));
    }

    @Test
    void tellsWhetherAPathExistsAsAFileOrAFolderPrefix() {
        List<String> candidates = Arrays.asList(null, "api/pom.xml", "web");

        assertTrue(ComponentProjects.exists("api", candidates));
        assertTrue(ComponentProjects.exists("api/", candidates));
        assertTrue(ComponentProjects.exists("api/pom.xml", candidates));
        assertTrue(ComponentProjects.exists("web", candidates));
        assertFalse(ComponentProjects.exists("ap", candidates));
        assertFalse(ComponentProjects.exists("web/x", candidates));
    }

    @Test
    void normalisesARootToItsCanonicalForm() {
        assertEquals(".", ComponentProjects.normalize(null));
        assertEquals(".", ComponentProjects.normalize(""));
        assertEquals(".", ComponentProjects.normalize("./"));
        assertEquals(".", ComponentProjects.normalize("."));
        assertEquals("api", ComponentProjects.normalize("./api/"));
        assertEquals("api", ComponentProjects.normalize("././api"));
        assertEquals("a/b", ComponentProjects.normalize("a\\b\\"));
        assertEquals("a/b", ComponentProjects.normalize("a/b///"));
    }

    private static List<String> descriptors(int count) {
        List<String> paths = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            paths.add("p" + String.format("%02d", index) + "/pom.xml");
        }
        return paths;
    }
}
