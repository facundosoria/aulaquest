package ar.edu.utn.frc.tup.p4.services.survey;

import ar.edu.utn.frc.tup.p4.entities.CohortSurvey;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyQuestion;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveySection;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplate;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateQuestion;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateSection;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyRepository;
import ar.edu.utn.frc.tup.p4.repositories.SurveyTemplateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;

/**
 * Service responsible for instantiating and freezing an academic evaluation survey
 * when a course cohort transitions to ARCHIVED.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public class CohortSurveyActivationService {

    /** Logger instance. */
    private static final Logger LOG = LoggerFactory.getLogger(CohortSurveyActivationService.class);

    /** Persistence repository for cohort surveys. */
    private final CohortSurveyRepository cohortSurveyRepository;

    /** Persistence repository for survey templates. */
    private final SurveyTemplateRepository surveyTemplateRepository;

    /**
     * Creates the activation service with its dependencies.
     *
     * @param cohortSurveys persistence repository for cohort surveys
     * @param surveyTemplates persistence repository for survey templates
     */
    public CohortSurveyActivationService(CohortSurveyRepository cohortSurveys,
                                         SurveyTemplateRepository surveyTemplates) {
        this.cohortSurveyRepository = cohortSurveys;
        this.surveyTemplateRepository = surveyTemplates;
    }

    /**
     * Activates a frozen survey for the given cohort if a suitable template exists.
     * Idempotent: if a survey is already active for this cohort, returns it without duplicating.
     *
     * @param cohort cohort being archived
     * @param userId user performing the archive operation
     * @return created or existing CohortSurvey, or empty if no active template is configured
     */
    @Transactional
    public Optional<CohortSurvey> activateSurveyForCohort(CourseCohort cohort, UUID userId) {
        Optional<CohortSurvey> existing = cohortSurveyRepository.findByCourseCohortIdAndActiveTrue(cohort.getId());
        if (existing.isPresent()) {
            LOG.info("Survey already exists for cohort {}", cohort.getId());
            return existing;
        }

        SurveyTemplate template = resolveTemplateForCohort(cohort);
        if (template == null) {
            LOG.warn("No active survey template found for cohort {}. Skipping survey creation.", cohort.getId());
            return Optional.empty();
        }

        LocalDateTime now = LocalDateTime.now();
        CohortSurvey cohortSurvey = CohortSurvey.builder()
                .courseCohort(cohort)
                .surveyTemplate(template)
                .title(template.getTitle())
                .description(template.getDescription())
                .archivedAt(now)
                .createdDatetime(now)
                .createdUser(userId)
                .lastUpdatedDatetime(now)
                .lastUpdatedUser(userId)
                .active(true)
                .sections(new ArrayList<>())
                .build();

        for (SurveyTemplateSection tSection : template.getSections()) {
            if (!tSection.isActive()) {
                continue;
            }
            CohortSurveySection cSection = CohortSurveySection.builder()
                    .cohortSurvey(cohortSurvey)
                    .title(tSection.getTitle())
                    .description(tSection.getDescription())
                    .sectionType(tSection.getSectionType())
                    .orderIndex(tSection.getOrderIndex())
                    .createdDatetime(now)
                    .createdUser(userId)
                    .lastUpdatedDatetime(now)
                    .lastUpdatedUser(userId)
                    .active(true)
                    .questions(new ArrayList<>())
                    .build();

            for (SurveyTemplateQuestion tQuestion : tSection.getQuestions()) {
                if (!tQuestion.isActive()) {
                    continue;
                }
                CohortSurveyQuestion cQuestion = CohortSurveyQuestion.builder()
                        .section(cSection)
                        .questionText(tQuestion.getQuestionText())
                        .questionType(tQuestion.getQuestionType())
                        .required(tQuestion.isRequired())
                        .orderIndex(tQuestion.getOrderIndex())
                        .createdDatetime(now)
                        .createdUser(userId)
                        .lastUpdatedDatetime(now)
                        .lastUpdatedUser(userId)
                        .active(true)
                        .build();

                cSection.getQuestions().add(cQuestion);
            }

            cohortSurvey.getSections().add(cSection);
        }

        CohortSurvey saved = cohortSurveyRepository.save(cohortSurvey);
        LOG.info("Academic evaluation survey {} successfully activated for archived cohort {}",
                saved.getId(), cohort.getId());
        return Optional.of(saved);
    }

    /**
     * Resolves the template to be applied to the cohort.
     * Uses the cohort's assigned template if active; falls back to the system default active template.
     *
     * @param cohort cohort to evaluate
     * @return selected template, or null if none available
     */
    private SurveyTemplate resolveTemplateForCohort(CourseCohort cohort) {
        if (cohort.getSurveyTemplate() != null && cohort.getSurveyTemplate().isActive()) {
            return cohort.getSurveyTemplate();
        }
        return surveyTemplateRepository.findBySystemDefaultTrueAndActiveTrue().orElse(null);
    }
}
