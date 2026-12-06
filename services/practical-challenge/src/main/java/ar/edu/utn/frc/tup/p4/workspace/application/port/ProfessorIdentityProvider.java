package ar.edu.utn.frc.tup.p4.workspace.application.port;

import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import java.util.UUID;

/** Resolves a fresh professor Git authoring identity from Users. */
public interface ProfessorIdentityProvider {

    /**
     * Resolves the verified Git author identity of a professor.
     * @param professorId platform professor identifier
     * @return verified identity snapshot
     */
    ProfessorIdentity professorIdentityFor(String professorId);

    /**
     * Resolves identity within the organization of the challenge being authored.
     * @param professorId platform professor identifier
     * @param organizationId organization owning the challenge
     * @return verified identity snapshot
     */
    default ProfessorIdentity professorIdentityFor(String professorId, UUID organizationId) {
        return professorIdentityFor(professorId);
    }
}
