package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.OptionalInt;

/**
 * Reports whether the deployment can run a backend of a language as an HTTP service: its toolchain must be valid,
 * serve {@code RUN} and declare the container port the service listens on.
 */
@FunctionalInterface
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings("PMD.CommentSize")
public interface HttpServiceStackPort {

    /**
     * The container port an HTTP service of the language listens on.
     * @param language the backend language
     * @return the configured port; empty when the toolchain cannot run an HTTP service here
     */
    OptionalInt httpServicePort(ProgrammingLanguage language);
}
