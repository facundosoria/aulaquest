package com.utn.socialnotifications.bienestar.api;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Cut that decides whether a metric note is a praise or a suggestion.
 *
 * <p>Property {@code app.bienestar.metric-good-min}.
 * It does not move the thermometer.</p>
 */
@Component
@ConfigurationProperties(prefix = "app.bienestar")
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class WellbeingFeedbackProperties {

    /** Note at or above which a metric is praised. */
    private int metricGoodMin = DEFAULT_GOOD_MIN;

    /** Note at or above which a pillar counts as above the objective. */
    private int pillarObjective = DEFAULT_PILLAR_OBJECTIVE;

    /** Default cut used when the property is absent. */
    static final int DEFAULT_GOOD_MIN = 80;

    /** Default pillar objective used when the property is absent. */
    static final int DEFAULT_PILLAR_OBJECTIVE = 70;

    /**
     * Gets the cut.
     *
     * @return minimum raw note of a praise.
     */
    public int getMetricGoodMin() {
        return metricGoodMin;
    }

    /**
     * Sets the cut.
     *
     * @param goodMin minimum raw note of a praise.
     */
    public void setMetricGoodMin(final int goodMin) {
        this.metricGoodMin = goodMin;
    }

    /**
     * Gets the pillar objective.
     *
     * @return note at or above which a pillar counts as above the objective.
     */
    public int getPillarObjective() {
        return pillarObjective;
    }

    /**
     * Sets the pillar objective.
     *
     * @param objective note at or above which a pillar counts as above the objective.
     */
    public void setPillarObjective(final int objective) {
        this.pillarObjective = objective;
    }
}
