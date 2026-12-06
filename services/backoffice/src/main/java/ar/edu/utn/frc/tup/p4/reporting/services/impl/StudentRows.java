package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Shapes one student summary into the cells of the student exports.
 */
final class StudentRows {

    /** Texts of a report that names no language. */
    private static final ReportTexts SPANISH = ReportTexts.of(ReportTexts.DEFAULT_LANGUAGE);

    /** Keys of the headers of the cohort summary and teacher panel exports. */
    private static final List<String> ACTIVITY_HEADER_KEYS = List.of("name", "course", "attempts",
            "attempts_passed", "attempts_failed", "challenges_passed", "challenges_failed", "lives_exhausted",
            "risk", "last_activity");

    /** Keys of the headers of the students at risk export: the risk level comes third. */
    private static final List<String> RISK_HEADER_KEYS = List.of("name", "course", "risk", "attempts",
            "attempts_passed", "attempts_failed", "challenges_passed", "challenges_failed", "lives_exhausted",
            "last_activity");

    /** Zero-based column of the course in both student exports. */
    static final int COURSE_COLUMN = 1;

    /** Zero-based column of the risk in the cohort and teacher panel exports. */
    static final int ACTIVITY_RISK_COLUMN = 8;

    /** Zero-based column of the risk level in the students at risk export. */
    static final int RISK_RISK_COLUMN = 2;

    /** Static helpers only: it must not be instantiated. */
    private StudentRows() {
    }

    /**
     * Cells of the cohort summary and teacher panel exports.
     * @param s student summary
     * @param student readable student label
     * @param course readable course label
     * @param zone zone of the report engine
     * @return the row, one cell per column
     */
    static List<String> activityRow(final StudentActivitySummaryDto s, final String student,
                                    final String course, final ZoneId zone) {
        return activityRow(s, student, course, zone, SPANISH);
    }

    // Cells of the cohort summary and teacher panel exports, in the language
    // of the report.
    static List<String> activityRow(final StudentActivitySummaryDto s, final String student,
                                    final String course, final ZoneId zone, final ReportTexts texts) {
        return List.of(student, course,
                count(s.getAttempts()), count(s.getPassed()), count(s.getFailed()),
                count(s.getChallengesPassed()), count(s.getChallengesFailed()), count(s.getLivesExhausted()),
                riskLabel(s.getRiskLevel(), texts), lastActivity(s.getLastActivityAt(), zone, texts));
    }

    /**
     * Cells of the students at risk export: the risk level comes third.
     * @param s student summary
     * @param student readable student label
     * @param course readable course label
     * @param zone zone of the report engine
     * @return the row, one cell per column
     */
    static List<String> riskRow(final StudentActivitySummaryDto s, final String student,
                                final String course, final ZoneId zone) {
        return riskRow(s, student, course, zone, SPANISH);
    }

    // Cells of the students at risk export, in the language of the report.
    static List<String> riskRow(final StudentActivitySummaryDto s, final String student,
                                final String course, final ZoneId zone, final ReportTexts texts) {
        return List.of(student, course, riskLabel(s.getRiskLevel(), texts),
                count(s.getAttempts()), count(s.getPassed()), count(s.getFailed()),
                count(s.getChallengesPassed()), count(s.getChallengesFailed()), count(s.getLivesExhausted()),
                lastActivity(s.getLastActivityAt(), zone, texts));
    }

    /**
     * The column headers of the student exports.
     * @param texts texts of the language of the report
     * @param riskFirst true for the students at risk export (risk third)
     * @return the headers, in column order
     */
    static List<String> headers(final ReportTexts texts, final boolean riskFirst) {
        final List<String> keys = riskFirst ? RISK_HEADER_KEYS : ACTIVITY_HEADER_KEYS;
        return keys.stream().map(key -> texts.get("header.student." + key)).toList();
    }

    private static String count(final Integer value) {
        return value != null ? String.valueOf(value) : "0";
    }

    /**
     * Readable label of a risk level, shared with the dynamic report export.
     *
     * @param level risk level, possibly null
     * @return the label; empty when the level is null
     */
    static String riskLabel(final RiskLevel level) {
        return riskLabel(level, SPANISH);
    }

    /**
     * Readable label of a risk level in the language of the report.
     *
     * @param level risk level, possibly null
     * @param texts texts of the language of the report
     * @return the label; empty when the level is null
     */
    static String riskLabel(final RiskLevel level, final ReportTexts texts) {
        return level == null ? "" : texts.get("risk." + level.name());
    }

    private static String lastActivity(final OffsetDateTime value, final ZoneId zone, final ReportTexts texts) {
        return value != null ? value.atZoneSameInstant(zone).format(texts.dateTimeFormatter()) : "";
    }
}
