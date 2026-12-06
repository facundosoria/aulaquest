package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorIdentityUnavailableException;

/** Fail-closed adapter used when no professor identity source is configured. */
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class UnavailableProfessorIdentityProvider implements ProfessorIdentityProvider {

    @Override
    public ProfessorIdentity professorIdentityFor(String professorId) {
        throw new ProfessorIdentityUnavailableException(
                "The professor identity is unavailable: the Users service read contract is not configured");
    }
}
