package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.Optional;

/**
 * Reports the container image the toolchain of a language runs in this deployment. A stack whose technology has no
 * configured image cannot start a single run, so it is never advertised as available: creating it would only produce
 * a challenge the desktop cannot open.
 */
@FunctionalInterface
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings("PMD.CommentSize")
public interface RuntimeImagePort {

    /**
     * The image the toolchain of the language runs.
     * @param language the backend language
     * @return the pinned image, empty when the deployment declares none
     */
    Optional<String> runtimeImage(ProgrammingLanguage language);
}
