package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.List;
import java.util.UUID;

/** Persistence access for content restriction aggregates. */
@Repository
public interface ContentRestrictionSetRepository
        extends JpaRepository<ContentRestrictionSet, UUID> {

    /** Entity-graph path of the active conditions. */
    String CONDITIONS = "conditions";

    /** Entity-graph path of a condition's cohort group. */
    String CONDITION_COHORT_GROUP = "conditions.cohortGroup";

    /** Entity-graph path of a condition's required section. */
    String CONDITION_REQUIRED_SECTION = "conditions.requiredSection";

    /** Entity-graph path of the section target. */
    String COURSE_SECTION = "courseSection";

    /** Entity-graph path of the activity target. */
    String COURSE_ACTIVITY = "courseActivity";

    /**
     * Loads an active section restriction together with its condition history.
     *
     * @param courseSectionId target section identifier
     * @return active restriction set when configured
     */
    @EntityGraph(attributePaths = {CONDITIONS, CONDITION_COHORT_GROUP, CONDITION_REQUIRED_SECTION})
    Optional<ContentRestrictionSet> findByCourseSectionIdAndActiveTrue(UUID courseSectionId);

    /**
     * Loads restriction graphs for cycle validation within a cohort.
     * @param courseCohortId cohort identifier
     * @return active restriction graphs in the cohort
     */
    @EntityGraph(attributePaths = {COURSE_SECTION, CONDITIONS, CONDITION_REQUIRED_SECTION})
    List<ContentRestrictionSet> findByCourseSectionCourseCohortIdAndActiveTrue(UUID courseCohortId);

    /**
     * Loads the active configuration owned by an activity with all the
     * references Roadmap needs to evaluate it.
     *
     * @param courseActivityId target activity identifier
     * @return active restriction set when configured
     */
    @EntityGraph(attributePaths = {CONDITIONS, CONDITION_COHORT_GROUP,
            CONDITION_REQUIRED_SECTION, COURSE_SECTION, COURSE_ACTIVITY})
    Optional<ContentRestrictionSet> findByCourseActivityIdAndActiveTrue(UUID courseActivityId);

    /**
     * Loads every active restriction set of a cohort, whether it targets a
     * section or an activity, with all the references Roadmap needs to
     * evaluate them in a single call.
     *
     * @param courseCohortId cohort identifier
     * @return active restriction sets owned by the cohort
     */
    @EntityGraph(attributePaths = {CONDITIONS, CONDITION_COHORT_GROUP,
            CONDITION_REQUIRED_SECTION, COURSE_SECTION, COURSE_ACTIVITY})
    @Query("""
            SELECT crs FROM ContentRestrictionSet crs
            LEFT JOIN crs.courseSection section
            LEFT JOIN section.courseCohort sectionCohort
            LEFT JOIN crs.courseActivity activity
            LEFT JOIN activity.courseSection activitySection
            LEFT JOIN activitySection.courseCohort activityCohort
            WHERE crs.active = true
              AND (sectionCohort.id = :courseCohortId
                   OR activityCohort.id = :courseCohortId)
            """)
    List<ContentRestrictionSet> findByCourseCohortIdAndActiveTrue(
            @Param("courseCohortId") UUID courseCohortId);
}
