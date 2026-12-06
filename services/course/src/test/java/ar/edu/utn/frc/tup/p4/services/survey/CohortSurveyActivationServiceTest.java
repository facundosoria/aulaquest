package ar.edu.utn.frc.tup.p4.services.survey;

import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortSurvey;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.SurveyQuestionType;
import ar.edu.utn.frc.tup.p4.entities.SurveySectionType;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplate;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateQuestion;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateSection;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyRepository;
import ar.edu.utn.frc.tup.p4.repositories.SurveyTemplateRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for CohortSurveyActivationService.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class CohortSurveyActivationServiceTest {

    @Mock
    private CohortSurveyRepository cohortSurveyRepository;

    @Mock
    private SurveyTemplateRepository surveyTemplateRepository;

    private CohortSurveyActivationService activationService;

    private UUID cohortId;
    private UUID userId;
    private CourseCohort cohort;
    private SurveyTemplate defaultTemplate;

    @BeforeEach
    void setUp() {
        activationService = new CohortSurveyActivationService(cohortSurveyRepository, surveyTemplateRepository);

        cohortId = UUID.randomUUID();
        userId = UUID.randomUUID();

        cohort = CourseCohort.builder()
                .id(cohortId)
                .status(CohortStatus.ARCHIVED)
                .active(true)
                .build();

        SurveyTemplateQuestion question = SurveyTemplateQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Desarrollo general de la materia")
                .questionType(SurveyQuestionType.SCALE_UTN_STANDARD)
                .required(true)
                .active(true)
                .build();

        SurveyTemplateSection section = SurveyTemplateSection.builder()
                .id(UUID.randomUUID())
                .title("1. Asignatura")
                .sectionType(SurveySectionType.GENERAL)
                .active(true)
                .questions(List.of(question))
                .build();

        defaultTemplate = SurveyTemplate.builder()
                .id(UUID.randomUUID())
                .title("Encuesta Oficial UTN")
                .description("Evaluación institucional")
                .systemDefault(true)
                .active(true)
                .sections(new ArrayList<>(List.of(section)))
                .build();
    }

    @Test
    void activateSurveyForCohortCreatesFrozenSurveyFromDefaultTemplate() {
        when(cohortSurveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());
        when(surveyTemplateRepository.findBySystemDefaultTrueAndActiveTrue()).thenReturn(Optional.of(defaultTemplate));
        when(cohortSurveyRepository.save(any(CohortSurvey.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Optional<CohortSurvey> result = activationService.activateSurveyForCohort(cohort, userId);

        assertTrue(result.isPresent());
        CohortSurvey created = result.get();
        assertEquals("Encuesta Oficial UTN", created.getTitle());
        assertEquals("Evaluación institucional", created.getDescription());
        assertEquals(1, created.getSections().size());
        assertEquals("1. Asignatura", created.getSections().get(0).getTitle());
        assertEquals(1, created.getSections().get(0).getQuestions().size());
        assertEquals("Desarrollo general de la materia",
                created.getSections().get(0).getQuestions().get(0).getQuestionText());

        ArgumentCaptor<CohortSurvey> captor = ArgumentCaptor.forClass(CohortSurvey.class);
        verify(cohortSurveyRepository).save(captor.capture());
        assertNotNull(captor.getValue());
    }

    @Test
    void activateSurveyForCohortReturnsExistingWhenAlreadyActive() {
        CohortSurvey existing = CohortSurvey.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .title("Encuesta Existente")
                .active(true)
                .build();

        when(cohortSurveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(existing));

        Optional<CohortSurvey> result = activationService.activateSurveyForCohort(cohort, userId);

        assertTrue(result.isPresent());
        assertEquals(existing.getId(), result.get().getId());
    }

    @Test
    void activateSurveyForCohortUsesCustomTemplateWhenConfigured() {
        SurveyTemplate customTemplate = SurveyTemplate.builder()
                .id(UUID.randomUUID())
                .title("Encuesta Personalizada")
                .systemDefault(false)
                .active(true)
                .sections(new ArrayList<>())
                .build();
        cohort.setSurveyTemplate(customTemplate);

        when(cohortSurveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());
        when(cohortSurveyRepository.save(any(CohortSurvey.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Optional<CohortSurvey> result = activationService.activateSurveyForCohort(cohort, userId);

        assertTrue(result.isPresent());
        assertEquals("Encuesta Personalizada", result.get().getTitle());
        assertEquals(customTemplate, result.get().getSurveyTemplate());
    }

    @Test
    void activateSurveyForCohortReturnsEmptyWhenNoTemplateAvailable() {
        when(cohortSurveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());
        when(surveyTemplateRepository.findBySystemDefaultTrueAndActiveTrue()).thenReturn(Optional.empty());

        Optional<CohortSurvey> result = activationService.activateSurveyForCohort(cohort, userId);

        assertTrue(result.isEmpty());
    }
}
