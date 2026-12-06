package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Part;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Stack;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The parts a template holds for a stack, and what each of them still lacks. */
final class InitialParts {

    /** Repository root of the primary project. */
    private static final String ROOT = ".";

    /** Folder of the frontend of a challenge. */
    private static final String FRONTEND_ROOT = "frontend";

    private InitialParts() {
    }

    /**
     * A copy of a list without the item at an index.
     * @param <T> element type
     * @param items the list
     * @param index position to leave out
     * @return the copy
     */
    static <T> List<T> without(List<T> items, int index) {
        List<T> copy = new ArrayList<>(items);
        copy.remove(index);
        return copy;
    }

    /**
     * A copy of a list without an item.
     * @param <T> element type
     * @param items the list
     * @param item element to leave out
     * @return the copy
     */
    static <T> List<T> without(List<T> items, T item) {
        List<T> copy = new ArrayList<>(items);
        copy.remove(item);
        return copy;
    }

    /**
     * Finds the one BACKEND part a web stack describes: a challenge with a
     * frontend has one backend and one frontend, so the stack goes on it.
     * @param parts the parts the template holds
     * @return the backend part, or null when there is none or more than one
     */
    static Part backendToStack(List<Part> parts) {
        Part backend = null;
        for (Part part : parts) {
            if (part.function() != ExecutionFunction.BACKEND) {
                continue;
            }
            if (backend != null) {
                return null;
            }
            backend = part;
        }
        return backend;
    }

    /**
     * Rewrites the parts so the named backend carries the stack, as an HTTP
     * service in the folder its template is scaffolded to; the rest is kept.
     * @param parts the parts of the challenge
     * @param backendId the id of the part that carries the stack
     * @return the rewritten parts
     */
    static List<Part> withStack(List<Part> parts, String backendId) {
        List<Part> rewritten = new ArrayList<>(parts.size());
        for (Part part : parts) {
            rewritten.add(part.id().equals(backendId)
                    ? new Part(part.id(), part.technologyId(), part.function(), ExecutionMode.HTTP_SERVICE,
                            ComponentStackPolicy.rootOf(part.id()))
                    : part);
        }
        return rewritten;
    }

    static List<Part> partsOf(Stack stack) {
        ProgrammingLanguage language = stack.language();
        FrontendKind kind = stack.frontendKind() == null ? FrontendKind.NONE : stack.frontendKind();
        if (kind != FrontendKind.NONE) {
            if (language != ProgrammingLanguage.JAVA && language != ProgrammingLanguage.CSHARP) {
                return List.of();
            }
            return List.of(new Part("api", language.name().toLowerCase(Locale.ROOT), ExecutionFunction.BACKEND,
                            ExecutionMode.CONSOLE, ROOT),
                    new Part("web", kind.name().toLowerCase(Locale.ROOT), ExecutionFunction.FRONTEND,
                            ExecutionMode.BROWSER_DEV_SERVER, FRONTEND_ROOT));
        }
        return switch (language) {
            case JAVA, CSHARP -> List.of(new Part("api", language.name().toLowerCase(Locale.ROOT),
                    ExecutionFunction.BACKEND, ExecutionMode.CONSOLE, ROOT));
            case JAVASCRIPT -> stack.executionFunction() == ExecutionFunction.FRONTEND
                    ? List.of(new Part("web", "javascript", ExecutionFunction.FRONTEND,
                            ExecutionMode.BROWSER_DEV_SERVER, ROOT))
                    : List.of(new Part("api", "javascript", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE, ROOT));
            default -> List.of();
        };
    }

    static List<String> missing(Part part, ComponentLayouts layouts, Set<String> draftPaths) {
        String prefix = ROOT.equals(part.root()) ? "" : part.root() + "/";
        return layouts.requiredFiles(part.technologyId(), part.function()).stream()
                .map(path -> prefix + path).filter(path -> !draftPaths.contains(path)).toList();
    }
}
