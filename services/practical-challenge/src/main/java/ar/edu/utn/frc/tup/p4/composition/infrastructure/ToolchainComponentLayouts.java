package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentLayouts;
import ar.edu.utn.frc.tup.p4.engine.toolchain.AngularProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.FrontendJavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.FrontendTypeScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Required files of a component, read from the project layouts the toolchains declare, so a template that the
 * platform could not run is refused instead of being proposed. Only public files count: hidden tests and the
 * grading file belong to the private branch and are never scaffolded.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class ToolchainComponentLayouts implements ComponentLayouts {

    /** Folder of the private tests branch. */
    private static final String TESTS_PREFIX = "tests/";

    /** Grading file name. */
    private static final String GRADING_FILE = "grading.yml";

    @Override
    public List<String> requiredFiles(String technologyId, ExecutionFunction function) {
        ProjectLayout layout = layoutOf(technologyId, function);
        if (layout == null) {
            return List.of("<no layout is declared for " + technologyId + ">");
        }
        List<String> required = new ArrayList<>();
        required.add(layout.projectDescriptor());
        required.add(layout.mainSource());
        required.addAll(layout.additionalRequiredFiles());
        return required.stream().filter(path -> path != null && !path.isBlank() && !path.startsWith(TESTS_PREFIX)
                && !GRADING_FILE.equals(path)).distinct().toList();
    }

    /**
     * A stack template is the framework project itself, so the only file its layout requires is the descriptor that
     * identifies it to its build tool: {@code pom.xml} for a Java stack, {@code src/Exercise/Exercise.csproj} for a
     * C# stack. The main source, the visible test scaffold and the lock files of the exercise shape belong to the
     * student's starting project, never to a service built from a stack template.
     */
    @Override
    public List<String> stackRequiredFiles(String technologyId, ExecutionFunction function) {
        ProjectLayout layout = layoutOf(technologyId, function);
        return layout == null || layout.projectDescriptor() == null ? List.of()
                : List.of(layout.projectDescriptor());
    }

    private static ProjectLayout layoutOf(String technologyId, ExecutionFunction function) {
        if (function == null) {
            return null;
        }
        return switch (technologyId == null ? "" : technologyId) {
            case "java" -> function == ExecutionFunction.BACKEND ? JavaProjectLayout.INSTANCE : null;
            case "javascript" -> function == ExecutionFunction.BACKEND
                    ? JavaScriptProjectLayout.INSTANCE : FrontendJavaScriptProjectLayout.INSTANCE;
            case "typescript" -> function == ExecutionFunction.FRONTEND
                    ? FrontendTypeScriptProjectLayout.INSTANCE : null;
            case "angular" -> function == ExecutionFunction.FRONTEND ? AngularProjectLayout.INSTANCE : null;
            case "csharp" -> function == ExecutionFunction.BACKEND ? CSharpProjectLayout.INSTANCE : null;
            default -> null;
        };
    }
}
