package ar.edu.utn.frc.tup.p4.attempts;

import ar.edu.utn.frc.tup.p4.attempts.controller.AttemptFeedbackController;
import ar.edu.utn.frc.tup.p4.attempts.controller.AttemptQueryController;
import ar.edu.utn.frc.tup.p4.attempts.controller.AttemptResultsPublicationController;
import ar.edu.utn.frc.tup.p4.attempts.controller.AttemptStatusBatchController;
import ar.edu.utn.frc.tup.p4.attempts.controller.CourseArchiveReadinessController;
import ar.edu.utn.frc.tup.p4.attempts.controller.GradeRevisionController;
import ar.edu.utn.frc.tup.p4.attempts.controller.NextAttemptStakesController;
import ar.edu.utn.frc.tup.p4.attempts.controller.OpenAttemptCountController;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAcademicFrameQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptEconomicBreakdownQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExperienceBreakdownStore;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRetryPenaltyView;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFeedbackQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptLifeOutcomeQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptLifeOutcomeReconciler;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOutcomeCalculator;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptReadAccess;
import ar.edu.utn.frc.tup.p4.attempts.service.EconomicOutcomeSnapshotCache;
import ar.edu.utn.frc.tup.p4.attempts.service.FrozenRetryPenalty;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptQueryService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptResultsPublicationService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardRules;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptStatusBatchService;
import ar.edu.utn.frc.tup.p4.attempts.service.ChallengeResultsPublishedOutbox;
import ar.edu.utn.frc.tup.p4.attempts.service.CourseArchiveReadinessService;
import ar.edu.utn.frc.tup.p4.attempts.service.GradeRevisionQueries;
import ar.edu.utn.frc.tup.p4.attempts.service.NextAttemptStakesQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.OpenAttemptCountService;
import ar.edu.utn.frc.tup.p4.attempts.service.RewardSnapshotReader;
import io.swagger.v3.oas.models.media.Schema;
import java.util.List;
import java.util.Set;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** Wires attempt result queries and the course-wide lifecycle checks for Cursos. */
@Configuration(proxyBeanMethods = false)
@Import({AttemptQueryController.class, AttemptQueryService.class,
        AttemptStatusBatchController.class, AttemptStatusBatchService.class,
        NextAttemptStakesController.class, NextAttemptStakesQuery.class,
        AttemptFeedbackController.class, AttemptFeedbackQuery.class, AttemptLifeOutcomeQuery.class,
        AttemptLifeOutcomeReconciler.class, AttemptEconomicBreakdownQuery.class, AttemptReadAccess.class,
        EconomicOutcomeSnapshotCache.class,
        OpenAttemptCountController.class, OpenAttemptCountService.class,
        CourseArchiveReadinessController.class, CourseArchiveReadinessService.class,
        GradeRevisionController.class, GradeRevisionQueries.class,
        AttemptAcademicFrameQuery.class, AttemptOutcomeCalculator.class, FrozenRetryPenalty.class,
        AttemptRewardRules.class, RewardSnapshotReader.class,
        AttemptExperienceBreakdownStore.class, AttemptRetryPenaltyView.class,
        AttemptResultsPublicationController.class, AttemptResultsPublicationService.class,
        ChallengeResultsPublishedOutbox.class})
public class AttemptQueryConfiguration {
    /** Documents nullable batch status properties in OpenAPI 3.1.
     * @return customizer for the batch status schema
     */
    @Bean
    public OpenApiCustomizer attemptStatusSchemaCustomizer() {
        return api -> {
            Schema<?> found = api.getComponents().getSchemas().get("AttemptStatusBatchFound");
            if (found == null) {
                return;
            }
            for (String name : List.of("closure_reason", "completed_at", "closure_event_published")) {
                var property = found.getProperties().get(name);
                String type = "closure_event_published".equals(name) ? "boolean" : "string";
                property.setType(null);
                property.setTypes(Set.of(type, "null"));
            }
        };
    }

    /** Documents the nullable next-attempt stake properties in OpenAPI 3.1 (#536).
     * @return customizer for the next-attempt stake schema
     */
    @Bean
    public OpenApiCustomizer nextAttemptStakeSchemaCustomizer() {
        return api -> {
            Schema<?> stake = api.getComponents().getSchemas().get("NextAttemptStake");
            if (stake == null) {
                return;
            }
            for (String name : List.of("life_at_stake", "attempt_number", "effective_retries")) {
                var property = stake.getProperties().get(name);
                String type = "life_at_stake".equals(name) ? "boolean" : "integer";
                property.setType(null);
                property.setTypes(Set.of(type, "null"));
            }
        };
    }

    /** Documents the nullable {@code required_minimums_met} property on
     * {@code AttemptRectificationSummaryResponse} in OpenAPI 3.1.
     * @return customizer for the rectification summary schema
     */
    @Bean
    public OpenApiCustomizer attemptRectificationSummarySchemaCustomizer() {
        return api -> {
            if (api.getComponents() == null || api.getComponents().getSchemas() == null) {
                return;
            }
            Schema<?> summary = api.getComponents().getSchemas().get("AttemptRectificationSummaryResponse");
            if (summary == null || summary.getProperties() == null) {
                return;
            }
            Schema<?> property = summary.getProperties().get("required_minimums_met");
            if (property == null) {
                return;
            }
            property.setType(null);
            property.setTypes(Set.of("boolean", "null"));
        };
    }
}
