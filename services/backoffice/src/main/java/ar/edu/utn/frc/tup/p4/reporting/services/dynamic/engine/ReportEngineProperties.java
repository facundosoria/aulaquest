package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.time.ZoneId;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Limits and defaults of the dynamic report engine (US-15), bound to
 * {@code reporting.dynamic.*}. Every value has its default in this class,
 * so no property file needs to declare them. A configuration that could
 * never serve a report stops the startup instead of failing each request.
 */
@Component
@ConfigurationProperties(prefix = "reporting.dynamic")
@Validated
@Getter
@Setter
@NoArgsConstructor
public class ReportEngineProperties {

    /** Default of the longest period a report may cover, in days. */
    private static final int DEFAULT_MAX_PERIOD_DAYS = 180;

    /** Default of the shortest period a report may cover, in days. */
    private static final int DEFAULT_MIN_PERIOD_DAYS = 7;

    /** Default length of a period without start date, in days. */
    private static final int DEFAULT_PERIOD_DAYS = 30;

    /** Default time zone days and weeks are computed in. */
    private static final String DEFAULT_ZONE_ID = "America/Argentina/Cordoba";

    /** Default of the most facts a single run may read. */
    private static final int DEFAULT_MAX_FACTS = 20_000;

    /** Default final academic status that counts as a promotion. */
    private static final String DEFAULT_PROMOTED_STATUS = "PROMOTED";

    /** Default final academic status that counts as a dropout. */
    private static final String DEFAULT_DROPOUT_STATUS = "DROPPED_OUT";

    /** Longest period a report may cover, in days, both ends included. */
    @Min(1)
    private int maxPeriodDays = DEFAULT_MAX_PERIOD_DAYS;

    /** Shortest period a report may cover, in days, both ends included. */
    @Min(1)
    private int minPeriodDays = DEFAULT_MIN_PERIOD_DAYS;

    /** Length of the period when the request has no start date, in days. */
    @Min(1)
    private int defaultPeriodDays = DEFAULT_PERIOD_DAYS;

    /** Time zone days and weeks are computed in. */
    private ZoneId zoneId = ZoneId.of(DEFAULT_ZONE_ID);

    /** Most facts a single run may read before it is rejected. */
    @Min(1)
    private int maxFacts = DEFAULT_MAX_FACTS;

    /**
     * Final academic status codes of Courses that count as a promotion.
     * Courses sends the counts by literal code and does not classify
     * them: which ones are a promotion is decided here.
     */
    @NotEmpty
    private Set<String> promotedStatuses = new LinkedHashSet<>(Set.of(DEFAULT_PROMOTED_STATUS));

    /** Final status codes of Courses that count as a dropout. */
    @NotEmpty
    private Set<String> dropoutStatuses = new LinkedHashSet<>(Set.of(DEFAULT_DROPOUT_STATUS));

    /**
     * Tells whether no status counts as both a promotion and a dropout.
     *
     * @return false when a code is in both lists
     */
    @AssertTrue(message = "promoted-statuses and dropout-statuses must not share a code")
    public boolean isPromotionAndDropoutDisjoint() {
        return promotedStatuses.stream().noneMatch(dropoutStatuses::contains);
    }

    /**
     * Tells whether a report without dates fits in the longest period.
     *
     * @return false when the default period is longer than the maximum
     */
    @AssertTrue(message = "default-period-days must not exceed max-period-days")
    public boolean isDefaultPeriodWithinMaximum() {
        return defaultPeriodDays <= maxPeriodDays;
    }

    /**
     * Tells whether a report without dates is long enough to be served.
     * Together with the default period fitting in the maximum, it keeps the
     * minimum, the default and the maximum in order.
     *
     * @return false when the minimum period is longer than the default one
     */
    @AssertTrue(message = "min-period-days must not exceed default-period-days")
    public boolean isMinimumPeriodWithinDefault() {
        return minPeriodDays <= defaultPeriodDays;
    }
}
