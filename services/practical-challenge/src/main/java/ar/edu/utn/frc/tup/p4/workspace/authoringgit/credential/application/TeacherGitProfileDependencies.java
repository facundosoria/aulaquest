package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitBootstrapJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialGroupJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitProfileQueryDao;

/**
 * Persistence collaborators of the credential profile, grouped so the service
 * constructor stays small and the ownership of every query is obvious.
 *
 * @param authorizations credential rows
 * @param bootstraps pending bootstraps
 * @param groups private groups
 * @param challenges challenges, source of the organization and access
 * @param profileQueries database-side paged credential search
 */
@SuppressWarnings({"PMD.CommentSize"})
public record TeacherGitProfileDependencies(
        TeacherGitAuthorizationJpaRepository authorizations,
        TeacherGitBootstrapJpaRepository bootstraps,
        TeacherGitCredentialGroupJpaRepository groups,
        PracticalChallengeJpaRepository challenges,
        TeacherGitProfileQueryDao profileQueries) {
}
