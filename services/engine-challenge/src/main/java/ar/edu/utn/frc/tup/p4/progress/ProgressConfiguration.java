package ar.edu.utn.frc.tup.p4.progress;

import ar.edu.utn.frc.tup.p4.progress.controller.CourseGradeController;
import ar.edu.utn.frc.tup.p4.progress.controller.CourseGradeScopeController;
import ar.edu.utn.frc.tup.p4.progress.controller.NodeAttemptController;
import ar.edu.utn.frc.tup.p4.progress.controller.ProgressController;
import ar.edu.utn.frc.tup.p4.progress.controller.StreakProgressController;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradePolicy;
import ar.edu.utn.frc.tup.p4.progress.persistence.ProgressScopeLock;
import ar.edu.utn.frc.tup.p4.progress.service.AttemptOutcomeViews;
import ar.edu.utn.frc.tup.p4.progress.service.ChallengeScoreResolver;
import ar.edu.utn.frc.tup.p4.progress.service.CourseAttemptQueries;
import ar.edu.utn.frc.tup.p4.progress.service.CourseGradeQueries;
import ar.edu.utn.frc.tup.p4.progress.service.NodeCountedAttemptQuery;
import ar.edu.utn.frc.tup.p4.progress.service.OwnAttemptQueries;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressAccessPolicy;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressQueries;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressResultVisibility;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressTransactions;
import ar.edu.utn.frc.tup.p4.progress.service.StreakProgressQueries;
import ar.edu.utn.frc.tup.p4.progress.service.StudentDeadlineQueries;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** Progress capability wiring. */
@SuppressWarnings("PMD.CommentSize")
@Configuration(proxyBeanMethods = false)
@Import({
        ProgressController.class,
        CourseGradeController.class,
        CourseGradeScopeController.class,
        NodeAttemptController.class,
        StreakProgressController.class,
        AttemptOutcomeViews.class,
        ProgressAccessPolicy.class,
        ProgressProjectionService.class,
        ProgressScopeLock.class,
        ProgressResultVisibility.class,
        ProgressTransactions.class,
        ChallengeScoreResolver.class,
        ProgressQueries.class,
        CourseAttemptQueries.class,
        OwnAttemptQueries.class,
        CourseGradeQueries.class,
        NodeCountedAttemptQuery.class,
        StreakProgressQueries.class,
        StudentDeadlineQueries.class
})
public class ProgressConfiguration {

    /**
     * Builds the course grade defaults used when a request does not override them.
     *
     * <p>The rule and the threshold belong to the cohort, so a caller may override both per
     * request; these values are the engine-wide fallback until the courses team confirms who
     * configures them and where.
     *
     * @param rule configured default aggregation rule
     * @param approvalThreshold configured default approval threshold
     * @return the configured policy
     */
    @Bean
    CourseGradePolicy courseGradePolicy(
            @Value("${app.course-grade.rule:AVERAGE_MANDATORY}") CourseGradeRule rule,
            @Value("${app.course-grade.approval-threshold:60}") int approvalThreshold) {
        return new CourseGradePolicy(rule, approvalThreshold);
    }
}
