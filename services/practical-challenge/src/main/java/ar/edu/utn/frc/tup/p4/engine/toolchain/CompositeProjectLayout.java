package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;

/**
 * The authored tree of a Java challenge with an optional frontend project.
 * Java remains at the repository root and the frontend is prefixed with
 * {@code frontend/}; hidden tests belong only to the Java project.
 *
 * @param backend Java project layout
 * @param frontend frontend project layout
 * @param frontendPrefix repository directory containing the frontend
 */
@SuppressWarnings("PMD.CommentSize")
public record CompositeProjectLayout(ProjectLayout backend, ProjectLayout frontend, String frontendPrefix) {

    /** The repository directory used by every supported frontend. */
    public static final String FRONTEND_PREFIX = "frontend";

    /**
     * Creates the composed layout for a selected frontend kind.
     * @param backend Java layout
     * @param kind selected frontend
     * @return composed layout
     * @throws IllegalArgumentException when the kind has no frontend layout
     */
    public static CompositeProjectLayout forKind(ProjectLayout backend, FrontendKind kind) {
        ProjectLayout frontend = switch (kind) {
            case ANGULAR -> AngularProjectLayout.INSTANCE;
            case TYPESCRIPT -> FrontendTypeScriptProjectLayout.INSTANCE;
            case JAVASCRIPT -> FrontendJavaScriptProjectLayout.INSTANCE;
            case STATIC -> StaticProjectLayout.INSTANCE;
            case NONE -> throw new IllegalArgumentException("NONE has no frontend project layout");
        };
        return new CompositeProjectLayout(backend, frontend, FRONTEND_PREFIX);
    }
}
