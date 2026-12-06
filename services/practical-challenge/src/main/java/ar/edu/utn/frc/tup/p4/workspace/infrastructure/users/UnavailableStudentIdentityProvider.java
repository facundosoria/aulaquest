package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentIdentityUnavailableException;

/** Fail-closed adapter until Users exposes the GitHub identity read contract. */
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class UnavailableStudentIdentityProvider implements StudentIdentityProvider {

    @Override
    public StudentIdentity studentIdentityFor(String studentId) {
        throw new StudentIdentityUnavailableException(
                "The student identity (legajo and GitHub account) is unavailable: the Users service read contract is pending");
    }
}
