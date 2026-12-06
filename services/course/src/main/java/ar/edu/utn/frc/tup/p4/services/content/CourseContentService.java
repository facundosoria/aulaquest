package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.clients.GitHubToken;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseContentRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.ReplaceCourseContentRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseContentType;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.ExternalLink;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.entities.StoredFileInfo;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialRetired;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.CourseSectionService;
import ar.edu.utn.frc.tup.p4.services.SectionAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import ar.edu.utn.frc.tup.p4.services.storage.PresignedUpload;
import ar.edu.utn.frc.tup.p4.services.storage.StoredObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Content of a cohort or a section: files, links, external videos and GitHub
 * repositories. A file goes from the browser straight to the storage; this
 * service decides who may publish, verifies it and signs read URLs. Writing
 * needs write access to the cohort; reading follows the section rules, or the
 * cohort's staff and students. Confirmation is transactional so the published
 * material keeps its section loaded; a rejected file is still removed.
 */
@Service
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
public class CourseContentService {

    /** Wildcard accepted by If-Match to edit any current revision. */
    private static final String IF_MATCH_WILDCARD = "*";

    /** How long the browser has to start the upload. */
    static final Duration UPLOAD_TTL = Duration.ofMinutes(5);

    /** How long a read URL stays valid. */
    static final Duration DOWNLOAD_TTL = Duration.ofMinutes(30);

    /** Message when the content does not exist. */
    private static final String NOT_FOUND = "Content not found";

    /** Message when the section does not exist in the cohort. */
    private static final String SECTION_NOT_FOUND = "Course Section not found";

    /** Message for an operation that only makes sense on a file. */
    private static final String NOT_A_FILE = "This content is not a file.";
    /** Explains that a GitHub page cannot be indexed as a generic web link. */
    private static final String GITHUB_LINK_REJECTION =
            "A GitHub repository URL must be published as GITHUB_REPO, not LINK. "
                    + "Only a repository root or a /tree/{ref} URL is accepted.";

    /** Content persistence. */
    private final CourseContentRepository contents;

    /** Object storage. */
    private final ObjectStorageService storage;

    /** Reads a section applying the caller's visibility rules. */
    private final CourseSectionService sections;

    /** Cohort authorization rules. */
    private final SectionAccessPolicy accessPolicy;

    /** The authenticated caller. */
    private final CurrentUserProvider currentUser;

    /** Tells the AI tutor about the files it must read or forget. */
    private final CourseMaterialEvents materialEvents;

    /** Pins GitHub repositories and saves their file tree. */
    private final RepositorySnapshotService repositories;

    /** Checks the catalog permission for interactive HTML. */
    private InteractiveHtmlPermission interactiveHtmlPermission;

    /** Commits resolved repository refreshes in a short database transaction. */
    private RepositoryRefreshService repositoryRefreshes;

    /** Rejects GitHub addresses published as generic web links. */
    private boolean rejectGithubLinks;

    // Built by Spring with its collaborators, one per field above.
    CourseContentService(CourseContentRepository contentRepository, ObjectStorageService objectStorage,
                                CourseSectionService sectionService, SectionAccessPolicy sectionAccessPolicy,
                                CurrentUserProvider userProvider, CourseMaterialEvents events,
                                RepositorySnapshotService repositorySnapshots) {
        this.contents = contentRepository;
        this.storage = objectStorage;
        this.sections = sectionService;
        this.accessPolicy = sectionAccessPolicy;
        this.currentUser = userProvider;
        this.materialEvents = events;
        this.repositories = repositorySnapshots;
    }

    /**
     * Injects the catalog permission checker after construction to keep the constructor within
     * the project parameter limit.
     *
     * @param permission checker for interactive HTML publication
     */
    @Autowired
    void setInteractiveHtmlPermission(InteractiveHtmlPermission permission) {
        this.interactiveHtmlPermission = permission;
    }

    /**
     * Injects the refresh collaborator after construction because the
     * constructor is already at the project parameter limit.
     *
     * @param repositoryRefreshService commits resolved repository refreshes
     */
    @Autowired
    void setRepositoryRefreshes(RepositoryRefreshService repositoryRefreshService) {
        this.repositoryRefreshes = repositoryRefreshService;
    }

    /**
     * Reads the guard that rejects GitHub addresses sent as generic links.
     *
     * @param active whether the guard is active
     */
    @Value("${app.content.reject-github-links:true}")
    void setRejectGithubLinks(boolean active) {
        this.rejectGithubLinks = active;
    }

    /**
     * Publishes content in a cohort, or in one of its sections. A link or an
     * external video is available at once. A file is registered as pending and
     * the signed URL for the browser to upload it is returned.
     * @param courseCohortId cohort to publish in
     * @param request what to publish
     * @return the registered content and, for a file, where to upload it
     */
    public CreatedContent create(UUID courseCohortId, CreateCourseContentRequestDto request) {
        CourseCohort cohort = accessPolicy.requireActiveCohort(courseCohortId);
        UUID actor = currentUser.getUserId();
        accessPolicy.assertCanWrite(courseCohortId, actor);

        String title = ContentInput.cleanTitle(request.getTitle());
        CourseSection section = resolveSection(courseCohortId, request.getCourseSectionId());

        CourseContentType type = toType(request.getType());
        if (type == CourseContentType.HTML_INTERACTIVE) {
            requireInteractiveHtmlPermission();
            if (section == null) {
                throw ContentInput.badRequest("Interactive HTML activities must belong to a course section.");
            }
        }

        if (request.getSourceContentId() != null) {
            return reuse(cohort, section, title, request.getSourceContentId(), actor);
        }

        String transcriptUrl = null;
        if (request.getTranscriptUrl() != null && !request.getTranscriptUrl().isBlank()) {
            if (type != CourseContentType.VIDEO_EXTERNAL) {
                throw ContentInput.badRequest("transcript_url is only valid for VIDEO_EXTERNAL content.");
            }
            transcriptUrl = ExternalUrl.validate(request.getTranscriptUrl());
        }

        GitHubToken token = repositoryToken(request.getRepositoryToken(), type);
        RepositorySelection selection = repositorySelection(request, type);
        if (type == CourseContentType.FILE || type == CourseContentType.HTML_INTERACTIVE) {
            return createFile(cohort, section, title, request, actor, type);
        }
        if (type == CourseContentType.GITHUB_REPO) {
            // GitHub is called only now, once the caller is known to be allowed.
            RepositorySnapshot snapshot = repositories.resolve(request.getExternalUrl(), token, selection);
            CourseContent saved = repositories.save(
                    CourseContent.githubRepository(cohort, section, title, snapshot.version(), actor),
                    snapshot.entries(), selection);
            materialEvents.published(saved);
            return new CreatedContent(saved, null);
        }
        String url = ExternalUrl.validate(request.getExternalUrl());
        if (type == CourseContentType.LINK && rejectGithubLinks && GitHubHosts.isGitHub(url)) {
            throw ContentInput.badRequest(GITHUB_LINK_REJECTION);
        }
        CourseContent saved = contents.save(CourseContent.external(cohort, section, title,
                new ExternalLink(type, url), actor, transcriptUrl));
        materialEvents.published(saved);
        return new CreatedContent(saved, null);
    }

    /**
     * Second step of publishing a file: checks that the object really arrived
     * and matches what was declared, and makes it available. Idempotent.
     *
     * @param contentId content identifier
     * @return the verified file
     */
    @Transactional(noRollbackFor = UploadMismatchException.class)
    public CourseContent confirm(UUID contentId) {
        CourseContent content = requireContent(contentId);
        requireWriteAccess(content);
        if (content.getType() == CourseContentType.HTML_INTERACTIVE) {
            requireInteractiveHtmlPermission();
        }
        if (!content.isFile()) {
            throw ContentInput.badRequest(NOT_A_FILE);
        }
        if (content.isReady() && !content.hasPendingReplacement()) {
            return content;
        }

        UUID actor = currentUser.getUserId();

        if (content.hasPendingReplacement()) {
            String pendingKey = content.getPendingObjectKey();
            StoredObject stored = storage.head(pendingKey)
                    .orElseThrow(() -> ContentInput.badRequest("The file was not uploaded."));
            if (stored.size() != content.getPendingSizeBytes()
                    || !content.getPendingContentType().equalsIgnoreCase(stored.contentType())) {
                storage.deleteQuietly(pendingKey);
                content.clearPendingReplacement();
                contents.save(content);
                throw new UploadMismatchException("The uploaded file does not match the declared size or type.");
            }
            String sha256 = storage.sha256(pendingKey);
            CourseMaterialRetired retired = materialEvents.retirement(content, actor);
            String oldKey = content.getObjectKey();
            content.applyPendingReplacement(sha256, actor);
            CourseContent saved = contents.save(content);
            if (oldKey != null && !oldKey.equals(pendingKey) && contents.countByObjectKey(oldKey) == 0) {
                deleteStorageObjectAfterCommit(oldKey);
            }
            materialEvents.replaced(retired, materialEvents.publication(saved));
            return saved;
        }

        StoredObject stored = storage.head(content.getObjectKey())
                .orElseThrow(() -> ContentInput.badRequest("The file was not uploaded."));
        if (stored.size() != content.getSizeBytes()
                || !content.getContentType().equalsIgnoreCase(stored.contentType())) {
            // Uploaded straight to the storage, so only this check can stop it.
            storage.deleteQuietly(content.getObjectKey());
            contents.delete(content);
            throw new UploadMismatchException("The uploaded file does not match the declared size or type.");
        }
        String sha256 = storage.sha256(content.getObjectKey());
        content.markReady(actor);
        content.registerVerifiedBytes(sha256);
        CourseContent saved = contents.save(content);
        materialEvents.published(saved);
        return saved;
    }

    /**
     * Replaces an existing content with a new version.
     * Keeps the course_content_id and increments material_version.
     *
     * @param contentId content identifier
     * @param request what to replace with
     * @return the replaced content and, for a file, where to upload it
     */
    @Transactional
    @SuppressWarnings("PMD.CognitiveComplexity")
    public CreatedContent replace(UUID contentId, ReplaceCourseContentRequestDto request) {
        CourseContent content = requireContent(contentId);
        requireWriteAccess(content);
        if (content.getType() == CourseContentType.HTML_INTERACTIVE) {
            requireInteractiveHtmlPermission();
        }

        if (content.isGithubRepository()) {
            throw ContentInput.badRequest(
                    "GitHub repositories cannot be replaced via this endpoint; use repository refresh.");
        }

        UUID actor = currentUser.getUserId();
        String title = request.getTitle() != null ? ContentInput.cleanTitle(request.getTitle()) : null;

        if (content.isFile()) {
            ContentInput.ValidatedFile input = ContentInput.validateFile(
                    request.getContentType(), request.getFileName(), request.getSize());
            FileKind kind = input.kind();
            long size = input.size();
            String name = input.name();

            // Validate before touching storage: a rejected request must not delete the pending object.
            if (content.getType() == CourseContentType.HTML_INTERACTIVE && kind != FileKind.HTML) {
                throw ContentInput.badRequest("Interactive HTML content must remain an HTML file.");
            }
            if (content.hasPendingReplacement()) {
                storage.deleteQuietly(content.getPendingObjectKey());
            }
            String key = "cohorts/" + content.getCourseCohort().getId() + "/" + UUID.randomUUID()
                    + "." + kind.extension();
            PresignedUpload upload = storage.presignUpload(key, kind.contentType(), size, UPLOAD_TTL);
            content.prepareFileReplacement(new StoredFileInfo(key, name, kind.contentType(), size), title, actor);
            CourseContent saved = contents.save(content);
            return new CreatedContent(saved, new ContentUpload(upload.url(), kind.contentType(), upload.expiresAt()));
        }

        String rawUrl = request.getExternalUrl();
        if (rawUrl == null || rawUrl.isBlank()) {
            throw ContentInput.badRequest("external_url is required for LINK or VIDEO_EXTERNAL content replacement.");
        }
        String url = ExternalUrl.validate(rawUrl);
        if (content.getType() == CourseContentType.LINK && rejectGithubLinks && GitHubHosts.isGitHub(url)) {
            throw ContentInput.badRequest(GITHUB_LINK_REJECTION);
        }

        String transcriptUrl = null;
        if (request.getTranscriptUrl() != null && !request.getTranscriptUrl().isBlank()) {
            if (content.getType() != CourseContentType.VIDEO_EXTERNAL) {
                throw ContentInput.badRequest("transcript_url is only valid for VIDEO_EXTERNAL content.");
            }
            transcriptUrl = ExternalUrl.validate(request.getTranscriptUrl());
        }

        CourseMaterialRetired retired = materialEvents.retirement(content, actor);
        content.replaceExternal(url, transcriptUrl, title, actor);
        CourseContent saved = contents.save(content);
        materialEvents.replaced(retired, materialEvents.publication(saved));
        return new CreatedContent(saved, null);
    }

    /**
     * Reads one available content the caller can see, with the rules of its section.
     *
     * @param contentId content identifier
     * @return the content
     */
    public CourseContent get(UUID contentId) {
        CourseContent content = requireContent(contentId);
        if (!content.isReady()) {
            throw notFound();
        }
        requireReadable(content);
        return content;
    }

    /**
     * Edits the title or description; file, link and tutor are untouched.
     * @param contentId content identifier
     * @param rawTitle new title, or {@code null} to keep it
     * @param rawDescription new text, {@code null} to keep, empty to clear
     * @param ifMatch quoted revision read before
     * @return the edited content
     */
    @Transactional
    public CourseContent update(UUID contentId, String rawTitle, String rawDescription, String ifMatch) {
        CourseContent content = requireContent(contentId);
        requireWriteAccess(content);
        assertRevision(content, ifMatch);
        if (rawTitle == null && rawDescription == null) {
            throw ContentInput.badRequest("Send the title or the description to change.");
        }
        if (!content.isReady()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The content is awaiting its upload confirmation and cannot be edited yet.");
        }
        String title = rawTitle == null ? null : ContentInput.cleanTitle(rawTitle);
        String description = ContentInput.cleanDescription(rawDescription);
        content.edit(title, description, currentUser.getUserId());
        try {
            return contents.saveAndFlush(content);
        } catch (org.springframework.dao.OptimisticLockingFailureException conflict) {
            throw new ResponseStatusException(HttpStatus.PRECONDITION_FAILED,
                    "The content changed; reload it before applying changes again", conflict);
        }
    }

    // Requires a request precondition; a mismatch or racing edit answers 412.
    private static void assertRevision(CourseContent content, String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new ResponseStatusException(HttpStatus.PRECONDITION_REQUIRED,
                    "If-Match is required; reload the content before editing it");
        }
        String entityTags = ifMatch.trim();
        if (!IF_MATCH_WILDCARD.equals(entityTags)
                && !entityTags.matches("(?:W/)?\"[0-9]+\"(?:\\s*,\\s*(?:W/)?\"[0-9]+\")*")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "If-Match must contain an entity tag or a comma-separated list of entity tags");
        }
        if (IF_MATCH_WILDCARD.equals(entityTags)) {
            return;
        }
        for (String candidate : entityTags.split(",")) {
            String tag = candidate.trim();
            if (!tag.startsWith("W/") && ("\"" + content.getEditRevision() + "\"").equals(tag)) {
                return;
            }
        }
        throw new ResponseStatusException(HttpStatus.PRECONDITION_FAILED,
                "The content changed; reload it before applying changes again");
    }

    /**
     * Lists the available content the caller can see.
     *
     * @param courseCohortId cohort identifier
     * @param courseSectionId section to list, or {@code null} for the cohort's own
     * @return the available content, oldest first
     */
    public List<CourseContent> list(UUID courseCohortId, UUID courseSectionId) {
        return list(courseCohortId, courseSectionId, false);
    }

    /**
     * Lists content, optionally across all sections of the cohort.
     *
     * @param courseCohortId cohort identifier
     * @param courseSectionId section to list, or {@code null} for the cohort's own
     * @param allSections whether to include content across all sections
     * @return the available content, oldest first
     */
    public List<CourseContent> list(UUID courseCohortId, UUID courseSectionId, Boolean allSections) {
        accessPolicy.requireActiveCohort(courseCohortId);
        if (Boolean.TRUE.equals(allSections)) {
            requireCohortTeacher(courseCohortId);
            return contents.findByCourseCohortIdAndStatusOrderByCreatedDatetimeAsc(
                    courseCohortId, CourseContentStatus.READY);
        }
        if (courseSectionId == null) {
            requireCohortReader(courseCohortId);
            return contents.findByCourseCohortIdAndCourseSectionIsNullAndStatusOrderByCreatedDatetimeAsc(
                    courseCohortId, CourseContentStatus.READY);
        }
        resolveSection(courseCohortId, courseSectionId);
        return contents.findByCourseSectionIdAndStatusOrderByCreatedDatetimeAsc(
                courseSectionId, CourseContentStatus.READY);
    }

    /**
     * Lists the content a service principal with the read scope may see. The
     * caller already authorized the service; no person membership applies.
     *
     * @param courseCohortId cohort identifier
     * @param courseSectionId section to list, or {@code null} for the cohort's own
     * @param allSections whether to include content across all sections
     * @return the available content, oldest first
     */
    public List<CourseContent> listForService(UUID courseCohortId, UUID courseSectionId, Boolean allSections) {
        accessPolicy.requireActiveCohort(courseCohortId);
        if (Boolean.TRUE.equals(allSections)) {
            return contents.findByCourseCohortIdAndStatusOrderByCreatedDatetimeAsc(
                    courseCohortId, CourseContentStatus.READY);
        }
        if (courseSectionId == null) {
            return contents.findByCourseCohortIdAndCourseSectionIsNullAndStatusOrderByCreatedDatetimeAsc(
                    courseCohortId, CourseContentStatus.READY);
        }
        CourseSection section = sections.getActiveForService(courseSectionId);
        if (!courseCohortId.equals(section.getCourseCohort().getId())) {
            throw new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_SECTION_NOT_FOUND,
                    SECTION_NOT_FOUND);
        }
        return contents.findByCourseSectionIdAndStatusOrderByCreatedDatetimeAsc(
                courseSectionId, CourseContentStatus.READY);
    }

    /**
     * @param courseCohortId cohort identifier
     * @return true when the caller has teaching staff access to the cohort
     */
    public boolean isTeacherViewer(UUID courseCohortId) {
        return accessPolicy.isTeacherViewer(courseCohortId, currentUser.getUserId());
    }

    /**
     * Issues a short-lived URL to read a file the caller can see.
     *
     * @param contentId content identifier
     * @param disposition {@code inline} to show it in the page, {@code attachment} (or
     *                    {@code null}) to download it
     * @return the signed URL and when it expires
     */
    public FileDownloadLink downloadLink(UUID contentId, String disposition) {
        boolean inline = ContentInput.parseInline(disposition);
        CourseContent content = requireContent(contentId);
        if (!content.isFile()) {
            throw ContentInput.badRequest("This content has no file; open its link instead.");
        }
        if (!content.isReady()) {
            throw notFound();
        }
        requireReadable(content);
        return signRead(content, inline);
    }

    /**
     * Issues a short-lived read link for a file whose access was already authorized
     * by the caller. Meant for the service-to-service material catalog: it applies no
     * user scoping of its own and must only be used with verified (READY) files.
     *
     * @param file verified file to read
     * @return the signed URL and when it expires
     */
    public FileDownloadLink downloadLinkForService(CourseContent file) {
        return signRead(file, false);
    }

    /**
     * Deletes content in one transaction: the row and the retirement event commit together,
     * and the stored object is removed only after the commit, when no other content still
     * points to it. A failed delete leaves everything as it was.
     *
     * @param contentId content identifier
     */
    @Transactional
    public void delete(UUID contentId) {
        CourseContent content = requireContent(contentId);
        requireWriteAccess(content);
        // The tutor hears about it first: it must not keep using what is gone.
        materialEvents.retired(content, currentUser.getUserId());
        if (content.isGithubRepository()) {
            repositories.releaseCache(content.getRepository(), content.getId());
        }
        String objectKey = content.isFile() ? content.getObjectKey() : null;
        contents.delete(content);
        contents.flush();
        // Counted after the delete: a material reused in another section keeps the object alive.
        if (objectKey != null && contents.countByObjectKey(objectKey) == 0) {
            deleteStorageObjectAfterCommit(objectKey);
        }
    }

    /**
     * Finds a GITHUB_REPO the caller can read, with the rules of its section.
     *
     * @param contentId content identifier
     * @return the content
     */
    public CourseContent requireReadableRepository(UUID contentId) {
        CourseContent content = requireRepository(contentId);
        requireReadable(content);
        return content;
    }

    /**
     * Moves a GITHUB_REPO to the commit its ref points to now; a private one
     * needs the teacher's token again.
     *
     * @param contentId content identifier
     * @param rawToken the teacher's token as it was sent, or {@code null}
     * @return the content, unchanged when its ref did not move
     *         and its indexing did not fail
     */
    public CourseContent refreshRepository(UUID contentId, String rawToken) {
        CourseContent content = requireRepository(contentId);
        requireWriteAccess(content);
        RepositoryVersion published = content.getRepository();
        GitHubToken token = repositoryToken(rawToken, CourseContentType.GITHUB_REPO);
        if (published.isPrivate() && token == null) {
            throw RepositoryErrors.tokenRequired();
        }
        RepositorySnapshot latest = repositories.resolveLatest(contentId, published, token);
        boolean sameCommit = latest.version().commitSha().equalsIgnoreCase(published.commitSha());
        boolean retryFailed = !published.isPrivate() && content.isIndexingFailed();
        // A version llm-service could not index is announced again,
        // so the teacher can retry it.
        if (sameCommit && latest.version().isPrivate() == published.isPrivate() && !retryFailed) {
            return content;
        }
        CourseContent saved = repositoryRefreshes.apply(content, latest, currentUser.getUserId());
        // The transaction committed before an obsolete cache is removed.
        if (!sameCommit) {
            repositories.releaseCache(published, saved.getId());
        }
        return saved;
    }

    /**
     * Shows the whole tree of a repository before it is published; nothing is saved.
     *
     * @param courseCohortId cohort the repository would be published in
     * @param rawUrl URL as the teacher sent it
     * @param rawToken the teacher's token for a private repository, or {@code null}
     * @return the version its ref points to and its whole tree
     */
    public RepositorySnapshot previewRepository(UUID courseCohortId, String rawUrl, String rawToken) {
        accessPolicy.requireActiveCohort(courseCohortId);
        accessPolicy.assertCanWrite(courseCohortId, currentUser.getUserId());
        GitHubToken token = repositoryToken(rawToken, CourseContentType.GITHUB_REPO);
        return repositories.preview(rawUrl, token);
    }

    /**
     * @param contentId a GITHUB_REPO the caller can edit
     * @return what it publishes of its repository
     */
    public RepositorySelection repositorySelection(UUID contentId) {
        CourseContent content = requireRepository(contentId);
        requireWriteAccess(content);
        return repositories.selectionOf(contentId);
    }

    // Changes what students see of a GITHUB_REPO, at the commit it is pinned to.
    /**
     * @param contentId content identifier
     * @param includes paths to publish, or {@code null}
     * @param excludes paths to leave out, or {@code null}
     * @param rawToken the teacher's token for a private repository, or {@code null}
     * @return the content with its new tree
     */
    public CourseContent updateRepositorySelection(UUID contentId, List<String> includes, List<String> excludes,
                                                   String rawToken) {
        CourseContent content = requireRepository(contentId);
        requireWriteAccess(content);
        RepositoryVersion published = content.getRepository();
        GitHubToken token = repositoryToken(rawToken, CourseContentType.GITHUB_REPO);
        if (published.isPrivate() && token == null) {
            throw RepositoryErrors.tokenRequired();
        }
        RepositorySelection selection = RepositorySelection.of(includes, excludes);
        RepositorySnapshot snapshot = repositories.resolveSelection(contentId, published, token, selection);
        return repositoryRefreshes.applySelection(content, snapshot, selection, currentUser.getUserId());
    }

    // The selection is only read for a GITHUB_REPO.
    private static RepositorySelection repositorySelection(CreateCourseContentRequestDto request,
                                                           CourseContentType type) {
        boolean chosen = request.getIncludePaths() != null && !request.getIncludePaths().isEmpty()
                || request.getExcludePaths() != null && !request.getExcludePaths().isEmpty();
        if (!chosen) {
            return RepositorySelection.all();
        }
        if (type != CourseContentType.GITHUB_REPO) {
            throw ContentInput.badRequest("include_paths and exclude_paths are only valid for GITHUB_REPO content.");
        }
        return RepositorySelection.of(request.getIncludePaths(), request.getExcludePaths());
    }

    // The token is only read for a GITHUB_REPO, and only to resolve it now.
    private static GitHubToken repositoryToken(String raw, CourseContentType type) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        if (type != CourseContentType.GITHUB_REPO) {
            throw ContentInput.badRequest("repository_token is only valid for GITHUB_REPO content.");
        }
        String value = raw.trim();
        if (!GitHubToken.isWellFormed(value)) {
            throw RepositoryErrors.tokenInvalid();
        }
        return new GitHubToken(value);
    }

    // Publishes a ready content again: no new bytes, no call to GitHub.
    private CreatedContent reuse(CourseCohort cohort, CourseSection section, String title,
                                 UUID sourceContentId, UUID actor) {
        CourseContent source = requireContent(sourceContentId);
        if (source.getType() == CourseContentType.HTML_INTERACTIVE) {
            requireInteractiveHtmlPermission();
            if (section == null) {
                throw ContentInput.badRequest("Interactive HTML activities must belong to a course section.");
            }
        }
        if (!cohort.getId().equals(source.getCourseCohort().getId()) || !source.isReady()) {
            throw ContentInput.badRequest("The source material does not belong to this cohort or is not ready.");
        }
        if (rejectGithubLinks && source.getType() == CourseContentType.LINK
                && GitHubHosts.isGitHub(source.getExternalUrl())) {
            throw ContentInput.badRequest(GITHUB_LINK_REJECTION);
        }
        CourseContent saved;
        if (source.isFile()) {
            saved = contents.save(CourseContent.readyFile(cohort, section, title,
                    new StoredFileInfo(source.getObjectKey(), source.getOriginalName(),
                            source.getContentType(), source.getSizeBytes()),
                    source.getContentHash(), actor, source.getType()));
        } else if (source.isGithubRepository()) {
            saved = repositories.copy(CourseContent.githubRepository(cohort, section, title,
                    source.getRepository(), actor), source.getId());
        } else {
            saved = contents.save(CourseContent.external(cohort, section, title,
                    new ExternalLink(source.getType(), source.getExternalUrl()), actor,
                    source.getTranscriptUrl()));
        }
        materialEvents.published(saved);
        return new CreatedContent(saved, null);
    }

    private FileDownloadLink signRead(CourseContent content, boolean inline) {
        // An HTML page is always downloaded: shown inline its scripts would run.
        boolean show = inline && FileKind.inlineAllowed(content.getContentType());
        String url = storage.presignDownload(content.getObjectKey(), content.getOriginalName(), show,
                DOWNLOAD_TTL);
        return new FileDownloadLink(url, Instant.now().plus(DOWNLOAD_TTL));
    }

    private CreatedContent createFile(CourseCohort cohort, CourseSection section, String title,
                                      CreateCourseContentRequestDto request, UUID actor, CourseContentType type) {
        ContentInput.ValidatedFile input = ContentInput.validateFile(request);
        FileKind kind = input.kind();
        if (type == CourseContentType.HTML_INTERACTIVE && kind != FileKind.HTML) {
            throw ContentInput.badRequest("Interactive HTML content must be an HTML file.");
        }
        long size = input.size();
        String name = input.name();

        // The original name is never used: the key is ours.
        String key = "cohorts/" + cohort.getId() + "/" + UUID.randomUUID() + "." + kind.extension();
        // Sign first: with the storage down no orphan record is left behind.
        PresignedUpload upload = storage.presignUpload(key, kind.contentType(), size, UPLOAD_TTL);
        CourseContent saved = contents.save(CourseContent.pendingFile(cohort, section, title,
                new StoredFileInfo(key, name, kind.contentType(), size), actor, type));
        return new CreatedContent(saved, new ContentUpload(upload.url(), kind.contentType(), upload.expiresAt()));
    }

    // A section is read with the caller's rules, and it must belong to the cohort.
    private CourseSection resolveSection(UUID courseCohortId, UUID courseSectionId) {
        if (courseSectionId == null) {
            return null;
        }
        CourseSection section = sections.getById(courseSectionId);
        if (!courseCohortId.equals(section.getCourseCohort().getId())) {
            throw new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_SECTION_NOT_FOUND, SECTION_NOT_FOUND);
        }
        return section;
    }

    private void requireWriteAccess(CourseContent content) {
        UUID cohortId = content.getCourseCohort().getId();
        accessPolicy.requireActiveCohort(cohortId);
        accessPolicy.assertCanWrite(cohortId, currentUser.getUserId());
    }

    private void requireInteractiveHtmlPermission() {
        interactiveHtmlPermission.require();
    }

    private void requireReadable(CourseContent content) {
        UUID cohortId = content.getCourseCohort().getId();
        accessPolicy.requireActiveCohort(cohortId);
        if (content.getCourseSection() == null) {
            requireCohortReader(cohortId);
        } else {
            sections.getById(content.getCourseSection().getId());
        }
    }

    private void requireCohortReader(UUID courseCohortId) {
        UUID userId = currentUser.getUserId();
        if (!accessPolicy.isTeacherViewer(courseCohortId, userId)
                && !accessPolicy.isStudentViewer(courseCohortId, userId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "User is not allowed to see this Course Cohort");
        }
    }

    private void requireCohortTeacher(UUID courseCohortId) {
        UUID userId = currentUser.getUserId();
        if (!accessPolicy.isTeacherViewer(courseCohortId, userId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only teaching staff can list all sections content");
        }
    }

    private CourseContent requireContent(UUID contentId) {
        return contents.findById(contentId).orElseThrow(CourseContentService::notFound);
    }

    private CourseContent requireRepository(UUID contentId) {
        CourseContent content = requireContent(contentId);
        if (!content.isGithubRepository()) {
            throw ContentInput.badRequest("This content is not a GitHub repository.");
        }
        return content;
    }

    private static CourseContentType toType(CourseContentTypeDto dto) {
        if (dto == null) {
            throw ContentInput.badRequest("The content type is required.");
        }
        return CourseContentType.valueOf(dto.name());
    }

    private void deleteStorageObjectAfterCommit(String key) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    storage.deleteQuietly(key);
                }
            });
        } else {
            storage.deleteQuietly(key);
        }
    }

    private static CourseException notFound() {
        return new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_CONTENT_NOT_FOUND, NOT_FOUND);
    }
}
