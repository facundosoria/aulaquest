package ar.edu.utn.frc.tup.p4.workspace.application.port;

import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;
import java.util.UUID;

/** Resolves a fresh, verified identity once when opening each attempt. */
public interface StudentIdentityProvider {

    /**
     * Resolves the platform and GitHub identity for the student.
     * @param studentId platform student identifier
     * @return verified identity snapshot
     */
    StudentIdentity studentIdentityFor(String studentId);

    /**
     * Resolves identity within the organization of the attempt being opened.
     * @param studentId platform student identifier
     * @param organizationId organization owning the attempt
     * @return verified identity snapshot
     */
    default StudentIdentity studentIdentityFor(String studentId, UUID organizationId) {
        return studentIdentityFor(studentId);
    }
}
