package ar.edu.utn.frc.tup.p4.services.survey;

import ar.edu.utn.frc.tup.p4.dtos.CommentItemDto;
import ar.edu.utn.frc.tup.p4.dtos.GeneralSurveyAnalyticsDto;
import ar.edu.utn.frc.tup.p4.dtos.NpsMetricsDto;
import ar.edu.utn.frc.tup.p4.dtos.ProfessorEvaluationDto;
import ar.edu.utn.frc.tup.p4.dtos.ProfessorSurveyAnalyticsDto;
import ar.edu.utn.frc.tup.p4.dtos.QuestionDistributionDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveyQuestionTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveyTextQuestionInfoDto;
import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterResponse;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortSurvey;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyAnswer;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyQuestion;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveySection;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.SurveyQuestionType;
import ar.edu.utn.frc.tup.p4.entities.SurveySectionType;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyAnswerRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveySubmissionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortMembershipResolver;
import ar.edu.utn.frc.tup.p4.services.courseParameter.BackofficeParameterCache;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Service calculating evaluation metrics, Net Promoter Score and qualitative summaries.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.GodClass", "PMD.ExcessiveImports"})
public class CohortSurveyAnalyticsService {

    /** Percentage factor (100.0). */
    private static final double PERCENTAGE_FACTOR = 100.0;

    /** Maximum score on NPS 1-10 scale. */
    private static final int NPS_MAX_SCORE = 10;

    /** Minimum score considered a promoter in NPS. */
    private static final int NPS_PROMOTER_THRESHOLD = 9;

    /** Minimum score considered a passive in NPS. */
    private static final int NPS_PASSIVE_THRESHOLD = 7;

    /** Key for anonymity threshold parameter in Backoffice (PAR-18). */
    public static final String PAR_ANONYMITY_THRESHOLD_KEY = "PAR-18";

    /** Favorable option values across standard UTN, importance, and frequency scales. */
    private static final Set<String> FAVORABLE_OPTIONS = Set.of(
            "EXCELENTE", "MUY_BUENO", "E", "MB",
            "MUY_IMPORTANTE", "IMPORTANTE",
            "SIEMPRE", "MUCHAS_VECES",
            "9", "10"
    );

    /** Non-response option values excluded from valid answer denominator. */
    private static final Set<String> NON_ANSWER_OPTIONS = Set.of(
            "NO_CONTESTA", "NO_DESEO_CONTESTAR", "NC", "N/C"
    );

    /** Persistence access for Course Cohorts. */
    private final CourseCohortRepository cohortRepository;

    /** Persistence access for Cohort Surveys. */
    private final CohortSurveyRepository surveyRepository;

    /** Persistence access for Enrollments. */
    private final EnrollmentRepository enrollmentRepository;

    /** Persistence access for Survey Submissions. */
    private final CohortSurveySubmissionRepository submissionRepository;

    /** Persistence access for Survey Answers. */
    private final CohortSurveyAnswerRepository answerRepository;

    /** Persistence access for Cohort Professors. */
    private final CourseCohortProfessorRepository professorRepository;

    /** Resolves the authenticated user's membership in a cohort. */
    private final CohortMembershipResolver membershipResolver;

    /** In-memory cache of Backoffice parameters (optional for isolated tests). */
    private BackofficeParameterCache parameterCache;

    /**
     * Creates the analytics service with required dependencies.
     *
     * @param cohorts cohort persistence
     * @param surveys survey persistence
     * @param enrollments enrollment persistence
     * @param submissions submission persistence
     * @param answers answer persistence
     * @param professors professor persistence
     * @param memberships cohort membership resolver
     */
    public CohortSurveyAnalyticsService(CourseCohortRepository cohorts,
                                        CohortSurveyRepository surveys,
                                        EnrollmentRepository enrollments,
                                        CohortSurveySubmissionRepository submissions,
                                        CohortSurveyAnswerRepository answers,
                                        CourseCohortProfessorRepository professors,
                                        CohortMembershipResolver memberships) {
        this.cohortRepository = cohorts;
        this.surveyRepository = surveys;
        this.enrollmentRepository = enrollments;
        this.submissionRepository = submissions;
        this.answerRepository = answers;
        this.professorRepository = professors;
        this.membershipResolver = memberships;
    }

    /**
     * Injects the optional Backoffice parameter cache.
     *
     * @param cache parameter cache provider
     */
    @Autowired(required = false)
    public void setBackofficeParameterCache(BackofficeParameterCache cache) {
        this.parameterCache = cache;
    }

    /**
     * Calculates general survey analytics, participation rates and NPS for a cohort.
     * Enforces RF-ENC-13: hides metrics and distributions unless the survey is formally
     * closed and has met the anonymity threshold (PAR-18).
     *
     * @param cohortId cohort identifier
     * @return general analytics response
     */
    @Transactional(readOnly = true)
    public GeneralSurveyAnalyticsDto getGeneralAnalytics(UUID cohortId) {
        assertStaffCanRead(cohortId);

        CourseCohort cohort = cohortRepository.findByIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cohort not found"));

        CohortSurvey survey = surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Survey not found for cohort"));

        long totalEligible = enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(
                cohort.getId(), List.of(EnrollmentStatus.VALIDATED));
        long totalSubmissions = submissionRepository.countByCohortSurveyIdAndActiveTrue(survey.getId());

        double participationRate = totalEligible > 0
                ? round((totalSubmissions * PERCENTAGE_FACTOR) / totalEligible)
                : 0.0;

        int minThreshold = resolveAnonymityThreshold(cohortId);
        boolean visible = survey.isClosed() && totalSubmissions >= minThreshold;

        NpsMetricsDto npsMetrics = visible ? calculateNpsMetrics(survey) : null;

        List<QuestionDistributionDto> distributions = visible ? extractGeneralDistributions(survey) : new ArrayList<>();
        List<SurveyTextQuestionInfoDto> textQuestions = extractTextQuestions(survey, visible);

        String subjectName = cohort.getCourseBase() != null ? cohort.getCourseBase().getName() : null;

        return new GeneralSurveyAnalyticsDto()
                .cohortId(cohortId)
                .surveyId(survey.getId())
                .subjectName(subjectName)
                .totalEligibleStudents(totalEligible)
                .totalSubmissionsReceived(totalSubmissions)
                .participationRatePercentage(participationRate)
                .npsMetrics(npsMetrics)
                .questionDistributions(distributions)
                .textQuestions(textQuestions);
    }

    /**
     * Extracts text questions configured for general sections of the survey.
     * Enforces RF-ENC-13: comments count is null unless the survey is formally closed
     * and has met the anonymity threshold (PAR-18).
     *
     * @param survey cohort survey
     * @param visible whether anonymity threshold is met
     * @return list of text questions metadata
     */
    private List<SurveyTextQuestionInfoDto> extractTextQuestions(CohortSurvey survey, boolean visible) {
        List<SurveyTextQuestionInfoDto> textQuestions = new ArrayList<>();
        for (CohortSurveySection section : survey.getSections()) {
            if (!section.isActive() || section.getSectionType() == SurveySectionType.PER_PROFESSOR) {
                continue;
            }
            for (CohortSurveyQuestion question : section.getQuestions()) {
                if (!question.isActive() || question.getQuestionType() != SurveyQuestionType.TEXT) {
                    continue;
                }
                Long count = visible ? answerRepository.countTextAnswersByQuestionId(question.getId()) : null;
                textQuestions.add(new SurveyTextQuestionInfoDto()
                        .questionId(question.getId())
                        .questionText(question.getQuestionText())
                        .orderIndex(question.getOrderIndex())
                        .commentsCount(count));
            }
        }
        return textQuestions;
    }

    /**
     * Extracts aggregated distributions for questions in general sections.
     *
     * @param survey cohort survey
     * @return list of question distributions
     */
    private List<QuestionDistributionDto> extractGeneralDistributions(CohortSurvey survey) {
        List<QuestionDistributionDto> distributions = new ArrayList<>();
        for (CohortSurveySection section : survey.getSections()) {
            if (!section.isActive() || section.getSectionType() == SurveySectionType.PER_PROFESSOR) {
                continue;
            }
            for (CohortSurveyQuestion question : section.getQuestions()) {
                if (!question.isActive() || question.getQuestionType() == SurveyQuestionType.TEXT) {
                    continue;
                }
                distributions.add(calculateQuestionDistribution(question, null));
            }
        }
        return distributions;
    }

    /**
     * Calculates performance evaluation metrics for each professor assigned to the cohort.
     * Enforces RF-ENC-13: hides teacher evaluations unless the survey is formally closed
     * and has met the anonymity threshold (PAR-18).
     *
     * @param cohortId cohort identifier
     * @return professor evaluation breakdown
     */
    @Transactional(readOnly = true)
    public ProfessorSurveyAnalyticsDto getProfessorAnalytics(UUID cohortId) {
        assertStaffCanRead(cohortId);

        CohortSurvey survey = surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Survey not found for cohort"));

        long totalSubmissions = submissionRepository.countByCohortSurveyIdAndActiveTrue(survey.getId());
        int minThreshold = resolveAnonymityThreshold(cohortId);
        boolean visible = survey.isClosed() && totalSubmissions >= minThreshold;

        List<CourseCohortProfessor> professors = professorRepository.findByCourseCohortIdAndActiveTrue(cohortId);

        List<CohortSurveySection> professorSections = survey.getSections().stream()
                .filter(s -> s.isActive() && s.getSectionType() == SurveySectionType.PER_PROFESSOR)
                .toList();

        List<ProfessorEvaluationDto> evaluations = new ArrayList<>();

        if (visible && !professorSections.isEmpty()) {
            for (CourseCohortProfessor prof : professors) {
                evaluations.add(evaluateProfessor(prof, professorSections));
            }
        }

        return new ProfessorSurveyAnalyticsDto()
                .cohortId(cohortId)
                .surveyId(survey.getId())
                .evaluations(evaluations);
    }

    private ProfessorEvaluationDto evaluateProfessor(CourseCohortProfessor prof, List<CohortSurveySection> sections) {
        List<QuestionDistributionDto> questionDtos = new ArrayList<>();
        RatingTally tally = new RatingTally();

        for (CohortSurveySection section : sections) {
            collectSectionRatings(section, prof.getProfessorId(), questionDtos, tally);
        }

        double favorableRate = tally.totalValid > 0
                ? round((tally.favorable * PERCENTAGE_FACTOR) / tally.totalValid)
                : 0.0;

        long totalEvaluations = questionDtos.stream()
                .mapToLong(QuestionDistributionDto::getTotalAnswers)
                .max()
                .orElse(0L);

        return new ProfessorEvaluationDto()
                .professorId(prof.getProfessorId())
                .role(prof.getRole() != null ? prof.getRole().name() : "")
                .institutionalEmail(prof.getInstitutionalEmail())
                .totalEvaluations(totalEvaluations)
                .favorableRatingPercentage(favorableRate)
                .questions(questionDtos);
    }

    private void collectSectionRatings(CohortSurveySection section, UUID professorId,
                                       List<QuestionDistributionDto> questionDtos, RatingTally tally) {
        for (CohortSurveyQuestion question : section.getQuestions()) {
            if (!question.isActive() || question.getQuestionType() == SurveyQuestionType.TEXT) {
                continue;
            }
            QuestionDistributionDto dist = calculateQuestionDistribution(question, professorId);
            questionDtos.add(dist);
            tallyRatings(dist.getOptionCounts(), tally);
        }
    }

    private void tallyRatings(Map<String, Long> optionCounts, RatingTally tally) {
        if (optionCounts == null) {
            return;
        }
        for (Map.Entry<String, Long> entry : optionCounts.entrySet()) {
            String optKey = entry.getKey().toUpperCase(Locale.ROOT);
            if (FAVORABLE_OPTIONS.contains(optKey)) {
                tally.favorable += entry.getValue();
            }
            if (!NON_ANSWER_OPTIONS.contains(optKey)) {
                tally.totalValid += entry.getValue();
            }
        }
    }

    /**
     * Rating accumulator tracking favorable and valid responses.
     */
    private static final class RatingTally {
        /** Number of favorable responses. */
        private long favorable;
        /** Number of valid non-neutral responses. */
        private long totalValid;
    }

    /**
     * Retrieves paginated qualitative feedback comments for a text question.
     * Enforces RF-ENC-04 and RF-ENC-13: comments are completely anonymized without submitted_at
     * timestamps and hidden unless the survey is formally closed and meets the anonymity threshold (PAR-18).
     *
     * @param cohortId cohort identifier
     * @param questionId question identifier (optional, defaults to first text question);
     *                   when supplied it must belong to the cohort's survey
     * @param pageable pagination parameters
     * @return page of anonymous comments, or empty page if privacy threshold is not met
     */
    @Transactional(readOnly = true)
    public Page<CommentItemDto> getQualitativeComments(UUID cohortId, UUID questionId, Pageable pageable) {
        assertStaffCanRead(cohortId);

        CohortSurvey survey = surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Survey not found for cohort"));

        UUID targetQuestionId = questionId;
        if (targetQuestionId != null && !belongsToSurvey(survey, targetQuestionId)) {
            // A question from another cohort must not disclose its comments:
            // answer 404 as any resource unknown inside this survey.
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Question not found for cohort survey");
        }

        long totalSubmissions = submissionRepository.countByCohortSurveyIdAndActiveTrue(survey.getId());
        int minThreshold = resolveAnonymityThreshold(cohortId);
        boolean visible = survey.isClosed() && totalSubmissions >= minThreshold;
        if (!visible) {
            return Page.empty(pageable);
        }
        if (targetQuestionId == null) {
            targetQuestionId = survey.getSections().stream()
                    .filter(s -> s.isActive() && s.getSectionType() != SurveySectionType.PER_PROFESSOR)
                    .flatMap(s -> s.getQuestions().stream())
                    .filter(q -> q.isActive() && q.getQuestionType() == SurveyQuestionType.TEXT)
                    .map(CohortSurveyQuestion::getId)
                    .findFirst()
                    .orElse(null);
        }

        if (targetQuestionId == null) {
            return Page.empty(pageable);
        }

        Page<CohortSurveyAnswer> answers = answerRepository.findTextAnswersByQuestionId(targetQuestionId, pageable);
        return answers.map(a -> new CommentItemDto()
                .questionText(a.getQuestion() != null ? a.getQuestion().getQuestionText() : null)
                .textValue(a.getTextValue()));
    }

    /**
     * Requires teaching staff membership on the cohort for the authenticated
     * caller, mirroring the attendance module: a student-level membership or
     * a caller outside the cohort answers 403 without revealing whether the
     * cohort exists. GESTOR resolves to a management membership inside
     * {@link CohortMembershipResolver}, so it needs no assignment here.
     * ADMIN reads these aggregated, anonymous metrics of any cohort for the
     * backoffice, without a membership that would also open cohort writes.
     *
     * @param cohortId cohort identifier
     */
    private void assertStaffCanRead(UUID cohortId) {
        if (membershipResolver.canReadAnyCohort()) {
            return;
        }
        CohortMembership membership = membershipResolver.getMembership(cohortId);
        if (membership.getRole() == CohortMembershipRole.STUDENT || !membership.isCanRead()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CohortMembershipResolver.FORBIDDEN_MESSAGE);
        }
    }

    /**
     * Checks that a caller-supplied question belongs to an active, non-per-professor
     * section of the cohort's survey and is an active TEXT question.
     *
     * @param survey cohort survey
     * @param questionId question identifier supplied by the caller
     * @return true when the question is an active text question belonging to that survey
     */
    private boolean belongsToSurvey(CohortSurvey survey, UUID questionId) {
        return survey.getSections().stream()
                .filter(section -> section.isActive() && section.getSectionType() != SurveySectionType.PER_PROFESSOR)
                .flatMap(section -> section.getQuestions().stream())
                .anyMatch(question -> question.isActive()
                        && question.getQuestionType() == SurveyQuestionType.TEXT
                        && questionId.equals(question.getId()));
    }

    /**
     * Resolves the minimum sample threshold for displaying survey metrics (PAR-18).
     *
     * @param cohortId owning cohort, used to resolve organization context
     * @return configured threshold value
     */
    private int resolveAnonymityThreshold(UUID cohortId) {
        if (parameterCache == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Course anonymity threshold is not available");
        }
        UUID organizationId = organizationFor(cohortId);
        BackofficeParameterResponse parameter = parameterCache.getEffective(organizationId, PAR_ANONYMITY_THRESHOLD_KEY)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Course anonymity threshold is not configured"));
        Object value = parameter.getValue();
        if (value instanceof Number number && number.doubleValue() == number.intValue() && number.intValue() > 0) {
            return number.intValue();
        }
        if (value instanceof String text) {
            try {
                int threshold = Integer.parseInt(text.trim());
                if (threshold > 0) {
                    return threshold;
                }
            } catch (NumberFormatException ignored) {
                // The missing or invalid configuration is reported below.
            }
        }
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Course anonymity threshold is invalid");
    }

    private UUID organizationFor(UUID cohortId) {
        UUID requestOrganization = OrganizationScope.current();
        if (requestOrganization != null) {
            return requestOrganization;
        }
        CourseCohort cohort = cohortRepository.findUnscopedById(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cohort not found"));
        if (cohort.getOrganizationId() == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Cohort organization is unavailable");
        }
        return cohort.getOrganizationId();
    }

    /**
     * Calculates NPS score, promoter/detractor ratios and frequency distribution.
     *
     * @param survey cohort survey
     * @return NPS metrics, or null if no NPS question exists
     */
    private NpsMetricsDto calculateNpsMetrics(CohortSurvey survey) {
        Optional<CohortSurveyQuestion> npsQuestionOpt = survey.getSections().stream()
                .flatMap(s -> s.getQuestions().stream())
                .filter(q -> q.isActive() && q.getQuestionType() == SurveyQuestionType.SCALE_NPS_1_10)
                .findFirst();

        if (npsQuestionOpt.isEmpty()) {
            return null;
        }

        CohortSurveyQuestion npsQuestion = npsQuestionOpt.get();
        List<CohortSurveyAnswer> answers = answerRepository.findAllByQuestionIdAndActiveTrue(npsQuestion.getId());

        long promoters = 0;
        long passives = 0;
        long detractors = 0;
        Map<String, Long> distribution = new LinkedHashMap<>();
        for (int i = 1; i <= NPS_MAX_SCORE; i++) {
            distribution.put(String.valueOf(i), 0L);
        }

        for (CohortSurveyAnswer answer : answers) {
            Integer score = parseNpsScore(answer);
            if (score == null) {
                continue;
            }

            String scoreKey = String.valueOf(score);
            distribution.put(scoreKey, distribution.get(scoreKey) + 1);

            if (score >= NPS_PROMOTER_THRESHOLD) {
                promoters++;
            } else if (score >= NPS_PASSIVE_THRESHOLD) {
                passives++;
            } else {
                detractors++;
            }
        }

        long total = promoters + passives + detractors;
        double promotersPct = total > 0 ? round((promoters * PERCENTAGE_FACTOR) / total) : 0.0;
        double passivesPct = total > 0 ? round((passives * PERCENTAGE_FACTOR) / total) : 0.0;
        double detractorsPct = total > 0 ? round((detractors * PERCENTAGE_FACTOR) / total) : 0.0;
        double score = round(promotersPct - detractorsPct);

        return new NpsMetricsDto()
                .score(score)
                .promotersCount(promoters)
                .promotersPercentage(promotersPct)
                .passivesCount(passives)
                .passivesPercentage(passivesPct)
                .detractorsCount(detractors)
                .detractorsPercentage(detractorsPct)
                .totalResponses(total)
                .scoreDistribution(distribution);
    }

    private Integer parseNpsScore(CohortSurveyAnswer answer) {
        Integer score = answer.getNumericValue();
        if (score == null && answer.getSelectedOption() != null) {
            try {
                score = Integer.parseInt(answer.getSelectedOption());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        if (score == null || score < 1 || score > NPS_MAX_SCORE) {
            return null;
        }
        return score;
    }

    /**
     * Calculates the option counts and percentages for a single question.
     *
     * @param question survey question
     * @param professorId optional professor filter
     * @return question distribution
     */
    private QuestionDistributionDto calculateQuestionDistribution(CohortSurveyQuestion question, UUID professorId) {
        List<CohortSurveyAnswer> answers = fetchAnswers(question.getId(), professorId);
        Map<String, Long> counts = countAnswerOptions(answers);
        long total = answers.size();

        Map<String, Double> percentages = calculatePercentages(counts, total);
        Double favPct = calculateFavorablePercentage(counts);

        SurveyQuestionTypeDto qTypeDto = question.getQuestionType() != null
                ? SurveyQuestionTypeDto.fromValue(question.getQuestionType().name())
                : null;

        return new QuestionDistributionDto()
                .questionId(question.getId())
                .questionText(question.getQuestionText())
                .questionType(qTypeDto)
                .totalAnswers(total)
                .optionCounts(counts)
                .optionPercentages(percentages)
                .favorablePercentage(favPct);
    }

    private List<CohortSurveyAnswer> fetchAnswers(UUID questionId, UUID professorId) {
        if (professorId != null) {
            return answerRepository.findAllByQuestionIdAndTargetProfessorIdAndActiveTrue(questionId, professorId);
        }
        return answerRepository.findAllByQuestionIdAndActiveTrue(questionId);
    }

    private Map<String, Long> countAnswerOptions(List<CohortSurveyAnswer> answers) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (CohortSurveyAnswer answer : answers) {
            String opt = answer.getSelectedOption();
            if (opt == null && answer.getNumericValue() != null) {
                opt = String.valueOf(answer.getNumericValue());
            }
            if (opt != null && !opt.isBlank()) {
                counts.put(opt, counts.getOrDefault(opt, 0L) + 1);
            }
        }
        return counts;
    }

    private Map<String, Double> calculatePercentages(Map<String, Long> counts, long total) {
        Map<String, Double> percentages = new LinkedHashMap<>();
        for (Map.Entry<String, Long> entry : counts.entrySet()) {
            double pct = total > 0 ? round((entry.getValue() * PERCENTAGE_FACTOR) / total) : 0.0;
            percentages.put(entry.getKey(), pct);
        }
        return percentages;
    }

    private Double calculateFavorablePercentage(Map<String, Long> counts) {
        long favorable = 0;
        long totalValid = 0;
        for (Map.Entry<String, Long> entry : counts.entrySet()) {
            String key = entry.getKey().toUpperCase(Locale.ROOT);
            if (FAVORABLE_OPTIONS.contains(key)) {
                favorable += entry.getValue();
            }
            if (!NON_ANSWER_OPTIONS.contains(key)) {
                totalValid += entry.getValue();
            }
        }
        return totalValid > 0 ? round((favorable * PERCENTAGE_FACTOR) / totalValid) : null;
    }

    /**
     * Rounds double numbers to two decimal places.
     *
     * @param value double value
     * @return rounded value
     */
    private double round(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
