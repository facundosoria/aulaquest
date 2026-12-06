package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorIdentityUnavailableException;

/** Opt-in non-production professor identity fixture; never active on prod. */
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class MockProfessorIdentityProvider implements ProfessorIdentityProvider {

    /** Explicit demo GitHub login used by local and test fixtures. */
    private static final String DEMO_GITHUB_USERNAME = "demo-professor";

    /** Explicit demo author email used by local and test fixtures. */
    private static final String DEMO_AUTHOR_EMAIL = "demo.professor@example.invalid";

    @Override
    public ProfessorIdentity professorIdentityFor(String professorId) {
        if (professorId == null || professorId.isBlank()) {
            throw new ProfessorIdentityUnavailableException("Cannot mock an identity without a professor id");
        }
        return new ProfessorIdentity(DEMO_GITHUB_USERNAME, DEMO_AUTHOR_EMAIL);
    }
}
