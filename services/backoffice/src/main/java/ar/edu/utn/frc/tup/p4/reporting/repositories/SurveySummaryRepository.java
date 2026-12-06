package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveySummary;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveySummaryId;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveyAnswered;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository of the survey summaries behind the CSAT KPIs (HU13).
 */
@Repository
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public interface SurveySummaryRepository extends JpaRepository<SurveySummary, SurveySummaryId> {

    /**
     * Finds the summary of one course for one dimension.
     *
     * @param courseId course identifier
     * @param dimension what the survey asks about
     * @return the summary, empty when T02 delivered none
     */
    Optional<SurveySummary> findByCourseIdAndDimension(String courseId, SurveyDimension dimension);

    /**
     * Lists the summaries of every course for one dimension, for the platform
     * view. Sorted by course id: ordering by a metric would rank the courses.
     *
     * @param dimension what the survey asks about
     * @return the summaries, empty when no course has one
     */
    List<SurveySummary> findByDimensionOrderByCourseIdAsc(SurveyDimension dimension);

    /**
     * Atomically upserts aggregate counts for a survey answer.
     * @param answered normalized survey answer
     * @return number of affected rows
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO reporting.survey_summary "
            + "(course_id, dimension, one_star, two_stars, three_stars, four_stars, five_stars, abstentions, "
            + "survey_closed, organization_id) "
            + "VALUES (:#{#answered.courseId}, :#{#answered.dimension.name()}, "
            + ":#{!#answered.abstention && #answered.stars == 1 ? 1 : 0}, "
            + ":#{!#answered.abstention && #answered.stars == 2 ? 1 : 0}, "
            + ":#{!#answered.abstention && #answered.stars == 3 ? 1 : 0}, "
            + ":#{!#answered.abstention && #answered.stars == 4 ? 1 : 0}, "
            + ":#{!#answered.abstention && #answered.stars == 5 ? 1 : 0}, "
            + ":#{#answered.abstention ? 1 : 0}, false, :#{#answered.organizationId}) "
            + "ON CONFLICT (course_id, dimension) DO UPDATE SET "
            + "one_star = reporting.survey_summary.one_star + EXCLUDED.one_star, "
            + "two_stars = reporting.survey_summary.two_stars + EXCLUDED.two_stars, "
            + "three_stars = reporting.survey_summary.three_stars + EXCLUDED.three_stars, "
            + "four_stars = reporting.survey_summary.four_stars + EXCLUDED.four_stars, "
            + "five_stars = reporting.survey_summary.five_stars + EXCLUDED.five_stars, "
            + "abstentions = reporting.survey_summary.abstentions + EXCLUDED.abstentions "
            + "WHERE reporting.survey_summary.survey_closed = false "
            + "AND reporting.survey_summary.organization_id = EXCLUDED.organization_id", nativeQuery = true)
    int upsertAnswer(@Param("answered") SurveyAnswered answered);
}
