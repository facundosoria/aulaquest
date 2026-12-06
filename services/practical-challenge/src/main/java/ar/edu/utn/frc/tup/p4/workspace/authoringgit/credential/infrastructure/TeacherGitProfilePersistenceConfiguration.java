package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileDependencies;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the persistence collaborators of the teacher Git credential profile.
 * Kept apart from the typed properties so web slices can import the properties
 * without requiring the JPA repositories.
 */
@Configuration
@SuppressWarnings({"PMD.CommentSize"})
public class TeacherGitProfilePersistenceConfiguration {

    /**
     * Groups the profile persistence collaborators.
     * @param authorizations credential rows
     * @param bootstraps pending bootstraps
     * @param groups private groups
     * @param challenges challenges
     * @param profileQueries database-side paged search
     * @return the dependency bundle
     */
    @Bean
    TeacherGitProfileDependencies teacherGitProfileDependencies(
            TeacherGitAuthorizationJpaRepository authorizations,
            TeacherGitBootstrapJpaRepository bootstraps,
            TeacherGitCredentialGroupJpaRepository groups,
            PracticalChallengeJpaRepository challenges,
            TeacherGitProfileQueryDao profileQueries) {
        return new TeacherGitProfileDependencies(authorizations, bootstraps, groups, challenges, profileQueries);
    }
}
