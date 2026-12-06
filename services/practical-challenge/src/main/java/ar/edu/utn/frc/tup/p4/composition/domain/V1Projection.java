package ar.edu.utn.frc.tup.p4.composition.domain;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.List;
import java.util.Optional;

/**
 * What the version 1 scalars (language, frontend kind, execution function) can say about a composition.
 * A composition is {@code compatible} only when it is exactly what version 1 produces today: the legacy
 * primary project at the repository root, plus at most one frontend in {@code frontend/} beside a Java or C# console
 * backend, whose language the projection reports. Anything else is
 * never truncated to a "main backend": it is reported unrepresentable and a version 1 consumer must refuse it.
 * @param compatible whether version 1 can represent the composition faithfully
 * @param language the language, null when not compatible
 * @param frontendKind the frontend, null when not compatible
 * @param executionFunction the function, set only for standalone JavaScript
 * @param reason why it is not compatible, null when it is
 */
@SuppressWarnings("PMD.CommentSize")
public record V1Projection(boolean compatible, ProgrammingLanguage language, FrontendKind frontendKind,
        ExecutionFunction executionFunction, String reason) {

    /** Repository directory version 1 gives to a frontend. */
    private static final String LEGACY_FRONTEND_ROOT = "frontend";

    /**
     * Projects a valid composition onto the version 1 scalars.
     * @param document a document that passed {@link CompositionValidator}
     * @return the projection, never null
     */
    public static V1Projection of(CompositionDocument document) {
        List<Component> components = document.components();
        if (components.stream().anyMatch(component -> component.stackId() != null)) {
            return refused("version 1 cannot express stack_id: the web stack of a component is not a version 1 "
                    + "scalar, so the composition is never projected onto it");
        }
        Optional<Component> primary = components.stream()
                .filter(component -> CompositionValidator.LEGACY_ROOT.equals(component.root())).findFirst();
        if (primary.isEmpty()) {
            return refused("version 1 needs one project at the repository root");
        }
        List<Component> frontends = components.stream()
                .filter(component -> !CompositionValidator.LEGACY_ROOT.equals(component.root())).toList();
        Component root = primary.get();
        if (components.stream().anyMatch(component -> !component.dependsOn().isEmpty())) {
            return refused("version 1 stacks carry no dependencies between components");
        }
        if (frontends.isEmpty()) {
            return standalone(root);
        }
        ProgrammingLanguage backend = pairedLanguageOf(root.technologyId());
        if (frontends.size() > 1 || backend == null || root.mode() != ExecutionMode.CONSOLE
                || root.function() != ExecutionFunction.BACKEND) {
            return refused("version 1 pairs one frontend only with a Java or C# project run as tests and console, "
                    + "because its stack publishes no backend port");
        }
        return frontend(frontends.get(0), backend);
    }

    /**
     * The language of a root project version 1 pairs with a frontend: Java
     * and C#, whose composite templates keep it in {@code frontend/}.
     * @param technologyId catalog technology of the root project
     * @return the language, null when version 1 has no frontend pair for it
     */
    private static ProgrammingLanguage pairedLanguageOf(String technologyId) {
        return switch (String.valueOf(technologyId)) {
            case "java" -> ProgrammingLanguage.JAVA;
            case "csharp" -> ProgrammingLanguage.CSHARP;
            default -> null;
        };
    }

    private static V1Projection standalone(Component root) {
        return switch (root.technologyId()) {
            case "java" -> root.function() == ExecutionFunction.BACKEND && root.mode() == ExecutionMode.CONSOLE
                    ? new V1Projection(true, ProgrammingLanguage.JAVA, FrontendKind.NONE, null, null)
                    : refused("version 1 runs a standalone Java project as tests and console only");
            case "csharp" -> root.mode() == ExecutionMode.CONSOLE
                    ? new V1Projection(true, ProgrammingLanguage.CSHARP, FrontendKind.NONE, null, null)
                    : refused("version 1 runs C# as a console program only");
            case "javascript" -> root.function() == ExecutionFunction.BACKEND && root.mode() != ExecutionMode.CONSOLE
                    ? refused("version 1 runs standalone JavaScript BACKEND as console and tests, not as HTTP")
                    : new V1Projection(true, ProgrammingLanguage.JAVASCRIPT, FrontendKind.NONE, root.function(), null);
            default -> refused("version 1 has no standalone " + root.technologyId() + " challenge");
        };
    }

    private static V1Projection frontend(Component component, ProgrammingLanguage backend) {
        FrontendKind kind = switch (component.technologyId()) {
            case "angular" -> FrontendKind.ANGULAR;
            case "typescript" -> FrontendKind.TYPESCRIPT;
            case "javascript" -> FrontendKind.JAVASCRIPT;
            default -> null;
        };
        if (kind == null || component.function() != ExecutionFunction.FRONTEND
                || !LEGACY_FRONTEND_ROOT.equals(component.root())) {
            return refused("version 1 expects the frontend in " + LEGACY_FRONTEND_ROOT + "/");
        }
        return new V1Projection(true, backend, kind, null, null);
    }

    private static V1Projection refused(String reason) {
        return new V1Projection(false, null, null, null, reason);
    }
}
