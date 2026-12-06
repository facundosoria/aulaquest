package ar.edu.utn.frc.tup.p4.services.survey;

import ar.edu.utn.frc.tup.p4.dtos.CreateQuestionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateTemplateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveyQuestionTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveySectionTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateQuestionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateTemplateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.entities.SurveyQuestionType;
import ar.edu.utn.frc.tup.p4.entities.SurveySectionType;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplate;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateQuestion;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateSection;
import ar.edu.utn.frc.tup.p4.repositories.SurveyTemplateQuestionRepository;
import ar.edu.utn.frc.tup.p4.repositories.SurveyTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.SurveyTemplateSectionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class SurveyTemplateSectionServiceTest {

    @Mock
    private SurveyTemplateRepository templateRepository;

    @Mock
    private SurveyTemplateSectionRepository sectionRepository;

    @Mock
    private SurveyTemplateQuestionRepository questionRepository;

    private SurveyTemplateSectionService sectionService;

    private UUID templateId;
    private UUID sectionId;
    private UUID questionId;
    private UUID userId;
    private SurveyTemplate template;
    private SurveyTemplateSection section;
    private SurveyTemplateQuestion question;

    @BeforeEach
    void setUp() {
        sectionService = new SurveyTemplateSectionService(
                templateRepository, sectionRepository, questionRepository);

        templateId = UUID.randomUUID();
        sectionId = UUID.randomUUID();
        questionId = UUID.randomUUID();
        userId = UUID.randomUUID();

        template = SurveyTemplate.builder()
                .id(templateId)
                .title("Plantilla Base")
                .systemDefault(false)
                .active(true)
                .sections(new ArrayList<>())
                .build();

        section = SurveyTemplateSection.builder()
                .id(sectionId)
                .surveyTemplate(template)
                .title("Sección 1")
                .description("Desc")
                .sectionType(SurveySectionType.GENERAL)
                .orderIndex(1)
                .active(true)
                .questions(new ArrayList<>())
                .build();

        question = SurveyTemplateQuestion.builder()
                .id(questionId)
                .section(section)
                .questionText("¿Pregunta 1?")
                .questionType(SurveyQuestionType.SCALE_UTN_STANDARD)
                .required(true)
                .orderIndex(1)
                .active(true)
                .build();

        section.getQuestions().add(question);
        template.getSections().add(section);
    }

    @Test
    void addSectionSuccessfullyAdds() {
        when(templateRepository.findByIdAndActiveTrue(templateId)).thenReturn(Optional.of(template));
        when(sectionRepository.save(any(SurveyTemplateSection.class))).thenAnswer(inv -> inv.getArgument(0));

        CreateTemplateSectionRequestDto req = new CreateTemplateSectionRequestDto()
                .title("Nueva Sección")
                .description("Instrucciones")
                .sectionType(SurveySectionTypeDto.GENERAL)
                .orderIndex(2);

        SurveyTemplateSection created = sectionService.addSection(templateId, req, userId);

        assertNotNull(created);
        assertEquals("Nueva Sección", created.getTitle());
        assertEquals(template, created.getSurveyTemplate());
        verify(sectionRepository).save(any(SurveyTemplateSection.class));
    }

    @Test
    void addSectionThrowsConflictWhenTemplateIsSystemDefault() {
        template.setSystemDefault(true);
        when(templateRepository.findByIdAndActiveTrue(templateId)).thenReturn(Optional.of(template));

        CreateTemplateSectionRequestDto req = new CreateTemplateSectionRequestDto().title("Sección");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> sectionService.addSection(templateId, req, userId));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void updateSectionSuccessfullyUpdates() {
        when(sectionRepository.findByIdAndSurveyTemplateIdAndActiveTrue(sectionId, templateId))
                .thenReturn(Optional.of(section));
        when(sectionRepository.save(any(SurveyTemplateSection.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateTemplateSectionRequestDto req = new UpdateTemplateSectionRequestDto()
                .title("Sección Modificada")
                .description("Desc mod")
                .sectionType(SurveySectionTypeDto.PER_PROFESSOR)
                .orderIndex(3);

        SurveyTemplateSection updated = sectionService.updateSection(templateId, sectionId, req, userId);

        assertEquals("Sección Modificada", updated.getTitle());
        assertEquals(SurveySectionType.PER_PROFESSOR, updated.getSectionType());
        assertEquals(3, updated.getOrderIndex());
    }

    @Test
    void updateSectionThrowsNotFoundWhenSectionMissing() {
        when(sectionRepository.findByIdAndSurveyTemplateIdAndActiveTrue(sectionId, templateId))
                .thenReturn(Optional.empty());

        UpdateTemplateSectionRequestDto req = new UpdateTemplateSectionRequestDto().title("Mod");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> sectionService.updateSection(templateId, sectionId, req, userId));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void deleteSectionSuccessfullyDeactivates() {
        when(sectionRepository.findByIdAndSurveyTemplateIdAndActiveTrue(sectionId, templateId))
                .thenReturn(Optional.of(section));
        when(sectionRepository.save(any(SurveyTemplateSection.class))).thenAnswer(inv -> inv.getArgument(0));

        sectionService.deleteSection(templateId, sectionId, userId);

        assertFalse(section.isActive());
        assertEquals(userId, section.getLastUpdatedUser());
    }

    @Test
    void addQuestionSuccessfullyAdds() {
        when(sectionRepository.findByIdAndSurveyTemplateIdAndActiveTrue(sectionId, templateId))
                .thenReturn(Optional.of(section));
        when(questionRepository.save(any(SurveyTemplateQuestion.class))).thenAnswer(inv -> inv.getArgument(0));

        CreateQuestionRequestDto req = new CreateQuestionRequestDto()
                .questionText("¿Nueva pregunta?")
                .questionType(SurveyQuestionTypeDto.SCALE_NPS_1_10)
                .required(false)
                .orderIndex(2);

        SurveyTemplateQuestion created = sectionService.addQuestion(templateId, sectionId, req, userId);

        assertNotNull(created);
        assertEquals("¿Nueva pregunta?", created.getQuestionText());
        assertEquals(SurveyQuestionType.SCALE_NPS_1_10, created.getQuestionType());
        assertFalse(created.isRequired());
        assertEquals(section, created.getSection());
    }

    @Test
    void updateQuestionSuccessfullyUpdates() {
        when(questionRepository.findByIdAndSectionIdAndActiveTrue(questionId, sectionId))
                .thenReturn(Optional.of(question));
        when(questionRepository.save(any(SurveyTemplateQuestion.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateQuestionRequestDto req = new UpdateQuestionRequestDto()
                .questionText("¿Pregunta modificada?")
                .questionType(SurveyQuestionTypeDto.TEXT)
                .required(false)
                .orderIndex(5);

        SurveyTemplateQuestion updated = sectionService.updateQuestion(templateId, sectionId, questionId, req, userId);

        assertEquals("¿Pregunta modificada?", updated.getQuestionText());
        assertEquals(SurveyQuestionType.TEXT, updated.getQuestionType());
        assertFalse(updated.isRequired());
        assertEquals(5, updated.getOrderIndex());
    }

    @Test
    void updateQuestionThrowsNotFoundWhenQuestionMissing() {
        when(questionRepository.findByIdAndSectionIdAndActiveTrue(questionId, sectionId))
                .thenReturn(Optional.empty());

        UpdateQuestionRequestDto req = new UpdateQuestionRequestDto().questionText("Pregunta");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> sectionService.updateQuestion(templateId, sectionId, questionId, req, userId));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void deleteQuestionSuccessfullyDeactivates() {
        when(questionRepository.findByIdAndSectionIdAndActiveTrue(questionId, sectionId))
                .thenReturn(Optional.of(question));
        when(questionRepository.save(any(SurveyTemplateQuestion.class))).thenAnswer(inv -> inv.getArgument(0));

        sectionService.deleteQuestion(templateId, sectionId, questionId, userId);

        assertFalse(question.isActive());
        assertEquals(userId, question.getLastUpdatedUser());
    }

    @Test
    void updateQuestionThrowsNotFoundWhenQuestionDoesNotBelongToTemplate() {
        UUID otherTemplateId = UUID.randomUUID();
        when(questionRepository.findByIdAndSectionIdAndActiveTrue(questionId, sectionId))
                .thenReturn(Optional.of(question));

        UpdateQuestionRequestDto req = new UpdateQuestionRequestDto().questionText("Pregunta");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> sectionService.updateQuestion(otherTemplateId, sectionId, questionId, req, userId));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void deleteQuestionThrowsNotFoundWhenQuestionDoesNotBelongToTemplate() {
        UUID otherTemplateId = UUID.randomUUID();
        when(questionRepository.findByIdAndSectionIdAndActiveTrue(questionId, sectionId))
                .thenReturn(Optional.of(question));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> sectionService.deleteQuestion(otherTemplateId, sectionId, questionId, userId));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void addSectionThrowsNotFoundWhenTemplateMissing() {
        when(templateRepository.findByIdAndActiveTrue(templateId)).thenReturn(Optional.empty());

        CreateTemplateSectionRequestDto req = new CreateTemplateSectionRequestDto().title("Sección");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> sectionService.addSection(templateId, req, userId));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void updateSectionThrowsConflictWhenTemplateIsSystemDefault() {
        template.setSystemDefault(true);
        when(sectionRepository.findByIdAndSurveyTemplateIdAndActiveTrue(sectionId, templateId))
                .thenReturn(Optional.of(section));

        UpdateTemplateSectionRequestDto req = new UpdateTemplateSectionRequestDto().title("Mod");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> sectionService.updateSection(templateId, sectionId, req, userId));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void deleteSectionThrowsNotFoundWhenSectionMissing() {
        when(sectionRepository.findByIdAndSurveyTemplateIdAndActiveTrue(sectionId, templateId))
                .thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> sectionService.deleteSection(templateId, sectionId, userId));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void deleteSectionThrowsConflictWhenTemplateIsSystemDefault() {
        template.setSystemDefault(true);
        when(sectionRepository.findByIdAndSurveyTemplateIdAndActiveTrue(sectionId, templateId))
                .thenReturn(Optional.of(section));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> sectionService.deleteSection(templateId, sectionId, userId));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void addQuestionThrowsNotFoundWhenSectionMissing() {
        when(sectionRepository.findByIdAndSurveyTemplateIdAndActiveTrue(sectionId, templateId))
                .thenReturn(Optional.empty());

        CreateQuestionRequestDto req = new CreateQuestionRequestDto().questionText("Pregunta");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> sectionService.addQuestion(templateId, sectionId, req, userId));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void addQuestionThrowsConflictWhenTemplateIsSystemDefault() {
        template.setSystemDefault(true);
        when(sectionRepository.findByIdAndSurveyTemplateIdAndActiveTrue(sectionId, templateId))
                .thenReturn(Optional.of(section));

        CreateQuestionRequestDto req = new CreateQuestionRequestDto().questionText("Pregunta");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> sectionService.addQuestion(templateId, sectionId, req, userId));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void updateQuestionThrowsConflictWhenTemplateIsSystemDefault() {
        template.setSystemDefault(true);
        when(questionRepository.findByIdAndSectionIdAndActiveTrue(questionId, sectionId))
                .thenReturn(Optional.of(question));

        UpdateQuestionRequestDto req = new UpdateQuestionRequestDto().questionText("Pregunta");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> sectionService.updateQuestion(templateId, sectionId, questionId, req, userId));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void deleteQuestionThrowsConflictWhenTemplateIsSystemDefault() {
        template.setSystemDefault(true);
        when(questionRepository.findByIdAndSectionIdAndActiveTrue(questionId, sectionId))
                .thenReturn(Optional.of(question));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> sectionService.deleteQuestion(templateId, sectionId, questionId, userId));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void deleteQuestionThrowsNotFoundWhenQuestionMissing() {
        when(questionRepository.findByIdAndSectionIdAndActiveTrue(questionId, sectionId))
                .thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> sectionService.deleteQuestion(templateId, sectionId, questionId, userId));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void cloneSectionSuccessfullyClonesSectionAndActiveQuestions() {
        SurveyTemplateQuestion inactiveQuestion = SurveyTemplateQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Inactiva")
                .active(false)
                .build();
        section.getQuestions().add(inactiveQuestion);

        SurveyTemplate targetClone = SurveyTemplate.builder()
                .id(UUID.randomUUID())
                .title("Copia")
                .build();

        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        SurveyTemplateSection cloned = sectionService.cloneSection(section, targetClone, userId, now);

        assertNotNull(cloned);
        assertEquals(targetClone, cloned.getSurveyTemplate());
        assertEquals("Sección 1", cloned.getTitle());
        assertEquals(1, cloned.getQuestions().size());
        assertEquals("¿Pregunta 1?", cloned.getQuestions().get(0).getQuestionText());
    }
}
