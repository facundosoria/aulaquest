package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.OrganizationSummaryFiltersDto;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Stores the period and courses of an ORGANIZATION_SUMMARY in the job
 * column, with their wire names, and reads them back.
 */
public final class OrganizationSummaryColumn {

    /** Filter key of the first day of the period. */
    private static final String FROM = "from";
    /** Filter key of the last day of the period. */
    private static final String TO = "to";
    /** Filter key of the selected courses. */
    private static final String COURSES = "courses";
    /** Course key of the cohort identifier. */
    private static final String ID = "id";
    /** Course key of the course name. */
    private static final String NAME = "name";
    /** Course key of the legacy cohort label. */
    private static final String COHORT = "cohort";
    /** Course key of the base subject name. */
    private static final String SUBJECT_NAME = "subject_name";
    /** Course key of the cohort display label. */
    private static final String COHORT_LABEL = "cohort_label";
    /** Course key of the lifecycle status. */
    private static final String STATUS = "status";
    /** Course key of the planned start date. */
    private static final String START = "start_date";
    /** Course key of the planned end date. */
    private static final String END = "end_date";
    /** Course key of delivery modality. */
    private static final String MODALITY = "modality";
    /** Course key of visibility setting. */
    private static final String VISIBILITY = "visibility";
    /** Course key of enrollment opening date. */
    private static final String ENROLLMENT_START = "enrollment_start_date";
    /** Course key of enrollment closing date. */
    private static final String ENROLLMENT_DEADLINE = "enrollment_deadline";
    /** Course key of max student capacity. */
    private static final String MAX_STUDENTS = "max_students";
    /** Course key of enrolled student count. */
    private static final String ENROLLED_STUDENTS = "enrolled_students";
    /** Course key of AI enabled flag. */
    private static final String AI_ENABLED = "ai_enabled";
    /** Course key of authoring enabled flag. */
    private static final String AUTHORING_ENABLED = "authoring_enabled";
    /** Course key of calibration status. */
    private static final String CALIBRATION_STATUS = "calibration_status";
    /** Course key of GitHub organization slug. */
    private static final String GIT_ORGANIZATION = "git_organization";

    private OrganizationSummaryColumn() {
    }

    /**
     * Keeps the period and the courses in the job column.
     *
     * @param filters period and courses, already validated
     * @return a map that {@link #fromColumn} reads back
     */
    public static Map<String, Object> toColumn(final OrganizationSummaryFiltersDto filters) {
        final Map<String, Object> column = new LinkedHashMap<>();
        column.put(FROM, filters.getFrom().toString());
        column.put(TO, filters.getTo().toString());
        final List<CourseSummaryItemDto> courses =
                filters.getCourses() == null ? List.of() : filters.getCourses();
        column.put(COURSES, courses.stream().map(OrganizationSummaryColumn::toItem)
                .collect(Collectors.toCollection(ArrayList::new)));
        return column;
    }

    /**
     * Reads the period and the courses a job stored.
     *
     * @param column value of the job column
     * @return the period and the courses
     * @throws IllegalStateException when the column does not hold a summary
     */
    public static OrganizationSummaryFiltersDto fromColumn(final Object column) {
        if (!(column instanceof Map<?, ?> map)) {
            throw new IllegalStateException("organization summary job has no filters");
        }
        final List<CourseSummaryItemDto> courses = new ArrayList<>();
        final Object stored = map.get(COURSES);
        if (stored instanceof List<?> items) {
            for (final Object item : items) {
                if (item instanceof Map<?, ?> course) {
                    courses.add(fromItem(course));
                }
            }
        }
        return OrganizationSummaryFiltersDto.builder()
                .from(date(map, FROM))
                .to(date(map, TO))
                .courses(courses)
                .build();
    }

    private static Map<String, Object> toItem(final CourseSummaryItemDto course) {
        final Map<String, Object> item = new LinkedHashMap<>();
        item.put(ID, course.getId());
        item.put(NAME, course.getName());
        putIfPresent(item, COHORT, course.getCohort());
        putIfPresent(item, SUBJECT_NAME, course.getSubjectName());
        putIfPresent(item, COHORT_LABEL, course.getCohortLabel());
        putIfPresent(item, STATUS, course.getStatus());
        putIfPresent(item, START, dateText(course.getStartDate()));
        putIfPresent(item, END, dateText(course.getEndDate()));
        putIfPresent(item, MODALITY, course.getModality());
        putIfPresent(item, VISIBILITY, course.getVisibility());
        putIfPresent(item, ENROLLMENT_START, dateText(course.getEnrollmentStartDate()));
        putIfPresent(item, ENROLLMENT_DEADLINE, dateText(course.getEnrollmentDeadline()));
        putIfPresent(item, MAX_STUDENTS, course.getMaxStudents());
        putIfPresent(item, ENROLLED_STUDENTS, course.getEnrolledStudents());
        putIfPresent(item, AI_ENABLED, course.getAiEnabled());
        putIfPresent(item, AUTHORING_ENABLED, course.getAuthoringEnabled());
        putIfPresent(item, CALIBRATION_STATUS, course.getCalibrationStatus());
        putIfPresent(item, GIT_ORGANIZATION, course.getGitOrganization());
        return item;
    }

    private static CourseSummaryItemDto fromItem(final Map<?, ?> course) {
        return CourseSummaryItemDto.builder()
                .id(text(course, ID))
                .name(text(course, NAME))
                .cohort(text(course, COHORT))
                .subjectName(text(course, SUBJECT_NAME))
                .cohortLabel(text(course, COHORT_LABEL))
                .status(text(course, STATUS))
                .startDate(date(course, START))
                .endDate(date(course, END))
                .modality(text(course, MODALITY))
                .visibility(text(course, VISIBILITY))
                .enrollmentStartDate(date(course, ENROLLMENT_START))
                .enrollmentDeadline(date(course, ENROLLMENT_DEADLINE))
                .maxStudents(integer(course, MAX_STUDENTS))
                .enrolledStudents(integer(course, ENROLLED_STUDENTS))
                .aiEnabled(bool(course, AI_ENABLED))
                .authoringEnabled(bool(course, AUTHORING_ENABLED))
                .calibrationStatus(text(course, CALIBRATION_STATUS))
                .gitOrganization(text(course, GIT_ORGANIZATION))
                .build();
    }

    private static String dateText(final LocalDate value) {
        return value == null ? null : value.toString();
    }

    private static void putIfPresent(
            final Map<String, Object> target, final String key, final Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private static String text(final Map<?, ?> source, final String key) {
        final Object value = source.get(key);
        return value == null ? null : value.toString();
    }

    private static Integer integer(final Map<?, ?> source, final String key) {
        final Object value = source.get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Integer.valueOf(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Boolean bool(final Map<?, ?> source, final String key) {
        final Object value = source.get(key);
        if (value instanceof Boolean flag) {
            return flag;
        }
        return value instanceof String s && !s.isBlank() ? Boolean.valueOf(s.trim()) : null;
    }

    private static LocalDate date(final Map<?, ?> source, final String key) {
        final String value = text(source, key);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }
}
