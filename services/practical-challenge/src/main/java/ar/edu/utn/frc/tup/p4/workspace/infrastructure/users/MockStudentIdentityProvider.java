package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentIdentityUnavailableException;

/** Opt-in non-production identity fixture; never active on the prod profile. */
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class MockStudentIdentityProvider implements StudentIdentityProvider {

    /** Range of deterministic fixture record numbers. */
    private static final int MODULUS = 100_000_000;

    @Override
    public StudentIdentity studentIdentityFor(String studentId) {
        if (studentId == null || studentId.isBlank()) {
            throw new StudentIdentityUnavailableException("Cannot mock an identity without a student id");
        }
        String recordNumber = String.format("%08d", Math.floorMod(studentId.hashCode(), MODULUS));
        return StudentIdentity.of(recordNumber, "mock-" + recordNumber, "mock-" + recordNumber + "@example.invalid",
                recordNumber);
    }
}
