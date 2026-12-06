package ar.edu.utn.frc.tup.p4.services.survey;

import ar.edu.utn.frc.tup.p4.dtos.CreateQuestionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateTemplateSectionRequestDto;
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
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.UUID;

/**
 * Service managing survey template sections and questions CRUD operations.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public class SurveyTemplateSectionService {

    /** Error message when attempting to modify or delete system default template. */
    public static final String CANNOT_ALTER_DEFAULT_MSG =
            "Cannot modify or delete the system default survey template";

    /** Persistence access for survey templates. */
    private final SurveyTemplateRepository templateRepository;

    /** Persistence access for template sections. */
    private final SurveyTemplateSectionRepository sectionRepository;

    /** Persistence access for template questions. */
    private final SurveyTemplateQuestionRepository questionRepository;

    /**
     * Creates the template section service with its dependencies.
     *
     * @param templates template persistence
     * @param sections section persistence
     * @param questions question persistence
     */
    public SurveyTemplateSectionService(SurveyTemplateRepository templates,
                                        SurveyTemplateSectionRepository sections,
                                        SurveyTemplateQuestionRepository questions) {
        this.templateRepository = templates;
        this.sectionRepository = sections;
        this.questionRepository = questions;
    }

    /**
     * Adds a section to an existing survey template.
     *
     * @param templateId template identifier
     * @param request section payload
     * @param userId user adding the section
     * @return created SurveyTemplateSection
     */
    @Transactional
    public SurveyTemplateSection addSection(UUID templateId, CreateTemplateSectionRequestDto request, UUID userId) {
        SurveyTemplate template = templateRepository.findByIdAndActiveTrue(templateId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Survey template not found"));
        assertNotSystemDefault(template);

        LocalDateTime now = LocalDateTime.now();
        int orderIndex = request.getOrderIndex() != null
                ? request.getOrderIndex()
                : (template.getSections() != null ? template.getSections().size() + 1 : 1);

        SurveyTemplateSection section = buildSectionEntity(request, template, orderIndex, userId, now);
        return sectionRepository.save(section);
    }

    /**
     * Updates an existing section in a template.
     *
     * @param templateId template identifier
     * @param sectionId section identifier
     * @param request update payload
     * @param userId user performing the update
     * @return updated SurveyTemplateSection
     */
    @Transactional
    public SurveyTemplateSection updateSection(UUID templateId, UUID sectionId,
                                               UpdateTemplateSectionRequestDto request, UUID userId) {
        SurveyTemplateSection section = sectionRepository
                .findByIdAndSurveyTemplateIdAndActiveTrue(sectionId, templateId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Template section not found"));
        assertNotSystemDefault(section.getSurveyTemplate());

        section.setTitle(request.getTitle());
        section.setDescription(request.getDescription());
        if (request.getSectionType() != null) {
            section.setSectionType(SurveySectionType.valueOf(request.getSectionType().getValue()));
        }
        if (request.getOrderIndex() != null) {
            section.setOrderIndex(request.getOrderIndex());
        }
        section.setLastUpdatedUser(userId);
        section.setLastUpdatedDatetime(LocalDateTime.now());
        return sectionRepository.save(section);
    }

    /**
     * Logically deletes a section and its questions.
     *
     * @param templateId template identifier
     * @param sectionId section identifier
     * @param userId user performing the deletion
     */
    @Transactional
    public void deleteSection(UUID templateId, UUID sectionId, UUID userId) {
        SurveyTemplateSection section = sectionRepository
                .findByIdAndSurveyTemplateIdAndActiveTrue(sectionId, templateId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Template section not found"));
        assertNotSystemDefault(section.getSurveyTemplate());

        LocalDateTime now = LocalDateTime.now();
        section.setActive(false);
        section.setLastUpdatedUser(userId);
        section.setLastUpdatedDatetime(now);

        if (section.getQuestions() != null) {
            for (SurveyTemplateQuestion question : section.getQuestions()) {
                question.setActive(false);
                question.setLastUpdatedUser(userId);
                question.setLastUpdatedDatetime(now);
            }
        }
        sectionRepository.save(section);
    }

    /**
     * Adds a question to a template section.
     *
     * @param templateId template identifier
     * @param sectionId section identifier
     * @param request question payload
     * @param userId user adding the question
     * @return created SurveyTemplateQuestion
     */
    @Transactional
    public SurveyTemplateQuestion addQuestion(UUID templateId, UUID sectionId,
                                              CreateQuestionRequestDto request, UUID userId) {
        SurveyTemplateSection section = sectionRepository
                .findByIdAndSurveyTemplateIdAndActiveTrue(sectionId, templateId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Template section not found"));
        assertNotSystemDefault(section.getSurveyTemplate());

        LocalDateTime now = LocalDateTime.now();
        int orderIndex = request.getOrderIndex() != null
                ? request.getOrderIndex()
                : (section.getQuestions() != null ? section.getQuestions().size() + 1 : 1);

        SurveyQuestionType qType = request.getQuestionType() != null
                ? SurveyQuestionType.valueOf(request.getQuestionType().getValue())
                : SurveyQuestionType.SCALE_UTN_STANDARD;

        SurveyTemplateQuestion question = SurveyTemplateQuestion.builder()
                .section(section)
                .questionText(request.getQuestionText())
                .questionType(qType)
                .required(request.getRequired() == null || request.getRequired())
                .orderIndex(orderIndex)
                .active(true)
                .createdUser(userId)
                .createdDatetime(now)
                .lastUpdatedUser(userId)
                .lastUpdatedDatetime(now)
                .build();

        return questionRepository.save(question);
    }

    /**
     * Updates an existing question in a template section.
     *
     * @param templateId template identifier
     * @param sectionId section identifier
     * @param questionId question identifier
     * @param request update payload
     * @param userId user performing the update
     * @return updated SurveyTemplateQuestion
     */
    @Transactional
    public SurveyTemplateQuestion updateQuestion(UUID templateId, UUID sectionId, UUID questionId,
                                                 UpdateQuestionRequestDto request, UUID userId) {
        SurveyTemplateQuestion question = questionRepository
                .findByIdAndSectionIdAndActiveTrue(questionId, sectionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Template question not found"));

        if (!question.getSection().getSurveyTemplate().getId().equals(templateId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Question does not belong to specified template");
        }
        assertNotSystemDefault(question.getSection().getSurveyTemplate());

        question.setQuestionText(request.getQuestionText());
        if (request.getQuestionType() != null) {
            question.setQuestionType(SurveyQuestionType.valueOf(request.getQuestionType().getValue()));
        }
        if (request.getRequired() != null) {
            question.setRequired(request.getRequired());
        }
        if (request.getOrderIndex() != null) {
            question.setOrderIndex(request.getOrderIndex());
        }
        question.setLastUpdatedUser(userId);
        question.setLastUpdatedDatetime(LocalDateTime.now());
        return questionRepository.save(question);
    }

    /**
     * Logically deletes a question from a template section.
     *
     * @param templateId template identifier
     * @param sectionId section identifier
     * @param questionId question identifier
     * @param userId user performing the deletion
     */
    @Transactional
    public void deleteQuestion(UUID templateId, UUID sectionId, UUID questionId, UUID userId) {
        SurveyTemplateQuestion question = questionRepository
                .findByIdAndSectionIdAndActiveTrue(questionId, sectionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Template question not found"));

        if (!question.getSection().getSurveyTemplate().getId().equals(templateId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Question does not belong to specified template");
        }
        assertNotSystemDefault(question.getSection().getSurveyTemplate());

        question.setActive(false);
        question.setLastUpdatedUser(userId);
        question.setLastUpdatedDatetime(LocalDateTime.now());
        questionRepository.save(question);
    }

    /**
     * Builds a SurveyTemplateSection entity from DTO.
     *
     * @param secDto section DTO
     * @param template owning template
     * @param orderIndex index
     * @param userId creator
     * @param now timestamp
     * @return constructed section entity
     */
    public SurveyTemplateSection buildSectionEntity(CreateTemplateSectionRequestDto secDto,
                                                    SurveyTemplate template,
                                                    int orderIndex,
                                                    UUID userId,
                                                    LocalDateTime now) {
        SurveySectionType sType = secDto.getSectionType() != null
                ? SurveySectionType.valueOf(secDto.getSectionType().getValue())
                : SurveySectionType.GENERAL;

        return SurveyTemplateSection.builder()
                .surveyTemplate(template)
                .title(secDto.getTitle())
                .description(secDto.getDescription())
                .sectionType(sType)
                .orderIndex(orderIndex)
                .active(true)
                .createdUser(userId)
                .createdDatetime(now)
                .lastUpdatedUser(userId)
                .lastUpdatedDatetime(now)
                .questions(new ArrayList<>())
                .build();
    }

    /**
     * Clones a single section and its active questions into a target template clone.
     *
     * @param srcSection source section
     * @param clone target template clone
     * @param userId creator
     * @param now timestamp
     * @return cloned section
     */
    public SurveyTemplateSection cloneSection(SurveyTemplateSection srcSection,
                                              SurveyTemplate clone,
                                              UUID userId,
                                              LocalDateTime now) {
        SurveyTemplateSection clonedSection = SurveyTemplateSection.builder()
                .surveyTemplate(clone)
                .title(srcSection.getTitle())
                .description(srcSection.getDescription())
                .sectionType(srcSection.getSectionType())
                .orderIndex(srcSection.getOrderIndex())
                .active(true)
                .createdUser(userId)
                .createdDatetime(now)
                .lastUpdatedUser(userId)
                .lastUpdatedDatetime(now)
                .questions(new ArrayList<>())
                .build();

        if (srcSection.getQuestions() != null) {
            for (SurveyTemplateQuestion srcQuestion : srcSection.getQuestions()) {
                if (srcQuestion.isActive()) {
                    clonedSection.getQuestions().add(cloneQuestion(srcQuestion, clonedSection, userId, now));
                }
            }
        }
        return clonedSection;
    }

    /**
     * Clones a single question into a target section clone.
     *
     * @param srcQuestion source question to clone
     * @param clonedSection cloned parent section
     * @param userId user performing the clone
     * @param now timestamp for creation
     * @return cloned SurveyTemplateQuestion
     */
    private SurveyTemplateQuestion cloneQuestion(SurveyTemplateQuestion srcQuestion,
                                                 SurveyTemplateSection clonedSection,
                                                 UUID userId,
                                                 LocalDateTime now) {
        return SurveyTemplateQuestion.builder()
                .section(clonedSection)
                .questionText(srcQuestion.getQuestionText())
                .questionType(srcQuestion.getQuestionType())
                .required(srcQuestion.isRequired())
                .orderIndex(srcQuestion.getOrderIndex())
                .active(true)
                .createdUser(userId)
                .createdDatetime(now)
                .lastUpdatedUser(userId)
                .lastUpdatedDatetime(now)
                .build();
    }

    /**
     * Asserts that a template is not marked as system default.
     *
     * @param template template to check
     */
    public void assertNotSystemDefault(SurveyTemplate template) {
        if (template.isSystemDefault()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, CANNOT_ALTER_DEFAULT_MSG);
        }
    }
}
