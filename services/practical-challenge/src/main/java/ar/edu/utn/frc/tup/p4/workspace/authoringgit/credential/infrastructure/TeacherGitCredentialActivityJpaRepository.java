package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Persistence of the immutable teacher Git credential history.
 */
public interface TeacherGitCredentialActivityJpaRepository
        extends JpaRepository<TeacherGitCredentialActivityEntity, java.util.UUID> {
}
