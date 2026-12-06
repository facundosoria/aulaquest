package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.TaskKind;

import java.util.List;

/**
 * The persisted {@code RUN} argv of a server component, as Desktop's version 2 stack carries it. The composition
 * stores no command (the server resolves it from the technology and the task kind), and Desktop refuses to start
 * a server component without one, so the stack projects it here from the technology and the mode. The argv is
 * never passed to a shell and never contains a value taken from the repository.
 */
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidUsingHardCodedIP", "PMD.AvoidDuplicateLiterals"})
final class ComponentRunCommand {

    /** Address every dev server and service binds, so the published loopback port reaches it. */
    private static final String ANY_ADDRESS = "0.0.0.0";

    private ComponentRunCommand() {
    }

    /**
     * Resolves the argv that starts a server component.
     * @param technologyId catalog id of the technology of the component
     * @param mode how the component runs; a {@link ExecutionMode#CONSOLE} component is not started as a server
     * @param port the container port the component serves
     * @return the argv, empty when the technology and mode have no server command
     */
    static List<String> of(String technologyId, ExecutionMode mode, int port) {
        if (technologyId == null || mode == null) {
            return List.of();
        }
        return switch (mode) {
            case CONSOLE -> List.of();
            case BROWSER_DEV_SERVER -> devServer(technologyId, port);
            case HTTP_SERVICE -> httpService(technologyId, port);
        };
    }

    /**
     * Resolves the argv of one task of a component. The composition names only the kind; the
     * command comes from the technology, as with the RUN task of a server.
     * @param technologyId catalog id of the technology of the component
     * @param kind what the task does
     * @param mode how the component runs
     * @param port the container port the component serves, used by RUN
     * @return the argv, empty when the technology and kind have no command
     */
    static List<String> of(String technologyId, TaskKind kind, ExecutionMode mode, int port) {
        if (kind == TaskKind.RUN) {
            return of(technologyId, mode, port);
        }
        if (technologyId == null) {
            return List.of();
        }
        return switch (kind) {
            case BUILD -> build(technologyId);
            case TEST -> test(technologyId);
            case RUN -> List.of();
        };
    }

    private static List<String> build(String technologyId) {
        return switch (technologyId) {
            case "java" -> List.of("mvn", "-B", "-DskipTests", "package");
            case "csharp" -> List.of("dotnet", "build");
            case "javascript", "typescript", "angular" -> List.of("npm", "run", "build");
            default -> List.of();
        };
    }

    private static List<String> test(String technologyId) {
        return switch (technologyId) {
            case "java" -> List.of("mvn", "-B", "test");
            case "csharp" -> List.of("dotnet", "test");
            case "javascript", "typescript", "angular" -> List.of("npm", "test");
            default -> List.of();
        };
    }

    private static List<String> devServer(String technologyId, int port) {
        return switch (technologyId) {
            // Every template defines "start" and none defines "dev", so "start" is the only script that exists.
            case "angular" -> List.of("npm", "start", "--", "--host", ANY_ADDRESS, "--port", Integer.toString(port));
            case "javascript", "typescript" -> List.of("npm", "start", "--", "--host", ANY_ADDRESS, "--port",
                    Integer.toString(port), "--strictPort");
            default -> List.of();
        };
    }

    private static List<String> httpService(String technologyId, int port) {
        return switch (technologyId) {
            case "java" -> List.of("mvn", "-B", "spring-boot:run");
            case "csharp" -> List.of("dotnet", "run", "--urls", "http://" + ANY_ADDRESS + ":" + port);
            case "javascript" -> List.of("npm", "start");
            default -> List.of();
        };
    }
}
