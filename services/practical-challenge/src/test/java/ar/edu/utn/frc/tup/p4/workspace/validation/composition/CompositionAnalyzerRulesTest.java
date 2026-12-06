package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionCapabilityService;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.CompositionProperties;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects.Project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Pure rules of the composition analysis: declared roots, project coverage and capability problems. */
class CompositionAnalyzerRulesTest {

    @Test
    void declaresTheNormalisedRootsOfItsNonNullComponents() {
        CompositionDocument document = document(component("a", "java", "./api/"), null,
                component("b", "angular", null), component("c", "java", "api"));

        assertEquals(Set.of("api", "."), CompositionAnalyzer.declaredRoots(document));
    }

    @Test
    void declaresNoRootsWithoutADocumentOrItsComponents() {
        assertEquals(Set.of(), CompositionAnalyzer.declaredRoots(null));
        assertEquals(Set.of(), CompositionAnalyzer.declaredRoots(new CompositionDocument(2, 1, null)));
    }

    @Test
    void coversAProjectWhoseRootIsDeclaredEvenWithAnotherTechnology() {
        CompositionDocument document = document(component("a", "angular", "./web/"));

        assertTrue(CompositionAnalyzer.covered(new Project("web", "java", "pom.xml"), document));
        assertFalse(CompositionAnalyzer.covered(new Project("other", "java", "pom.xml"), document));
    }

    @Test
    void coversNestedProjectsOnlyWhenTheTechnologyRunsThere() {
        CompositionDocument java = document(component("a", "java", "api"));

        assertTrue(CompositionAnalyzer.covered(new Project("api/core", "java", "pom.xml"), java));
        assertTrue(CompositionAnalyzer.covered(new Project(".", "java", "pom.xml"), java));
        assertFalse(CompositionAnalyzer.covered(new Project("api/core", "csharp", "A.csproj"), java));
        assertFalse(CompositionAnalyzer.covered(new Project("apix", "java", "pom.xml"), java));

        CompositionDocument rootJava = document(component("a", "java", "."));
        assertTrue(CompositionAnalyzer.covered(new Project("deep/er", "java", "pom.xml"), rootJava));
        assertFalse(CompositionAnalyzer.covered(new Project("deep/er", "csharp", "A.csproj"), rootJava));

        CompositionDocument nested = document(component("a", "java", "api/core"));
        assertTrue(CompositionAnalyzer.covered(new Project("api", "java", "pom.xml"), nested));
        assertFalse(CompositionAnalyzer.covered(new Project("ap", "java", "pom.xml"), nested));
    }

    @Test
    void coversAJavascriptComponentOverATypescriptProjectButNotTheOtherWay() {
        assertTrue(CompositionAnalyzer.covered(new Project("web/app", "typescript", "package.json"),
                document(component("a", "javascript", "web"))));
        assertFalse(CompositionAnalyzer.covered(new Project("web/app", "javascript", "package.json"),
                document(component("a", "typescript", "web"))));
    }

    @Test
    void coversNothingWithoutADocumentOrComponents() {
        Project project = new Project(".", "java", "pom.xml");

        assertFalse(CompositionAnalyzer.covered(project, null));
        assertFalse(CompositionAnalyzer.covered(project, new CompositionDocument(2, 1, null)));
        assertFalse(CompositionAnalyzer.covered(project, document((Component) null)));
    }

    @Test
    void reportsEachUnavailableCapabilityAndTheStackProblemsInOrder() {
        CompositionCapabilityService capabilities = mock(CompositionCapabilityService.class);
        CompositionAnalyzer analyzer = new CompositionAnalyzer(capabilities, mock(CompositionProperties.class));
        Component unavailable = full("api", "java");
        Component available = full("web", "angular");
        CompositionDocument document = document(unavailable, null, available);
        when(capabilities.unavailableReason("java", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE))
                .thenReturn(Optional.of("no runner"));
        when(capabilities.unavailableReason("angular", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE))
                .thenReturn(Optional.empty());
        CompositionDiagnostic stack = new CompositionDiagnostic("STACK", "api", "bad stack");
        when(capabilities.stackProblems(document)).thenReturn(List.of(stack));

        assertEquals(List.of(new CompositionDiagnostic(CompositionAnalyzer.CODE_CAPABILITY, "api", "no runner"),
                stack), analyzer.capabilityProblems(document));
    }

    @Test
    void skipsComponentsThatDoNotDeclareTechnologyFunctionAndMode() {
        CompositionCapabilityService capabilities = mock(CompositionCapabilityService.class);
        CompositionAnalyzer analyzer = new CompositionAnalyzer(capabilities, mock(CompositionProperties.class));
        CompositionDocument document = document(
                new Component("a", null, null, ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE, ".", null,
                        null, null, null, null),
                new Component("b", "java", null, null, ExecutionMode.HTTP_SERVICE, ".", null, null, null, null, null),
                new Component("c", "java", null, ExecutionFunction.BACKEND, null, ".", null, null, null, null, null));
        when(capabilities.stackProblems(document)).thenReturn(List.of());

        assertEquals(List.of(), analyzer.capabilityProblems(document));
        verify(capabilities, never()).unavailableReason(any(), any(), any());
    }

    @Test
    void reportsNoCapabilityProblemsForAMissingDocumentWithoutAskingTheCatalogue() {
        CompositionCapabilityService capabilities = mock(CompositionCapabilityService.class);
        CompositionAnalyzer analyzer = new CompositionAnalyzer(capabilities, mock(CompositionProperties.class));

        assertEquals(List.of(), analyzer.capabilityProblems(null));
        assertEquals(List.of(), analyzer.capabilityProblems(new CompositionDocument(2, 1, null)));
        verify(capabilities, never()).stackProblems(any());
    }

    private static CompositionDocument document(Component... components) {
        return new CompositionDocument(2, 1, Arrays.asList(components));
    }

    private static Component component(String id, String technology, String root) {
        return new Component(id, technology, null, null, null, root, null, null, null, null, null);
    }

    private static Component full(String id, String technology) {
        return new Component(id, technology, null, ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE, ".", null,
                null, null, null, null);
    }
}
