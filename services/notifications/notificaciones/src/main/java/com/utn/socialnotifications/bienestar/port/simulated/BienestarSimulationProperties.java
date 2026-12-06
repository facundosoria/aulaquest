package com.utn.socialnotifications.bienestar.port.simulated;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Demo data used by the simulated ports while the real contracts are open.
 *
 * <p>Every value describes what the missing producer would have published. Turning
 * {@code app.bienestar.simulation.enabled} off makes every simulated port answer empty, which is
 * exactly what a real environment without those contracts looks like: the components drop out and
 * their weights redistribute. The answers of the issues replace these values with adapters.</p>
 */
@Component
@ConfigurationProperties(prefix = "app.bienestar.simulation")
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class BienestarSimulationProperties {

    /** Demo completed mandatory count. */
    private static final int DEMO_MANDATORY_COMPLETED = 6;

    /** Demo available mandatory count. */
    private static final int DEMO_MANDATORY_AVAILABLE = 10;

    /** Demo available optional count. */
    private static final int DEMO_OPTIONAL_AVAILABLE = 3;

    /** Demo recent experience. */
    private static final int DEMO_XP_RECENT = 300;

    /** Demo percentile. */
    private static final int DEMO_PERCENTILE = 50;

    /** Demo median experience. */
    private static final int DEMO_XP_MEDIAN = 250;

    /** Demo current lives. */
    private static final int DEMO_LIVES_CURRENT = 3;

    /** Demo lives ceiling. */
    private static final int DEMO_LIVES_MAX = 3;

    /** Whether the simulated ports answer with demo data. */
    private boolean enabled;

    /** Course used for challenges without an explicit mapping. */
    private UUID fallbackCourseId;

    /** Challenge to course and obligation map, keyed by challenge identifier. */
    private Map<String, ChallengeRule> challenges = new LinkedHashMap<>();

    /** Mandatory challenges completed in the demo data. */
    private int defaultMandatoryCompleted = DEMO_MANDATORY_COMPLETED;

    /** Mandatory challenges available in the demo data. */
    private int defaultMandatoryAvailable = DEMO_MANDATORY_AVAILABLE;

    /** Optional challenges available in the demo data. */
    private int defaultOptionalAvailable = DEMO_OPTIONAL_AVAILABLE;

    /** Recent experience in the demo data. */
    private int defaultXpRecent = DEMO_XP_RECENT;

    /** Course percentile in the demo data; null means the small-course plan. */
    private Integer defaultPercentile = DEMO_PERCENTILE;

    /** Median experience in the demo data. */
    private int defaultXpMedianCourse = DEMO_XP_MEDIAN;

    /** Lives available in the demo data. */
    private int defaultLivesCurrent = DEMO_LIVES_CURRENT;

    /** Lives ceiling in the demo data. */
    private int defaultLivesMax = DEMO_LIVES_MAX;

    /** Never-lost-a-life flag in the demo data. */
    private boolean defaultNeverLostLife = true;

    /**
     * Returns whether the simulated ports answer with demo data.
     *
     * @return true when simulation is on.
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Sets whether the simulated ports answer with demo data.
     *
     * @param simulationEnabled true to answer with demo data.
     */
    public void setEnabled(final boolean simulationEnabled) {
        this.enabled = simulationEnabled;
    }

    /**
     * Gets the fallback course for unmapped challenges.
     *
     * @return course identifier or null.
     */
    public UUID getFallbackCourseId() {
        return fallbackCourseId;
    }

    /**
     * Sets the fallback course for unmapped challenges.
     *
     * @param courseId course identifier.
     */
    public void setFallbackCourseId(final UUID courseId) {
        this.fallbackCourseId = courseId;
    }

    /**
     * Gets the challenge map.
     *
     * @return challenge rules keyed by challenge identifier.
     */
    public Map<String, ChallengeRule> getChallenges() {
        return challenges;
    }

    /**
     * Sets the challenge map.
     *
     * @param challengeRules challenge rules keyed by challenge identifier.
     */
    public void setChallenges(final Map<String, ChallengeRule> challengeRules) {
        this.challenges = challengeRules;
    }

    /**
     * Gets the demo completed mandatory count.
     *
     * @return count.
     */
    public int getDefaultMandatoryCompleted() {
        return defaultMandatoryCompleted;
    }

    /**
     * Sets the demo completed mandatory count.
     *
     * @param completed count.
     */
    public void setDefaultMandatoryCompleted(final int completed) {
        this.defaultMandatoryCompleted = completed;
    }

    /**
     * Gets the demo available mandatory count.
     *
     * @return count.
     */
    public int getDefaultMandatoryAvailable() {
        return defaultMandatoryAvailable;
    }

    /**
     * Sets the demo available mandatory count.
     *
     * @param available count.
     */
    public void setDefaultMandatoryAvailable(final int available) {
        this.defaultMandatoryAvailable = available;
    }

    /**
     * Gets the demo available optional count.
     *
     * @return count.
     */
    public int getDefaultOptionalAvailable() {
        return defaultOptionalAvailable;
    }

    /**
     * Sets the demo available optional count.
     *
     * @param optional count.
     */
    public void setDefaultOptionalAvailable(final int optional) {
        this.defaultOptionalAvailable = optional;
    }

    /**
     * Gets the demo recent experience.
     *
     * @return experience.
     */
    public int getDefaultXpRecent() {
        return defaultXpRecent;
    }

    /**
     * Sets the demo recent experience.
     *
     * @param xpRecent experience.
     */
    public void setDefaultXpRecent(final int xpRecent) {
        this.defaultXpRecent = xpRecent;
    }

    /**
     * Gets the demo percentile.
     *
     * @return percentile or null for the small-course plan.
     */
    public Integer getDefaultPercentile() {
        return defaultPercentile;
    }

    /**
     * Sets the demo percentile.
     *
     * @param percentile percentile or null.
     */
    public void setDefaultPercentile(final Integer percentile) {
        this.defaultPercentile = percentile;
    }

    /**
     * Gets the demo median experience.
     *
     * @return median.
     */
    public int getDefaultXpMedianCourse() {
        return defaultXpMedianCourse;
    }

    /**
     * Sets the demo median experience.
     *
     * @param median median.
     */
    public void setDefaultXpMedianCourse(final int median) {
        this.defaultXpMedianCourse = median;
    }

    /**
     * Gets the demo current lives.
     *
     * @return lives.
     */
    public int getDefaultLivesCurrent() {
        return defaultLivesCurrent;
    }

    /**
     * Sets the demo current lives.
     *
     * @param current lives.
     */
    public void setDefaultLivesCurrent(final int current) {
        this.defaultLivesCurrent = current;
    }

    /**
     * Gets the demo lives ceiling.
     *
     * @return lives ceiling.
     */
    public int getDefaultLivesMax() {
        return defaultLivesMax;
    }

    /**
     * Sets the demo lives ceiling.
     *
     * @param max lives ceiling.
     */
    public void setDefaultLivesMax(final int max) {
        this.defaultLivesMax = max;
    }

    /**
     * Gets the demo never-lost flag.
     *
     * @return flag.
     */
    public boolean isDefaultNeverLostLife() {
        return defaultNeverLostLife;
    }

    /**
     * Sets the demo never-lost flag.
     *
     * @param neverLost flag.
     */
    public void setDefaultNeverLostLife(final boolean neverLost) {
        this.defaultNeverLostLife = neverLost;
    }

    /**
     * Demo placement of one challenge.
     */
    public static class ChallengeRule {

        /** Course that owns the challenge. */
        private UUID courseId;

        /** Whether the challenge is mandatory. */
        private boolean mandatory = true;

        /**
         * Gets the course of the challenge.
         *
         * @return course identifier.
         */
        public UUID getCourseId() {
            return courseId;
        }

        /**
         * Sets the course of the challenge.
         *
         * @param challengeCourseId course identifier.
         */
        public void setCourseId(final UUID challengeCourseId) {
            this.courseId = challengeCourseId;
        }

        /**
         * Returns whether the challenge is mandatory.
         *
         * @return true when mandatory.
         */
        public boolean isMandatory() {
            return mandatory;
        }

        /**
         * Sets whether the challenge is mandatory.
         *
         * @param mandatoryChallenge true when mandatory.
         */
        public void setMandatory(final boolean mandatoryChallenge) {
            this.mandatory = mandatoryChallenge;
        }
    }
}
