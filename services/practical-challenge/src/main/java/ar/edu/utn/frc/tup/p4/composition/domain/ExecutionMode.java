package ar.edu.utn.frc.tup.p4.composition.domain;

import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

/**
 * How a component runs. It is a dimension distinct from the logical function: a BACKEND may be an HTTP
 * service or a console program, a FRONTEND is served by a browser development server.
 */
@SuppressWarnings("PMD.CommentSize")
public enum ExecutionMode {

    /** A long-running process that answers HTTP. */
    HTTP_SERVICE,

    /** A program that runs, prints and ends. */
    CONSOLE,

    /** A development server a browser loads. */
    BROWSER_DEV_SERVER;

    /**
     * Tells whether a function may run in this mode.
     * @param function the logical function of the component
     * @return true for BACKEND with HTTP_SERVICE or CONSOLE and for FRONTEND with BROWSER_DEV_SERVER
     */
    public boolean serves(ExecutionFunction function) {
        return function == ExecutionFunction.FRONTEND ? this == BROWSER_DEV_SERVER : this != BROWSER_DEV_SERVER;
    }
}
