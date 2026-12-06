package ar.edu.utn.frc.tup.p4.services.survey;

import ar.edu.utn.frc.tup.p4.dtos.CreateQuestionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateSurveyTemplateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateTemplateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.FormQuestionDto;
import ar.edu.utn.frc.tup.p4.dtos.FormSectionDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveyTemplateResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateQuestionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateSurveyTemplateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateTemplateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.SurveyQuestionType;
import ar.edu.utn.frc.tup.p4.entities.SurveySectionType;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplate;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateQuestion;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateSection;
import ar.edu.utn.frc.tup.p4.mappers.SurveyTemplateMapper;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.SurveyTemplateRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class SurveyTemplateServiceTest {

    @Mock
    private SurveyTemplateRepository templateRepository;

    @Mock
    private SurveyTemplateSectionService sectionService;

    @Mock
    private CourseCohortRepository cohortRepository;

    private SurveyTemplateService templateService;

    private UUID cohortId;
    private UUID templateId;
    private UUID userId;
    private SurveyTemplate template;
    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        templateService = new SurveyTemplateService(
                templateRepository, cohortRepository, sectionService, new SurveyTemplateMapper());

        cohortId = UUID.randomUUID();
        templateId = UUID.randomUUID();
        userId = UUID.randomUUID();

        template = SurveyTemplate.builder()
                .id(templateId)
                .title("UTN Encuesta")
                .systemDefault(false)
                .active(true)
                .sections(new ArrayList<>())
                .build();

        cohort = CourseCohort.builder()
                .id(cohortId)
                .status(CohortStatus.ACTIVE)
                .active(true)
                .build();
    }

    @Test
    void listTemplatesReturnsAllActiveTemplates() {
        when(templateRepository.findAllByActiveTrue()).thenReturn(List.of(template));

        List<SurveyTemplateResponseDto> results = templateService.listTemplates();

        assertEquals(1, results.size());
        assertEquals(templateId, results.getFirst().getId());
    }

    @Test
    void getTemplateByIdReturnsTemplateWhenFound() {
        when(templateRepository.findByIdAndActiveTrue(templateId)).thenReturn(Optional.of(template));

        SurveyTemplateResponseDto result = templateService.getTemplateById(templateId);

        assertNotNull(result);
        assertEquals(templateId, result.getId());
    }

    @Test
    void getTemplateByIdThrowsNotFoundWhenMissing() {
        when(templateRepository.findByIdAndActiveTrue(templateId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> templateService.getTemplateById(templateId));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void createTemplateSuccessfullyCreates() {
        CreateSurveyTemplateRequestDto req = new CreateSurveyTemplateRequestDto()
                .title("Nueva Plantilla")
                .description("Desc");

        when(templateRepository.save(any(SurveyTemplate.class))).thenAnswer(inv -> inv.getArgument(0));

        SurveyTemplateResponseDto created = templateService.createTemplate(req, userId);

        assertNotNull(created);
        assertEquals("Nueva Plantilla", created.getTitle());
        assertFalse(created.getSystemDefault());
        assertTrue(created.getActive());
        verify(templateRepository).save(any(SurveyTemplate.class));
    }

    @Test
    void cloneTemplateSuccessfullyClonesWithSectionsAndQuestions() {
        SurveyTemplateQuestion question = SurveyTemplateQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("¿Pregunta original?")
                .questionType(SurveyQuestionType.SCALE_UTN_STANDARD)
                .required(true)
                .orderIndex(1)
                .active(true)
                .build();

        SurveyTemplateSection section = SurveyTemplateSection.builder()
                .id(UUID.randomUUID())
                .title("Sección original")
                .sectionType(SurveySectionType.GENERAL)
                .orderIndex(1)
                .active(true)
                .questions(new ArrayList<>(List.of(question)))
                .build();

        template.getSections().add(section);

        when(templateRepository.findByIdAndActiveTrue(templateId)).thenReturn(Optional.of(template));
        when(templateRepository.save(any(SurveyTemplate.class))).thenAnswer(inv -> inv.getArgument(0));
        when(sectionService.cloneSection(any(), any(), any(), any())).thenAnswer(inv -> {
            SurveyTemplateSection src = inv.getArgument(0);
            SurveyTemplate cln = inv.getArgument(1);
            return SurveyTemplateSection.builder()
                    .surveyTemplate(cln)
                    .active(true)
                    .title(src.getTitle())
                    .questions(new ArrayList<>(src.getQuestions()))
                    .build();
        });

        SurveyTemplateResponseDto cloned = templateService.cloneTemplate(templateId, userId);

        assertNotNull(cloned);
        assertEquals("Copia de UTN Encuesta", cloned.getTitle());
        assertFalse(cloned.getSystemDefault());
        assertEquals(1, cloned.getSections().size());
        FormSectionDto clonedSection = cloned.getSections().get(0);
        assertEquals("Sección original", clonedSection.getTitle());
        assertEquals(1, clonedSection.getQuestions().size());
        assertEquals("¿Pregunta original?", clonedSection.getQuestions().get(0).getQuestionText());
    }

    @Test
    void updateTemplateSuccessfullyUpdates() {
        when(templateRepository.findByIdAndActiveTrue(templateId)).thenReturn(Optional.of(template));
        when(templateRepository.save(any(SurveyTemplate.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateSurveyTemplateRequestDto req = new UpdateSurveyTemplateRequestDto()
                .title("Título Nuevo")
                .description("Desc Nueva");

        SurveyTemplateResponseDto updated = templateService.updateTemplate(templateId, req, userId);

        assertEquals("Título Nuevo", updated.getTitle());
        assertEquals("Desc Nueva", updated.getDescription());
        assertEquals(userId, template.getLastUpdatedUser());
    }

    @Test
    void updateTemplateThrowsConflictIfSystemDefault() {
        template.setSystemDefault(true);
        when(templateRepository.findByIdAndActiveTrue(templateId)).thenReturn(Optional.of(template));

        UpdateSurveyTemplateRequestDto req = new UpdateSurveyTemplateRequestDto()
                .title("Modificar Default");

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> templateService.updateTemplate(templateId, req, userId));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void deleteTemplateThrowsConflictIfSystemDefault() {
        template.setSystemDefault(true);
        when(templateRepository.findByIdAndActiveTrue(templateId)).thenReturn(Optional.of(template));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> templateService.deleteTemplate(templateId, userId));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void deleteTemplateSuccessfullyDeactivates() {
        when(templateRepository.findByIdAndActiveTrue(templateId)).thenReturn(Optional.of(template));
        when(templateRepository.save(any(SurveyTemplate.class))).thenAnswer(inv -> inv.getArgument(0));

        templateService.deleteTemplate(templateId, userId);

        assertFalse(template.isActive());
        assertEquals(userId, template.getLastUpdatedUser());
    }

    @Test
    void addSectionDelegatesToSectionService() {
        CreateTemplateSectionRequestDto req = new CreateTemplateSectionRequestDto().title("Sección 1");
        SurveyTemplateSection mockSection = SurveyTemplateSection.builder().id(UUID.randomUUID()).build();
        when(sectionService.addSection(templateId, req, userId)).thenReturn(mockSection);

        FormSectionDto result = templateService.addSection(templateId, req, userId);
        assertEquals(mockSection.getId(), result.getSectionId());
        verify(sectionService).addSection(templateId, req, userId);
    }

    @Test
    void updateSectionDelegatesToSectionService() {
        UUID sectionId = UUID.randomUUID();
        UpdateTemplateSectionRequestDto req = new UpdateTemplateSectionRequestDto().title("Sección 1 Mod");
        SurveyTemplateSection mockSection = SurveyTemplateSection.builder().id(sectionId).build();
        when(sectionService.updateSection(templateId, sectionId, req, userId)).thenReturn(mockSection);

        FormSectionDto result = templateService.updateSection(templateId, sectionId, req, userId);
        assertEquals(sectionId, result.getSectionId());
        verify(sectionService).updateSection(templateId, sectionId, req, userId);
    }

    @Test
    void deleteSectionDelegatesToSectionService() {
        UUID sectionId = UUID.randomUUID();
        templateService.deleteSection(templateId, sectionId, userId);
        verify(sectionService).deleteSection(templateId, sectionId, userId);
    }

    @Test
    void addQuestionDelegatesToSectionService() {
        UUID sectionId = UUID.randomUUID();
        CreateQuestionRequestDto req = new CreateQuestionRequestDto().questionText("Pregunta?");
        SurveyTemplateQuestion mockQ = SurveyTemplateQuestion.builder().id(UUID.randomUUID()).build();
        when(sectionService.addQuestion(templateId, sectionId, req, userId)).thenReturn(mockQ);

        FormQuestionDto result = templateService.addQuestion(templateId, sectionId, req, userId);
        assertEquals(mockQ.getId(), result.getQuestionId());
        verify(sectionService).addQuestion(templateId, sectionId, req, userId);
    }

    @Test
    void updateQuestionDelegatesToSectionService() {
        UUID sectionId = UUID.randomUUID();
        UUID questionId = UUID.randomUUID();
        UpdateQuestionRequestDto req = new UpdateQuestionRequestDto().questionText("Pregunta Mod?");
        SurveyTemplateQuestion mockQ = SurveyTemplateQuestion.builder().id(questionId).build();
        when(sectionService.updateQuestion(templateId, sectionId, questionId, req, userId)).thenReturn(mockQ);

        FormQuestionDto result = templateService.updateQuestion(templateId, sectionId, questionId, req, userId);
        assertEquals(questionId, result.getQuestionId());
        verify(sectionService).updateQuestion(templateId, sectionId, questionId, req, userId);
    }

    @Test
    void deleteQuestionDelegatesToSectionService() {
        UUID sectionId = UUID.randomUUID();
        UUID questionId = UUID.randomUUID();
        templateService.deleteQuestion(templateId, sectionId, questionId, userId);
        verify(sectionService).deleteQuestion(templateId, sectionId, questionId, userId);
    }

    @Test
    void assignTemplateToCohortSuccessfullyAssigns() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(templateRepository.findByIdAndActiveTrue(templateId)).thenReturn(Optional.of(template));
        when(cohortRepository.save(any(CourseCohort.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CourseCohort updated = templateService.assignTemplateToCohort(cohortId, templateId, userId);

        assertNotNull(updated);
        assertEquals(template, updated.getSurveyTemplate());
        assertEquals(userId, updated.getLastUpdatedUser());
        verify(cohortRepository).save(cohort);
    }

    @Test
    void assignTemplateToCohortThrowsNotFoundWhenCohortMissing() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> templateService.assignTemplateToCohort(cohortId, templateId, userId));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void assignTemplateToCohortThrowsConflictWhenCohortIsArchived() {
        cohort.setStatus(CohortStatus.ARCHIVED);
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> templateService.assignTemplateToCohort(cohortId, templateId, userId));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void assignTemplateToCohortThrowsNotFoundWhenTemplateMissing() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(templateRepository.findByIdAndActiveTrue(templateId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> templateService.assignTemplateToCohort(cohortId, templateId, userId));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void getDefaultOrAssignedTemplateReturnsAssignedTemplateWhenPresentAndActive() {
        cohort.setSurveyTemplate(template);
        SurveyTemplate result = templateService.getDefaultOrAssignedTemplate(cohort);
        assertEquals(template, result);
    }

    @Test
    void getDefaultOrAssignedTemplateReturnsSystemDefaultWhenNoAssignedTemplate() {
        cohort.setSurveyTemplate(null);
        SurveyTemplate defaultTemplate = SurveyTemplate.builder().systemDefault(true).active(true).build();
        when(templateRepository.findBySystemDefaultTrueAndActiveTrue()).thenReturn(Optional.of(defaultTemplate));

        SurveyTemplate result = templateService.getDefaultOrAssignedTemplate(cohort);
        assertEquals(defaultTemplate, result);
    }

    @Test
    void getDefaultOrAssignedTemplateThrowsInternalServerErrorWhenSystemDefaultNotFound() {
        cohort.setSurveyTemplate(null);
        when(templateRepository.findBySystemDefaultTrueAndActiveTrue()).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> templateService.getDefaultOrAssignedTemplate(cohort));
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, ex.getStatusCode());
    }

    @Test
    void cloneTemplateClampsTitleWhenExceedsMaxLength() {
        template.setTitle("A".repeat(250));
        when(templateRepository.findByIdAndActiveTrue(templateId)).thenReturn(Optional.of(template));
        when(templateRepository.save(any(SurveyTemplate.class))).thenAnswer(inv -> inv.getArgument(0));

        SurveyTemplateResponseDto cloned = templateService.cloneTemplate(templateId, userId);
        assertNotNull(cloned);
        assertEquals(SurveyTemplateService.MAX_TITLE_LENGTH, cloned.getTitle().length());
        assertTrue(cloned.getTitle().startsWith("Copia de "));
    }

    @Test
    void deleteTemplateDeactivatesSectionsAndQuestionsRecursively() {
        SurveyTemplateQuestion question = new SurveyTemplateQuestion();
        question.setActive(true);

        SurveyTemplateSection section = new SurveyTemplateSection();
        section.setActive(true);
        section.setQuestions(List.of(question));

        template.setSections(List.of(section));
        when(templateRepository.findByIdAndActiveTrue(templateId)).thenReturn(Optional.of(template));

        templateService.deleteTemplate(templateId, userId);

        assertFalse(template.isActive());
        assertFalse(section.isActive());
        assertFalse(question.isActive());
        verify(templateRepository).save(template);
    }

    @Test
    void assertNotSystemDefaultHandlesNullSafely() {
        templateService.assertNotSystemDefault(null);
    }
}
