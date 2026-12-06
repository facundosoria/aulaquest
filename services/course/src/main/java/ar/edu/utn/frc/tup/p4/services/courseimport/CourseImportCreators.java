package ar.edu.utn.frc.tup.p4.services.courseimport;

import ar.edu.utn.frc.tup.p4.services.CourseSectionService;
import ar.edu.utn.frc.tup.p4.services.activity.CourseActivityService;
import ar.edu.utn.frc.tup.p4.services.content.CourseContentService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortCreationService;
import org.springframework.stereotype.Component;

/**
 * The existing creation services a course import reuses, grouped as one parameter.
 *
 * @param subjects subject resolution and creation
 * @param cohorts cohort creation
 * @param sections unit and section creation
 * @param contents LINK and VIDEO_EXTERNAL material creation
 * @param activities quiz creation
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public record CourseImportCreators(
        CourseImportSubjectResolver subjects,
        CourseCohortCreationService cohorts,
        CourseSectionService sections,
        CourseContentService contents,
        CourseActivityService activities) {
}
