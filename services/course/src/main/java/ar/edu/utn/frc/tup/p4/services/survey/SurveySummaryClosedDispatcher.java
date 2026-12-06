package ar.edu.utn.frc.tup.p4.services.survey;

import ar.edu.utn.frc.tup.p4.entities.CohortSurvey;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyAnswer;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyQuestion;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.SurveyQuestionType;
import ar.edu.utn.frc.tup.p4.entities.SurveySectionType;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CsatSummary;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.NpsSummary;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.SurveySummaryClosed;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyAnswerRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveySubmissionRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Publishes SURVEY_SUMMARY_CLOSED to courses.events once a cohort survey is closed,
 * enabling Backoffice satisfaction and NPS KPIs while protecting student anonymity (RF-ENC-04).
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class SurveySummaryClosedDispatcher {

    /** Maximum rating on the 5-point UTN standard satisfaction scale. */
    private static final int CSAT_MAX_RATING = 5;

    /** Rating value for EXCELENTE in CSAT distribution. */
    private static final int CSAT_RATING_EXCELENTE = 5;

    /** Rating value for MUY_BUENO in CSAT distribution. */
    private static final int CSAT_RATING_MUY_BUENO = 4;

    /** Rating value for BUENO in CSAT distribution. */
    private static final int CSAT_RATING_BUENO = 3;

    /** Rating value for REGULAR in CSAT distribution. */
    private static final int CSAT_RATING_REGULAR = 2;

    /** Rating value for MALO in CSAT distribution. */
    private static final int CSAT_RATING_MALO = 1;

    /** Maximum rating on the 1-10 NPS scale. */
    private static final int NPS_MAX_RATING = 10;

    /** Infrastructure adapter that sends the envelope to the domain topic. */
    private final OutboxEventPublisher eventPublisher;

    /** Persistence access for student enrollments. */
    private final EnrollmentRepository enrollmentRepository;

    /** Persistence access for survey submissions. */
    private final CohortSurveySubmissionRepository submissionRepository;

    /** Persistence access for survey answers. */
    private final CohortSurveyAnswerRepository answerRepository;

    /**
     * Creates the survey summary closed dispatcher.
     *
     * @param publisher Courses domain integration event publisher
     * @param enrollments enrollment persistence
     * @param submissions submission persistence
     * @param answers answer persistence
     */
    public SurveySummaryClosedDispatcher(OutboxEventPublisher publisher,
                                         EnrollmentRepository enrollments,
                                         CohortSurveySubmissionRepository submissions,
                                         CohortSurveyAnswerRepository answers) {
        this.eventPublisher = publisher;
        this.enrollmentRepository = enrollments;
        this.submissionRepository = submissions;
        this.answerRepository = answers;
    }

    /**
     * Publishes the SURVEY_SUMMARY_CLOSED event after the survey closure transaction commits.
     * Assigns a fresh event_id to each dispatch; the outbox preserves that ID across relay retries.
     * The publisher resolves organization_id from the persisted cohort before sending.
     *
     * @param payload summary payload
     */
    @EventListener
    public void dispatch(SurveySummaryClosed payload) {
        String messageKey = payload.courseId().toString();
        UUID eventId = UUID.randomUUID();

        EventEnvelope<SurveySummaryClosed> event = new EventEnvelope<>(
                eventId,
                CourseEventTypes.SURVEY_SUMMARY_CLOSED,
                CourseEventTypes.SURVEY_SUMMARY_CLOSED_VERSION,
                Instant.now(),
                CourseEventTypes.SURVEYS_EVENT_PRODUCER,
                payload);

        eventPublisher.publish(messageKey, event);
    }

    /**
     * Helper overload accepting cohort and survey entities directly.
     *
     * @param cohort course cohort being closed
     * @param survey cohort survey instance
     */
    public void dispatch(CourseCohort cohort, CohortSurvey survey) {
        dispatch(buildPayload(cohort, survey));
    }

    /**
     * Builds the summary payload consolidating eligible students, submissions, CSAT and NPS.
     *
     * @param cohort course cohort
     * @param survey cohort survey
     * @return constructed payload
     */
    public SurveySummaryClosed buildPayload(CourseCohort cohort, CohortSurvey survey) {
        long eligibleStudents = enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(
                cohort.getId(), List.of(EnrollmentStatus.VALIDATED));
        long submissions = submissionRepository.countByCohortSurveyIdAndActiveTrue(survey.getId());

        CsatSummary csat = buildCsatSummary(survey);
        NpsSummary nps = buildNpsSummary(survey);

        return new SurveySummaryClosed(cohort.getId(), eligibleStudents, submissions, csat, nps);
    }

    /**
     * Builds CSAT summary from general SCALE_UTN_STANDARD questions.
     *
     * @param survey cohort survey
     * @return CSAT summary, or null if template has no general UTN standard questions
     */
    private CsatSummary buildCsatSummary(CohortSurvey survey) {
        List<CohortSurveyQuestion> utnQuestions = survey.getSections().stream()
                .filter(s -> s.isActive() && s.getSectionType() != SurveySectionType.PER_PROFESSOR)
                .flatMap(s -> s.getQuestions().stream())
                .filter(q -> q.isActive() && q.getQuestionType() == SurveyQuestionType.SCALE_UTN_STANDARD)
                .toList();

        if (utnQuestions.isEmpty()) {
            return null;
        }

        Map<String, Long> distribution = new LinkedHashMap<>();
        for (int i = 1; i <= CSAT_MAX_RATING; i++) {
            distribution.put(String.valueOf(i), 0L);
        }
        long abstentions = 0L;

        for (CohortSurveyQuestion question : utnQuestions) {
            List<CohortSurveyAnswer> answers = answerRepository.findAllByQuestionIdAndActiveTrue(question.getId());
            for (CohortSurveyAnswer answer : answers) {
                Integer rating = mapUtnRating(answer);
                if (rating != null) {
                    distribution.merge(String.valueOf(rating), 1L, Long::sum);
                } else {
                    abstentions++;
                }
            }
        }

        return new CsatSummary(distribution, abstentions);
    }

    /**
     * Maps a UTN standard scale answer to numeric rating 1 to 5, or null for abstentions.
     *
     * @param answer survey answer
     * @return rating from 1 to 5, or null for abstentions
     */
    private Integer mapUtnRating(CohortSurveyAnswer answer) {
        if (answer.getSelectedOption() != null) {
            String option = answer.getSelectedOption().trim().toUpperCase(Locale.ROOT);
            return switch (option) {
                case "EXCELENTE" -> CSAT_RATING_EXCELENTE;
                case "MUY_BUENO" -> CSAT_RATING_MUY_BUENO;
                case "BUENO" -> CSAT_RATING_BUENO;
                case "REGULAR" -> CSAT_RATING_REGULAR;
                case "MALO" -> CSAT_RATING_MALO;
                default -> null;
            };
        }
        if (answer.getNumericValue() != null
                && answer.getNumericValue() >= 1
                && answer.getNumericValue() <= CSAT_MAX_RATING) {
            return answer.getNumericValue();
        }
        return null;
    }

    /**
     * Builds NPS summary from general SCALE_NPS_1_10 questions.
     *
     * @param survey cohort survey
     * @return NPS summary, or null if template has no general NPS questions
     */
    private NpsSummary buildNpsSummary(CohortSurvey survey) {
        List<CohortSurveyQuestion> npsQuestions = survey.getSections().stream()
                .filter(s -> s.isActive() && s.getSectionType() != SurveySectionType.PER_PROFESSOR)
                .flatMap(s -> s.getQuestions().stream())
                .filter(q -> q.isActive() && q.getQuestionType() == SurveyQuestionType.SCALE_NPS_1_10)
                .toList();

        if (npsQuestions.isEmpty()) {
            return null;
        }

        Map<String, Long> distribution = new LinkedHashMap<>();
        for (int i = 1; i <= NPS_MAX_RATING; i++) {
            distribution.put(String.valueOf(i), 0L);
        }

        for (CohortSurveyQuestion question : npsQuestions) {
            List<CohortSurveyAnswer> answers = answerRepository.findAllByQuestionIdAndActiveTrue(question.getId());
            for (CohortSurveyAnswer answer : answers) {
                Integer rating = resolveNpsRating(answer);
                if (rating != null && rating >= 1 && rating <= NPS_MAX_RATING) {
                    distribution.merge(String.valueOf(rating), 1L, Long::sum);
                }
            }
        }

        return new NpsSummary(distribution);
    }

    /**
     * Resolves the numeric 1 to 10 rating from an NPS answer.
     *
     * @param answer survey answer
     * @return numeric rating or null
     */
    private Integer resolveNpsRating(CohortSurveyAnswer answer) {
        if (answer.getNumericValue() != null) {
            return answer.getNumericValue();
        }
        if (answer.getSelectedOption() != null) {
            try {
                return Integer.parseInt(answer.getSelectedOption().trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
