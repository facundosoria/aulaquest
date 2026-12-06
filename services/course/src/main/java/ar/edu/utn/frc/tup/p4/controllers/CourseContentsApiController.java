package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentCreatedResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentDownloadResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentRepositoryFileResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentRepositoryTreeResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseContentRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.RefreshCourseContentRepositoryRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.ReplaceCourseContentRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.RepositoryPreviewRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.RepositoryPreviewResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.RepositorySelectionDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateCourseContentRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateRepositorySelectionRequestDto;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.content.CourseContentResponseService;
import ar.edu.utn.frc.tup.p4.services.courseimport.CourseContentImportService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;

import java.util.List;
import java.util.UUID;

/** REST controller implementing the generated Course Contents API contract. */
@Controller
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public class CourseContentsApiController implements CourseContentsApi {

    /** Catalogue permission course.content.read. */
    private static final String CONTENT_READ = "course.content.read";
    /**
     * Catalogue permission course.content-repository.write.
     * Its legacyRoles keep STUDENT for student TAs; the per-cohort write
     * check in the service is what stops every other student.
     */
    private static final String CONTENT_REPOSITORY_WRITE = "course.content-repository.write";
    /** Catalogue permission course.content.write. */
    private static final String CONTENT_WRITE = "course.content.write";
    /** Service scope that allows a service principal to list a cohort's content. */
    private static final String CONTENTS_READ_SCOPE = "course.contents.read";
    /** Service role held by microservice principals. */
    private static final String SERVICE_ROLE = "MS";

    /** Content operations answered as response DTOs. */
    private final CourseContentResponseService contentService;

    /** Idempotent creation on behalf of a course import. */
    private final CourseContentImportService importContents;

    /** Tells apart a service reader from a person, without reading the token. */
    private final CurrentUserProvider currentUserProvider;

    /**
     * @param service content operations answered as response DTOs
     * @param importService idempotent creation on behalf of a course import
     * @param userProvider authenticated caller, used to detect a service reader
     */
    public CourseContentsApiController(CourseContentResponseService service,
            CourseContentImportService importService, CurrentUserProvider userProvider) {
        this.contentService = service;
        this.importContents = importService;
        this.currentUserProvider = userProvider;
    }

    /**
     * Lists one folder of a published GitHub repository.
     *
     * @param courseContentId content identifier
     * @param path folder; omitted for the root
     * @return 200 OK with what the folder holds
     */
    @Override
    @RequirePermission(value = CONTENT_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CourseContentRepositoryTreeResponseDto> getCourseContentRepositoryTree(
            UUID courseContentId, String path) {
        return ResponseEntity.ok(contentService.repositoryTree(courseContentId, path));
    }

    /**
     * Reads one file of a published GitHub repository.
     *
     * @param courseContentId content identifier
     * @param path file to read
     * @return 200 OK with its text, or why it is shown only on GitHub
     */
    @Override
    @RequirePermission(value = CONTENT_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CourseContentRepositoryFileResponseDto> getCourseContentRepositoryFile(
            UUID courseContentId, String path) {
        return ResponseEntity.ok(contentService.repositoryFile(courseContentId, path));
    }

    /**
     * Moves a published GitHub repository to the latest commit of its ref.
     *
     * @param courseContentId content identifier
     * @param request the token of a private repository; may be absent
     * @return 200 OK with the content
     */
    @Override
    @RequirePermission(value = CONTENT_REPOSITORY_WRITE, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CourseContentResponseDto> refreshCourseContentRepository(
            UUID courseContentId, RefreshCourseContentRepositoryRequestDto request) {
        String token = request == null ? null : request.getRepositoryToken();
        return ResponseEntity.ok(contentService.refreshRepository(courseContentId, token));
    }

    /**
     * Lists the available content of a cohort or of one of its sections.
     * A service principal needs the {@code course.contents.read} scope.
     * @param courseCohortId cohort identifier
     * @param courseSectionId section to list; omitted for cohort's own content
     * @param allSections whether to list across all sections of the cohort
     * @return 200 OK with the content
     */
    @Override
    @PreAuthorize("!hasRole('" + SERVICE_ROLE + "') "
            + "or (hasRole('" + SERVICE_ROLE + "') and hasAuthority('" + CONTENTS_READ_SCOPE + "'))")
    @RequirePermission(value = CONTENT_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"},
            serviceScopes = CONTENTS_READ_SCOPE)
    public ResponseEntity<List<CourseContentResponseDto>> listCohortContents(
            UUID courseCohortId, UUID courseSectionId, Boolean allSections) {
        if (currentUserProvider.hasRole(SERVICE_ROLE)) {
            return ResponseEntity.ok(contentService.listForService(courseCohortId, courseSectionId, allSections));
        }
        return ResponseEntity.ok(contentService.list(courseCohortId, courseSectionId, allSections));
    }

    /**
     * Publishes a file, a link or an external video.
     *
     * @param courseCohortId cohort identifier
     * @param request what to publish
     * @return 201 CREATED with the content and, for a file, the upload URL
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<CourseContentCreatedResponseDto> createCourseContent(
            UUID courseCohortId, CreateCourseContentRequestDto request, UUID importId, String materialRef) {
        if (importId == null && materialRef == null) {
            return ResponseEntity.status(HttpStatus.CREATED).body(contentService.create(courseCohortId, request));
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(importContents.create(courseCohortId, request, importId, materialRef));
    }

    /**
     * Replaces an existing content with a new version.
     *
     * @param courseContentId content identifier
     * @param replaceCourseContentRequestDto what to replace with
     * @return 200 OK with the replaced content or upload URL
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<CourseContentCreatedResponseDto> replaceCourseContent(
            UUID courseContentId, ReplaceCourseContentRequestDto replaceCourseContentRequestDto) {
        return ResponseEntity.ok(contentService.replace(courseContentId, replaceCourseContentRequestDto));
    }

    /**
     * Confirms a file upload.
     *
     * @param courseContentId content identifier
     * @return 200 OK with the verified file
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<CourseContentResponseDto> confirmCourseContentUpload(UUID courseContentId) {
        return ResponseEntity.ok(contentService.confirm(courseContentId));
    }

    /**
     * Issues the signed URL to read a file.
     *
     * @param courseContentId content identifier
     * @param disposition inline or attachment
     * @return 200 OK with the URL
     */
    @Override
    @RequirePermission(value = CONTENT_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CourseContentDownloadResponseDto> getCourseContentDownloadUrl(
            UUID courseContentId, String disposition) {
        return ResponseEntity.ok(contentService.downloadLink(courseContentId, disposition));
    }

    /**
     * Reads one content.
     *
     * @param courseContentId content identifier
     * @return 200 OK with the content and its revision as ETag
     */
    @Override
    @RequirePermission(value = CONTENT_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CourseContentResponseDto> getCourseContent(UUID courseContentId) {
        return withRevision(contentService.get(courseContentId));
    }

    /**
     * Edits the title or the description of a content.
     *
     * @param courseContentId content identifier
     * @param request what to change
     * @param ifMatch quoted revision the caller read
     * @return 200 OK with the edited content and its new revision as ETag
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<CourseContentResponseDto> updateCourseContent(
            UUID courseContentId, UpdateCourseContentRequestDto request, String ifMatch) {
        return withRevision(contentService.update(courseContentId, request, ifMatch));
    }

    private static ResponseEntity<CourseContentResponseDto> withRevision(CourseContentResponseDto body) {
        return ResponseEntity.ok().eTag("\"" + body.getRowVersion() + "\"").body(body);
    }

    /**
     * Deletes content.
     *
     * @param courseContentId content identifier
     * @return 204 NO CONTENT
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<Void> deleteCourseContent(UUID courseContentId) {
        contentService.delete(courseContentId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Shows the whole tree of a GitHub repository before it is published.
     *
     * @param courseCohortId cohort the repository would be published in
     * @param request the repository URL and, for a private one, the token
     * @return 200 OK with the version and the whole tree
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<RepositoryPreviewResponseDto> previewCourseContentRepository(
            UUID courseCohortId, RepositoryPreviewRequestDto request) {
        return ResponseEntity.ok(contentService.previewRepository(courseCohortId,
                request.getExternalUrl(), request.getRepositoryToken()));
    }

    /**
     * Reads what a published GitHub repository publishes.
     *
     * @param courseContentId content identifier
     * @return 200 OK with its include and exclude rules
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<RepositorySelectionDto> getCourseContentRepositorySelection(UUID courseContentId) {
        return ResponseEntity.ok(contentService.repositorySelection(courseContentId));
    }

    /**
     * Changes what students see of a published GitHub repository.
     *
     * @param courseContentId content identifier
     * @param request the new rules and, for a private repository, the token
     * @return 200 OK with the content
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<CourseContentResponseDto> updateCourseContentRepositorySelection(
            UUID courseContentId, UpdateRepositorySelectionRequestDto request) {
        return ResponseEntity.ok(contentService.updateRepositorySelection(courseContentId,
                request.getIncludePaths(), request.getExcludePaths(), request.getRepositoryToken()));
    }
}
