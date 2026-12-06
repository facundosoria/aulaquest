package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.T02CourseCohortDto;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Map;

/** Extracts operational cohort metadata from T02 DTOs cleanly. */
final class T02CohortSettingsExtractor {

    /** Keys holding the cohort edition display name in T02 settings. */
    private static final String[] DISPLAY_NAME_KEYS = {"displayName", "display_name"};

    /** Keys holding enrollment start dates in T02 settings. */
    private static final String[] ENROLLMENT_START_KEYS = {
        "enrollmentStartDate", "enrollment_start_date"
    };

    /** Keys holding enrollment deadlines in T02 settings. */
    private static final String[] ENROLLMENT_END_KEYS = {
        "enrollmentDeadline", "enrollment_deadline"
    };

    /** Keys holding student capacity in T02 settings. */
    private static final String[] MAX_STUDENTS_KEYS = {"maxStudents", "max_students"};

    /** Keys holding Git organization slugs in T02 settings. */
    private static final String[] GIT_ORG_KEYS = {
        "gitOrganization", "git_organization",
        "githubOrganization", "github_organization"
    };

    /** Minimum string length of an ISO date prefix {@code yyyy-MM-dd}. */
    private static final int ISO_DATE_LENGTH = 10;

    private T02CohortSettingsExtractor() {
        // Static helpers only.
    }

    // Populates operational fields on the summary item builder from T02 data.
    static CourseSummaryItemDto toCourseItem(
            final String courseId, final T02CourseCohortDto cohort) {
        final Map<String, Object> settings = cohort.getSettings();
        final String cohortLabel = firstString(settings, DISPLAY_NAME_KEYS);
        final String baseName = trimOrNull(cohort.getCourseBaseName());
        final String resolvedName = cohortLabel != null ? cohortLabel : baseName;
        final String subjectName = baseName != null ? baseName : resolvedName;
        return CourseSummaryItemDto.builder()
                .id(courseId)
                .name(resolvedName)
                .cohort(null)
                .subjectName(subjectName)
                .cohortLabel(cohortLabel)
                .status(cohort.getStatus())
                .startDate(cohort.getStartDate())
                .endDate(cohort.getEndDate())
                .modality(firstString(settings, "modality"))
                .visibility(firstString(settings, "visibility"))
                .enrollmentStartDate(dateSetting(settings, ENROLLMENT_START_KEYS))
                .enrollmentDeadline(dateSetting(settings, ENROLLMENT_END_KEYS))
                .maxStudents(intSetting(settings, MAX_STUDENTS_KEYS))
                .aiEnabled(cohort.getAiEnabled())
                .authoringEnabled(cohort.getAuthoringEnabled())
                .calibrationStatus(trimOrNull(cohort.getCalibrationStatus()))
                .gitOrganization(firstString(settings, GIT_ORG_KEYS))
                .build();
    }

    private static String firstString(
            final Map<String, Object> settings, final String... keys) {
        if (settings == null) {
            return null;
        }
        for (final String key : keys) {
            if (settings.get(key) instanceof String value && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private static LocalDate dateSetting(
            final Map<String, Object> settings, final String... keys) {
        final String raw = firstString(settings, keys);
        if (raw == null) {
            return null;
        }
        try {
            return LocalDate.parse(raw);
        } catch (DateTimeParseException ignored) {
            return parseTimestampDate(raw);
        }
    }

    private static LocalDate parseTimestampDate(final String raw) {
        try {
            return OffsetDateTime.parse(raw).toLocalDate();
        } catch (DateTimeParseException ignored) {
            try {
                return Instant.parse(raw).atOffset(ZoneOffset.UTC).toLocalDate();
            } catch (DateTimeParseException unparseable) {
                return raw.length() >= ISO_DATE_LENGTH
                        ? tryPrefixDate(raw.substring(0, ISO_DATE_LENGTH)) : null;
            }
        }
    }

    private static LocalDate tryPrefixDate(final String prefix) {
        try {
            return LocalDate.parse(prefix);
        } catch (DateTimeParseException invalid) {
            return null;
        }
    }

    private static Integer intSetting(
            final Map<String, Object> settings, final String... keys) {
        if (settings == null) {
            return null;
        }
        for (final String key : keys) {
            final Object value = settings.get(key);
            if (value instanceof Number number) {
                return number.intValue();
            }
            if (value instanceof String text && !text.isBlank()) {
                try {
                    return Integer.valueOf(text.trim());
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    private static String trimOrNull(final String value) {
        return value != null && !value.isBlank() ? value.trim() : null;
    }
}
