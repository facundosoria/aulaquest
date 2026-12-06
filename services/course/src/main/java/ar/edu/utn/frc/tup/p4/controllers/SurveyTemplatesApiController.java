package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.CreateQuestionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateSurveyTemplateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateTemplateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.FormQuestionDto;
import ar.edu.utn.frc.tup.p4.dtos.FormSectionDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveyTemplateResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateQuestionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateSurveyTemplateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateTemplateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.survey.SurveyTemplateService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;

import java.util.List;
import java.util.UUID;

/**
 * REST controller implementing the generated SurveyTemplates API contract.
 */
@Controller
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.ExcessiveImports", "PMD.CouplingBetweenObjects"})
public class SurveyTemplatesApiController implements SurveyTemplatesApi {

    /** Catalogue permission course.surveys.read. */
    private static final String SURVEYS_READ = "course.surveys.read";
    /** Catalogue permission course.surveys.write. */
    private static final String SURVEYS_WRITE = "course.surveys.write";
    /** Legacy administrator role. */
    private static final String ROLE_ADMIN = "ADMIN";
    /** Legacy manager role. */
    private static final String ROLE_GESTOR = "GESTOR";

    /** Template business service. */
    private final SurveyTemplateService templateService;

    /** Current user provider. */
    private final CurrentUserProvider currentUserProvider;

    /**
     * Creates the survey templates controller.
     *
     * @param templates template service
     * @param userProvider current user provider
     */
    public SurveyTemplatesApiController(SurveyTemplateService templates,
                                        CurrentUserProvider userProvider) {
        this.templateService = templates;
        this.currentUserProvider = userProvider;
    }

    /**
     * Lists all active survey templates.
     *
     * @return 200 OK with templates list
     */
    @Override
    @RequirePermission(value = SURVEYS_READ, legacyRoles = {ROLE_ADMIN, ROLE_GESTOR})
    public ResponseEntity<List<SurveyTemplateResponseDto>> listSurveyTemplates() {
        return ResponseEntity.ok(templateService.listTemplates());
    }

    /**
     * Retrieves a single survey template by identifier.
     *
     * @param templateId template identifier
     * @return 200 OK with template details
     */
    @Override
    @RequirePermission(value = SURVEYS_READ, legacyRoles = {ROLE_ADMIN, ROLE_GESTOR})
    public ResponseEntity<SurveyTemplateResponseDto> getSurveyTemplateById(UUID templateId) {
        return ResponseEntity.ok(templateService.getTemplateById(templateId));
    }

    /**
     * Creates a new survey template.
     *
     * @param request creation payload
     * @return 201 Created with created template
     */
    @Override
    @RequirePermission(value = SURVEYS_WRITE, legacyRoles = {ROLE_ADMIN, ROLE_GESTOR})
    public ResponseEntity<SurveyTemplateResponseDto> createSurveyTemplate(CreateSurveyTemplateRequestDto request) {
        UUID userId = currentUserProvider.getUserId();
        return ResponseEntity.status(HttpStatus.CREATED).body(templateService.createTemplate(request, userId));
    }

    /**
     * Clones an existing template into a new editable template.
     *
     * @param templateId source template identifier
     * @return 201 Created with cloned template
     */
    @Override
    @RequirePermission(value = SURVEYS_WRITE, legacyRoles = {ROLE_ADMIN, ROLE_GESTOR})
    public ResponseEntity<SurveyTemplateResponseDto> cloneSurveyTemplate(UUID templateId) {
        UUID userId = currentUserProvider.getUserId();
        return ResponseEntity.status(HttpStatus.CREATED).body(templateService.cloneTemplate(templateId, userId));
    }

    /**
     * Updates an existing survey template's metadata.
     *
     * @param templateId template identifier
     * @param request update payload
     * @return 200 OK with updated template
     */
    @Override
    @RequirePermission(value = SURVEYS_WRITE, legacyRoles = {ROLE_ADMIN, ROLE_GESTOR})
    public ResponseEntity<SurveyTemplateResponseDto> updateSurveyTemplate(UUID templateId,
                                                                         UpdateSurveyTemplateRequestDto request) {
        UUID userId = currentUserProvider.getUserId();
        return ResponseEntity.ok(templateService.updateTemplate(templateId, request, userId));
    }

    /**
     * Logically deletes a survey template.
     *
     * @param templateId template identifier
     * @return 204 No Content
     */
    @Override
    @RequirePermission(value = SURVEYS_WRITE, legacyRoles = {ROLE_ADMIN, ROLE_GESTOR})
    public ResponseEntity<Void> deleteSurveyTemplate(UUID templateId) {
        UUID userId = currentUserProvider.getUserId();
        templateService.deleteTemplate(templateId, userId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Adds a section to an existing survey template.
     *
     * @param templateId template identifier
     * @param request section creation payload
     * @return 201 Created with created section
     */
    @Override
    @RequirePermission(value = SURVEYS_WRITE, legacyRoles = {ROLE_ADMIN, ROLE_GESTOR})
    public ResponseEntity<FormSectionDto> addTemplateSection(UUID templateId,
                                                             CreateTemplateSectionRequestDto request) {
        UUID userId = currentUserProvider.getUserId();
        return ResponseEntity.status(HttpStatus.CREATED).body(templateService.addSection(templateId, request, userId));
    }

    /**
     * Updates an existing section in a template.
     *
     * @param templateId template identifier
     * @param sectionId section identifier
     * @param request section update payload
     * @return 200 OK with updated section
     */
    @Override
    @RequirePermission(value = SURVEYS_WRITE, legacyRoles = {ROLE_ADMIN, ROLE_GESTOR})
    public ResponseEntity<FormSectionDto> updateTemplateSection(UUID templateId, UUID sectionId,
                                                                UpdateTemplateSectionRequestDto request) {
        UUID userId = currentUserProvider.getUserId();
        return ResponseEntity.ok(templateService.updateSection(templateId, sectionId, request, userId));
    }

    /**
     * Logically deletes a section from a template.
     *
     * @param templateId template identifier
     * @param sectionId section identifier
     * @return 204 No Content
     */
    @Override
    @RequirePermission(value = SURVEYS_WRITE, legacyRoles = {ROLE_ADMIN, ROLE_GESTOR})
    public ResponseEntity<Void> deleteTemplateSection(UUID templateId, UUID sectionId) {
        UUID userId = currentUserProvider.getUserId();
        templateService.deleteSection(templateId, sectionId, userId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Adds a question to a template section.
     *
     * @param templateId template identifier
     * @param sectionId section identifier
     * @param request question creation payload
     * @return 201 Created with created question
     */
    @Override
    @RequirePermission(value = SURVEYS_WRITE, legacyRoles = {ROLE_ADMIN, ROLE_GESTOR})
    public ResponseEntity<FormQuestionDto> addTemplateQuestion(UUID templateId, UUID sectionId,
                                                               CreateQuestionRequestDto request) {
        UUID userId = currentUserProvider.getUserId();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(templateService.addQuestion(templateId, sectionId, request, userId));
    }

    /**
     * Updates an existing question in a template section.
     *
     * @param templateId template identifier
     * @param sectionId section identifier
     * @param questionId question identifier
     * @param request question update payload
     * @return 200 OK with updated question
     */
    @Override
    @RequirePermission(value = SURVEYS_WRITE, legacyRoles = {ROLE_ADMIN, ROLE_GESTOR})
    public ResponseEntity<FormQuestionDto> updateTemplateQuestion(UUID templateId, UUID sectionId,
                                                                  UUID questionId,
                                                                  UpdateQuestionRequestDto request) {
        UUID userId = currentUserProvider.getUserId();
        return ResponseEntity.ok(templateService.updateQuestion(templateId, sectionId, questionId, request, userId));
    }

    /**
     * Logically deletes a question from a template section.
     *
     * @param templateId template identifier
     * @param sectionId section identifier
     * @param questionId question identifier
     * @return 204 No Content
     */
    @Override
    @RequirePermission(value = SURVEYS_WRITE, legacyRoles = {ROLE_ADMIN, ROLE_GESTOR})
    public ResponseEntity<Void> deleteTemplateQuestion(UUID templateId, UUID sectionId, UUID questionId) {
        UUID userId = currentUserProvider.getUserId();
        templateService.deleteQuestion(templateId, sectionId, questionId, userId);
        return ResponseEntity.noContent().build();
    }
}
