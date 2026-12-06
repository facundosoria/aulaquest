package ar.edu.utn.frc.tup.p4.workspace.application.port;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class CourseGitConfigResolverTest {

    private static final GitCourseConfig COHORT = new GitCourseConfig(GitProviderType.GITHUB, "cohort-org",
            "https://cohort");

    private static CourseGitConfigPort port(GitCourseConfig byCohort) {
        return new CourseGitConfigPort() {
            @Override
            public Optional<GitCourseConfig> findByCourseId(String courseId) {
                return Optional.empty();
            }

            @Override
            public Optional<GitCourseConfig> findByCohortId(String cohortId) {
                return Optional.ofNullable(byCohort);
            }
        };
    }

    @Test
    void resolvesTheCohortConfiguration() {
        assertThat(CourseGitConfigResolver.resolve(port(COHORT), "cohort-1")).contains(COHORT);
    }

    @Test
    void doesNotFallBackWhenTheCohortIsAbsent() {
        assertThat(CourseGitConfigResolver.resolve(port(COHORT), null)).isEmpty();
        assertThat(CourseGitConfigResolver.resolve(port(COHORT), " ")).isEmpty();
    }

    @Test
    void doesNotFallBackWhenTheCohortIsUnknown() {
        assertThat(CourseGitConfigResolver.resolve(port(null), "unknown")).isEmpty();
    }
}
