package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import org.springframework.web.bind.annotation.BindParam;
import io.swagger.v3.oas.annotations.Parameter;

import java.util.List;

/**
 * Filters applied in the database before counting and paging goals.
 *
 * @param statuses allowed statuses, intersected with audience visibility
 * @param benefitType optional benefit category
 * @param contributionModes optional allowed contribution modes
 * @param search optional title substring
 * @param order optional ordering, defaulting to closing date
 */
public record GoalListQuery(
        List<GoalStatus> statuses,
        @Parameter(name = "benefit_type") @BindParam("benefit_type") GoalBenefitType benefitType,
        @Parameter(name = "contribution_mode") @BindParam("contribution_mode") List<GoalContributionMode> contributionModes,
        @Parameter(name = "q") @BindParam("q") String search,
        @Parameter(name = "sort") @BindParam("sort") Order order) {
    /** Supported list orders, each with an ascending id tiebreaker. */
    public enum Order {
        /** Earliest closing date first. */
        CLOSES_AT,
        /** Highest whole progress percentage first. */
        PROGRESS,
        /** Case and accent insensitive title order. */
        NAME
    }
}
