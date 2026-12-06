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
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplate;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateQuestion;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateSection;
import ar.edu.utn.frc.tup.p4.mappers.SurveyTemplateMapper;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.SurveyTemplateRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Service managing survey template administrative configuration, CRUD and cohort assignment.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public class SurveyTemplateService {

    /** Error message when attempting to modify or delete system default template. */
    public static final String CANNOT_ALTER_DEFAULT_MSG =
            "Cannot modify or delete the system default survey template";

    /** Maximum allowed title length. */
    public static final int MAX_TITLE_LENGTH = 200;

    /** Persistence access for survey templates. */
    private final SurveyTemplateRepository templateRepository;

    /** Persistence access for course cohorts. */
    private final CourseCohortRepository cohortRepository;

    /** Sub-service managing sections and questions. */
    private final SurveyTemplateSectionService sectionService;

    /** Maps templates, sections and questions into their responses. */
    private final SurveyTemplateMapper templateMapper;

    /**
     * Creates the template service with its dependencies.
     *
     * @param templates template persistence
     * @param cohorts cohort persistence
     * @param sections section and question operations
     * @param mapper template response mapper
     */
    public SurveyTemplateService(SurveyTemplateRepository templates,
                                 CourseCohortRepository cohorts,
                                 SurveyTemplateSectionService sections,
                                 SurveyTemplateMapper mapper) {
        this.templateRepository = templates;
        this.cohortRepository = cohorts;
        this.sectionService = sections;
        this.templateMapper = mapper;
    }

    /**
     * Returns all active survey templates configured in the system.
     *
     * @return list of active templates
     */
    @Transactional(readOnly = true)
    public List<SurveyTemplateResponseDto> listTemplates() {
        return templateRepository.findAllByActiveTrue().stream()
                .map(templateMapper::mapToDto)
                .toList();
    }

    /**
     * Retrieves an active survey template by identifier.
     *
     * @param templateId template identifier
     * @return found template
     */
    @Transactional(readOnly = true)
    public SurveyTemplateResponseDto getTemplateById(UUID templateId) {
        return templateMapper.mapToDto(requireTemplate(templateId));
    }

    private SurveyTemplate requireTemplate(UUID templateId) {
        return templateRepository.findByIdAndActiveTrue(templateId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Survey template not found"));
    }

    /**
     * Creates a new customizable survey template.
     *
     * @param request creation payload
     * @param userId user creating the template
     * @return newly created template
     */
    @Transactional
    public SurveyTemplateResponseDto createTemplate(CreateSurveyTemplateRequestDto request, UUID userId) {
        LocalDateTime now = LocalDateTime.now();
        SurveyTemplate template = SurveyTemplate.builder()
                .title(request.getTitle())
                .description(request.getDescription())
                .systemDefault(false)
                .active(true)
                .createdUser(userId)
                .createdDatetime(now)
                .lastUpdatedUser(userId)
                .lastUpdatedDatetime(now)
                .sections(new ArrayList<>())
                .build();

        return templateMapper.mapToDto(templateRepository.save(template));
    }

    /**
     * Clones an existing template (including the default one) into a new editable template.
     *
     * @param templateId template identifier to clone
     * @param userId user performing the clone
     * @return newly created template clone
     */
    @Transactional
    public SurveyTemplateResponseDto cloneTemplate(UUID templateId, UUID userId) {
        SurveyTemplate source = requireTemplate(templateId);
        LocalDateTime now = LocalDateTime.now();

        String rawTitle = "Copia de " + source.getTitle();
        String cloneTitle = rawTitle.length() > MAX_TITLE_LENGTH
                ? rawTitle.substring(0, MAX_TITLE_LENGTH)
                : rawTitle;

        SurveyTemplate clone = SurveyTemplate.builder()
                .title(cloneTitle)
                .description(source.getDescription())
                .systemDefault(false)
                .active(true)
                .createdUser(userId)
                .createdDatetime(now)
                .lastUpdatedUser(userId)
                .lastUpdatedDatetime(now)
                .sections(new ArrayList<>())
                .build();

        if (source.getSections() != null) {
            for (SurveyTemplateSection srcSection : source.getSections()) {
                if (srcSection.isActive()) {
                    clone.getSections().add(sectionService.cloneSection(srcSection, clone, userId, now));
                }
            }
        }

        return templateMapper.mapToDto(templateRepository.save(clone));
    }

    /**
     * Updates an existing survey template's metadata.
     *
     * @param templateId template identifier
     * @param request update payload
     * @param userId user performing the update
     * @return updated template
     */
    @Transactional
    public SurveyTemplateResponseDto updateTemplate(UUID templateId, UpdateSurveyTemplateRequestDto request,
                                                    UUID userId) {
        SurveyTemplate template = requireTemplate(templateId);
        assertNotSystemDefault(template);

        template.setTitle(request.getTitle());
        template.setDescription(request.getDescription());
        template.setLastUpdatedUser(userId);
        template.setLastUpdatedDatetime(LocalDateTime.now());
        return templateMapper.mapToDto(templateRepository.save(template));
    }

    /**
     * Logically deletes a survey template. System default template cannot be deleted.
     *
     * @param templateId template identifier
     * @param userId user performing the deletion
     */
    @Transactional
    public void deleteTemplate(UUID templateId, UUID userId) {
        SurveyTemplate template = requireTemplate(templateId);
        assertNotSystemDefault(template);

        LocalDateTime now = LocalDateTime.now();
        template.setActive(false);
        template.setLastUpdatedUser(userId);
        template.setLastUpdatedDatetime(now);

        if (template.getSections() != null) {
            for (SurveyTemplateSection section : template.getSections()) {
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
            }
        }
        templateRepository.save(template);
    }

    /**
     * Adds a section to an existing survey template.
     *
     * @param templateId template identifier
     * @param request section payload
     * @param userId user adding the section
     * @return created section
     */
    @Transactional
    public FormSectionDto addSection(UUID templateId, CreateTemplateSectionRequestDto request, UUID userId) {
        return templateMapper.mapSectionToDto(sectionService.addSection(templateId, request, userId));
    }

    /**
     * Updates an existing section in a template.
     *
     * @param templateId template identifier
     * @param sectionId section identifier
     * @param request update payload
     * @param userId user performing the update
     * @return updated section
     */
    @Transactional
    public FormSectionDto updateSection(UUID templateId, UUID sectionId,
                                        UpdateTemplateSectionRequestDto request, UUID userId) {
        return templateMapper.mapSectionToDto(sectionService.updateSection(templateId, sectionId, request, userId));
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
        sectionService.deleteSection(templateId, sectionId, userId);
    }

    /**
     * Adds a question to a template section.
     *
     * @param templateId template identifier
     * @param sectionId section identifier
     * @param request question payload
     * @param userId user adding the question
     * @return created question
     */
    @Transactional
    public FormQuestionDto addQuestion(UUID templateId, UUID sectionId,
                                       CreateQuestionRequestDto request, UUID userId) {
        return templateMapper.mapQuestionToDto(sectionService.addQuestion(templateId, sectionId, request, userId));
    }

    /**
     * Updates an existing question in a template section.
     *
     * @param templateId template identifier
     * @param sectionId section identifier
     * @param questionId question identifier
     * @param request question payload
     * @param userId user performing the update
     * @return updated question
     */
    @Transactional
    public FormQuestionDto updateQuestion(UUID templateId, UUID sectionId, UUID questionId,
                                          UpdateQuestionRequestDto request, UUID userId) {
        return templateMapper.mapQuestionToDto(
                sectionService.updateQuestion(templateId, sectionId, questionId, request, userId));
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
        sectionService.deleteQuestion(templateId, sectionId, questionId, userId);
    }

    /**
     * Assigns a specific survey template to a cohort before it is archived.
     *
     * @param cohortId cohort identifier
     * @param templateId template identifier to assign
     * @param userId user performing the update
     * @return updated CourseCohort
     */
    @Transactional
    public CourseCohort assignTemplateToCohort(UUID cohortId, UUID templateId, UUID userId) {
        CourseCohort cohort = cohortRepository.findByIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cohort not found"));

        if (cohort.getStatus() == CohortStatus.ARCHIVED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot modify survey template for an ARCHIVED cohort");
        }

        SurveyTemplate template = templateRepository.findByIdAndActiveTrue(templateId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Survey template not found"));

        cohort.setSurveyTemplate(template);
        cohort.setLastUpdatedUser(userId);
        cohort.setLastUpdatedDatetime(LocalDateTime.now());
        return cohortRepository.save(cohort);
    }

    /**
     * Resolves the template to be used when freezing a cohort at archive time.
     *
     * @param cohort course cohort being archived
     * @return assigned template, or system default template
     */
    @Transactional(readOnly = true)
    public SurveyTemplate getDefaultOrAssignedTemplate(CourseCohort cohort) {
        if (cohort.getSurveyTemplate() != null && cohort.getSurveyTemplate().isActive()) {
            return cohort.getSurveyTemplate();
        }
        return templateRepository.findBySystemDefaultTrueAndActiveTrue()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                        "System default survey template not found"));
    }

    /**
     * Asserts that a template is not marked as system default.
     *
     * @param template template to check
     */
    public void assertNotSystemDefault(SurveyTemplate template) {
        if (template != null && template.isSystemDefault()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot modify or delete system default survey template");
        }
    }
}
