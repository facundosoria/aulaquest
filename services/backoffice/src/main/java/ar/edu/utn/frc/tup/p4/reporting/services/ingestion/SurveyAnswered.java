package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;

import java.util.UUID;

/**
 * Normalized survey answer with trusted organization metadata.
 * @param courseId course identifier
 * @param dimension survey dimension
 * @param stars star rating
 * @param abstention whether the student abstained
 * @param organizationId organization resolved from the event
 */
public record SurveyAnswered(
        String courseId,
        SurveyDimension dimension,
        int stars,
        boolean abstention,
        UUID organizationId
) {

    /**
     * Parsed answer whose organization is stamped later from the trusted envelope.
     *
     * @param parsedCourseId course identifier
     * @param parsedDimension survey dimension
     * @param parsedStars star rating 1 to 5, or 0 if abstained
     * @param parsedAbstention whether the student chose to abstain
     */
    public SurveyAnswered(String parsedCourseId, SurveyDimension parsedDimension, int parsedStars,
                          boolean parsedAbstention) {
        this(parsedCourseId, parsedDimension, parsedStars, parsedAbstention, null);
    }

    /**
     * Adds the trusted organization resolved from the event envelope.
     *
     * @param resolvedOrganizationId organization from the trusted envelope
     * @return the answer with its resolved organization
     */
    public SurveyAnswered withOrganizationId(UUID resolvedOrganizationId) {
        if (resolvedOrganizationId == null) {
            throw new IllegalArgumentException("Survey answer has no organization");
        }
        return new SurveyAnswered(courseId, dimension, stars, abstention, resolvedOrganizationId);
    }
}
