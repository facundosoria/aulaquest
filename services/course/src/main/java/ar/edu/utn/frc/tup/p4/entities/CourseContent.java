package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Academic content of a cohort: a file, a link, an external video or a GitHub
 * repository, in the cohort or one of its sections. A file keeps its bytes in
 * the storage under {@link #objectKey}; the others keep {@link #externalUrl}.
 * A repository also keeps the {@link #repository} version it was pinned to.
 */
// The field and factory docs state the contract of each part, so they run long.
@Entity
@Table(name = "course_content")
@Getter
@NoArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.AvoidDuplicateLiterals", "PMD.NullAssignment"})
public class CourseContent {

    /** Maximum characters of the title. */
    public static final int MAX_TITLE_LENGTH = 200;

    /** Maximum characters of the description. */
    public static final int MAX_DESCRIPTION_LENGTH = 2000;

    /** Maximum characters of the stored original file name. */
    public static final int MAX_NAME_LENGTH = 255;

    /** Maximum characters of an external URL. */
    public static final int MAX_URL_LENGTH = 2048;

    /** Length of a SHA-256 in hex. */
    public static final int HASH_LENGTH = 64;

    /** Maximum characters kept of the reason an indexing failed. */
    public static final int REASON_LENGTH = 40;

    /** Maximum characters kept of the sub-reason an indexing failed. */
    public static final int SUB_REASON_LENGTH = 64;

    /** Maximum characters kept of the hint that helps fix an indexing failure. */
    public static final int HINT_LENGTH = 500;

    /** Files the AI tutor reads: documents and rich text (as text) and images (with OCR). */
    public static final Set<String> INDEXABLE_TYPES = Set.of("application/pdf",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "text/csv", "text/plain", "text/markdown", "text/html",
            "image/png", "image/jpeg", "image/webp");

    /** Width of the indexing status column. */
    private static final int INDEXING_COLUMN_LENGTH = 20;

    /** Primary key; also what other teams hold to refer to the content. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Cohort the content belongs to. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_cohort_id", nullable = false)
    private CourseCohort courseCohort;

    /** Section the content is published in; null when it belongs to the cohort itself. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_section_id")
    private CourseSection courseSection;

    /** Kind of content. */
    @Enumerated(EnumType.STRING)
    @Column(name = "content_kind", nullable = false)
    private CourseContentType type;

    /**
     * Monotonic version sent with material events. It changes when the indexed
     * material changes: a new commit, a LINK turned into a repository, or a new
     * repository selection.
     */
    @Column(name = "material_version", nullable = false)
    private int materialVersion = 1;

    /** Optimistic lock protecting concurrent repository refreshes across service instances. */
    @Version
    @Column(name = "row_version", nullable = false)
    private long rowVersion;

    /**
     * Revision exposed to editors: advances with every editorial change (title, description,
     * file or link), not with background updates.
     */
    @Column(name = "edit_revision", nullable = false)
    private long editRevision;

    /** Whether the one-time GitHub repair already handled this historical row. */
    @Column(name = "github_repair_attempted", nullable = false)
    private boolean githubRepairAttempted;

    /** Failed repair attempts, so a one-time job cannot retry a broken row forever. */
    @Column(name = "github_repair_attempts", nullable = false)
    private int githubRepairAttempts;

    /** Title shown to students. */
    @Column(name = "title", nullable = false, length = MAX_TITLE_LENGTH)
    private String title;

    /** Text the teacher wrote about the content; null when there is none. */
    @Column(name = "description", length = MAX_DESCRIPTION_LENGTH)
    private String description;

    /** URL of a link or an external video; null for a file. */
    @Column(name = "external_url", length = MAX_URL_LENGTH)
    private String externalUrl;

    /** Published version of a GITHUB_REPO; null for any other kind. */
    @Embedded
    private RepositoryVersion repository;

    /** URL of the video transcript; only for VIDEO_EXTERNAL; null otherwise. */
    @Column(name = "transcript_url", length = MAX_URL_LENGTH)
    private String transcriptUrl;

    /** Storage object key, generated here and never from the name. Null for a link. */
    @Column(name = "object_key")
    private String objectKey;

    /** Name the uploader gave the file; only names the download. Null for a link. */
    @Column(name = "original_name")
    private String originalName;

    /** MIME type declared at upload and verified against the storage. Null for a link. */
    @Column(name = "content_type")
    private String contentType;

    /** Size in bytes declared at upload and verified in the storage. Null for a link. */
    @Column(name = "size_bytes")
    private Long sizeBytes;

    /** Storage object key awaiting replacement confirmation; null otherwise. */
    @Column(name = "pending_object_key")
    private String pendingObjectKey;

    /** Original file name awaiting replacement confirmation; null otherwise. */
    @Column(name = "pending_original_name")
    private String pendingOriginalName;

    /** MIME type awaiting replacement confirmation; null otherwise. */
    @Column(name = "pending_content_type")
    private String pendingContentType;

    /** Size in bytes awaiting replacement confirmation; null otherwise. */
    @Column(name = "pending_size_bytes")
    private Long pendingSizeBytes;

    /** Title awaiting replacement confirmation; null otherwise. */
    @Column(name = "pending_title", length = MAX_TITLE_LENGTH)
    private String pendingTitle;

    /** Timestamp when file replacement upload was prepared; null otherwise. */
    @Column(name = "pending_upload_datetime")
    private LocalDateTime pendingUploadDatetime;

    /** Whether the content is available. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private CourseContentStatus status;

    /** SHA-256 of the stored bytes, in hex; set when a file is verified. */
    @Column(name = "content_hash", length = HASH_LENGTH)
    private String contentHash;

    /** Indexing by the AI tutor; null when the content is never announced. */
    @Enumerated(EnumType.STRING)
    @Column(name = "indexing_status", length = INDEXING_COLUMN_LENGTH)
    private MaterialIndexingStatus indexingStatus;

    /** Why llm-service gave up; null unless the indexing failed. */
    @Column(name = "indexing_failure_reason", length = REASON_LENGTH)
    private String indexingFailureReason;

    /** Stable sub-code that narrows the failure reason; null unless the indexing failed. */
    @Column(name = "indexing_failure_sub_reason", length = SUB_REASON_LENGTH)
    private String indexingFailureSubReason;

    /** Human-readable hint on how to fix the failure; null unless the indexing failed. */
    @Column(name = "indexing_failure_hint", length = HINT_LENGTH)
    private String indexingFailureHint;

    /** When llm-service last answered; null until then. */
    @Column(name = "indexing_updated_datetime")
    private LocalDateTime indexingUpdatedDatetime;

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** User who published it. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Last update timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** User who last changed the row. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /**
     * Protected for the Hibernate proxy; the static factories build the entity.
     * @param cohort cohort it belongs to
     * @param section section it is published in, or {@code null}
     * @param kind kind of content
     * @param contentTitle title shown to students
     * @param actor user who published it
     */
    protected CourseContent(CourseCohort cohort, CourseSection section, CourseContentType kind,
                            String contentTitle, UUID actor) {
        this.courseCohort = cohort;
        this.courseSection = section;
        this.type = kind;
        this.title = contentTitle;
        this.createdUser = actor;
        this.lastUpdatedUser = actor;
        this.createdDatetime = LocalDateTime.now();
        this.lastUpdatedDatetime = this.createdDatetime;
    }

    /**
     * @param cohort cohort it belongs to
     * @param section section it is published in, or {@code null} for the cohort itself
     * @param contentTitle title shown to students
     * @param info what the file keeps about the object in the storage
     * @param actor user who asked for the upload, once its URL was issued
     * @return the file content, pending until the object is verified
     */
    public static CourseContent pendingFile(CourseCohort cohort, CourseSection section,
                                            String contentTitle, StoredFileInfo info, UUID actor) {
        return pendingFile(cohort, section, contentTitle, info, actor, CourseContentType.FILE);
    }

    /**
     * Creates pending file content with the specified content type.
     * @param cohort cohort it belongs to
     * @param section section it is published in, or {@code null} for the cohort itself
     * @param contentTitle title shown to students
     * @param info metadata for the object in storage
     * @param actor user who asked for the upload
     * @param type file content type, such as a regular or interactive HTML file
     * @return the pending file content
     */
    public static CourseContent pendingFile(CourseCohort cohort, CourseSection section,
                                            String contentTitle, StoredFileInfo info, UUID actor,
                                            CourseContentType type) {
        CourseContent content = new CourseContent(cohort, section, type, contentTitle, actor);
        content.objectKey = info.objectKey();
        content.originalName = info.originalName();
        content.contentType = info.contentType();
        content.sizeBytes = info.sizeBytes();
        content.status = CourseContentStatus.PENDING;
        return content;
    }

    /**
     * @param cohort cohort it belongs to
     * @param section section it is published in, or {@code null}
     * @param contentTitle title shown to students
     * @param info what the file keeps about the object in the storage
     * @param sha256 SHA-256 hash of the verified bytes
     * @param actor user who linked the file
     * @return the ready file content reusing the stored object
     */
    public static CourseContent readyFile(CourseCohort cohort, CourseSection section,
                                          String contentTitle, StoredFileInfo info,
                                          String sha256, UUID actor) {
        return readyFile(cohort, section, contentTitle, info, sha256, actor, CourseContentType.FILE);
    }

    /**
     * Creates ready file content with the specified content type.
     * @param cohort cohort it belongs to
     * @param section section it is published in, or {@code null} for the cohort itself
     * @param contentTitle title shown to students
     * @param info metadata for the object in storage
     * @param sha256 SHA-256 hash of the verified bytes
     * @param actor user who linked the file
     * @param type file content type, such as a regular or interactive HTML file
     * @return the ready file content
     */
    public static CourseContent readyFile(CourseCohort cohort, CourseSection section,
                                          String contentTitle, StoredFileInfo info, String sha256, UUID actor,
                                          CourseContentType type) {
        CourseContent content = new CourseContent(cohort, section, type, contentTitle, actor);
        content.objectKey = info.objectKey();
        content.originalName = info.originalName();
        content.contentType = info.contentType();
        content.sizeBytes = info.sizeBytes();
        content.status = CourseContentStatus.READY;
        content.registerVerifiedBytes(sha256);
        return content;
    }

    /**
     * @param cohort cohort it belongs to
     * @param section section it is published in, or {@code null} for the cohort itself
     * @param contentTitle title shown to students
     * @param link kind and already validated URL of the link or external video
     * @param actor user who published it
     * @return the content, available at once; the AI tutor still has to read the page
     */
    public static CourseContent external(CourseCohort cohort, CourseSection section, String contentTitle,
                                         ExternalLink link, UUID actor) {
        return external(cohort, section, contentTitle, link, actor, null);
    }

    /**
     * @param cohort cohort it belongs to
     * @param section section it is published in, or {@code null} for the cohort itself
     * @param contentTitle title shown to students
     * @param link kind and already validated URL of the link or external video
     * @param actor user who published it
     * @param transcriptUrl URL of the video transcript; only for VIDEO_EXTERNAL
     * @return the content, available at once; the AI tutor still has to read the page
     */
    public static CourseContent external(CourseCohort cohort, CourseSection section, String contentTitle,
                                         ExternalLink link, UUID actor, String transcriptUrl) {
        CourseContent content = new CourseContent(cohort, section, link.kind(), contentTitle, actor);
        content.externalUrl = link.url();
        content.transcriptUrl = transcriptUrl;
        content.status = CourseContentStatus.READY;
        content.indexingStatus = MaterialIndexingStatus.PENDING;
        content.indexingUpdatedDatetime = LocalDateTime.now();
        return content;
    }

    /**
     * @param cohort cohort it belongs to
     * @param section section it is published in, or {@code null} for the cohort itself
     * @param contentTitle title shown to students
     * @param version the repository and the commit it was pinned to
     * @param actor user who published it
     * @return the content, available at once; a public one is announced to the
     *         AI tutor as a repository, a private one is not, since the tutor cannot open it
     */
    public static CourseContent githubRepository(CourseCohort cohort, CourseSection section,
                                                 String contentTitle, RepositoryVersion version, UUID actor) {
        if (!version.isPrivate()) {
            CourseContent content = external(cohort, section, contentTitle,
                    new ExternalLink(CourseContentType.GITHUB_REPO, version.permalink()), actor);
            content.repository = version;
            return content;
        }
        CourseContent content = new CourseContent(cohort, section, CourseContentType.GITHUB_REPO,
                contentTitle, actor);
        content.externalUrl = version.permalink();
        content.status = CourseContentStatus.READY;
        content.repository = version;
        return content;
    }

    /**
     * Moves a GITHUB_REPO to another commit of its repository.
     *
     * @param version the repository and its new commit
     * @param actor user who refreshed it
     */
    public void repin(RepositoryVersion version, UUID actor) {
        boolean newCommit = repository == null
                || !repository.commitSha().equalsIgnoreCase(version.commitSha());
        this.repository = version;
        this.externalUrl = version.permalink();
        if (newCommit) {
            this.materialVersion++;
            this.editRevision++;
        }
        this.lastUpdatedUser = actor;
        this.lastUpdatedDatetime = LocalDateTime.now();
    }

    /**
     * Adopts an existing historical GitHub link as a pinned repository. This is
     * deliberately restricted to the repair job; ordinary publishing uses the
     * repository factory above.
     *
     * @param version resolved immutable repository version
     * @param actor service actor performing the one-off repair
     */
    public void adoptRepository(RepositoryVersion version, UUID actor) {
        if (type != CourseContentType.LINK) {
            throw new IllegalStateException("Only a historical LINK can be adopted as a repository.");
        }
        this.type = CourseContentType.GITHUB_REPO;
        this.repository = version;
        this.externalUrl = version.permalink();
        // The source kind changed: a future announcement must not reuse the LINK version.
        this.materialVersion++;
        this.editRevision++;
        this.lastUpdatedUser = actor;
        this.lastUpdatedDatetime = LocalDateTime.now();
        if (version.isPrivate()) {
            stopAnnouncing();
        } else {
            announce();
        }
    }

    /** Starts a new indexing attempt and clears any result from a prior material version. */
    public void announce() {
        indexingStatus = MaterialIndexingStatus.PENDING;
        indexingFailureReason = null;
        indexingFailureSubReason = null;
        indexingFailureHint = null;
        indexingUpdatedDatetime = LocalDateTime.now();
    }

    /** Re-announces a retired repository, even when its commit did not change. */
    public void reannounce() {
        materialVersion++;
        announce();
    }

    /** Stops announcing this material when it is no longer publicly indexable. */
    @SuppressWarnings("PMD.NullAssignment")
    public void stopAnnouncing() {
        indexingStatus = null;
        indexingFailureReason = null;
        indexingFailureSubReason = null;
        indexingFailureHint = null;
        indexingUpdatedDatetime = LocalDateTime.now();
    }

    /** Registers one failed repair attempt, so the job can bound its retries. */
    public void registerGithubRepairAttempt() {
        githubRepairAttempts++;
        lastUpdatedDatetime = LocalDateTime.now();
    }

    /** Marks a historical GitHub row as handled so the repair job can continue its batch. */
    public void markGithubRepairAttempted() {
        githubRepairAttempted = true;
        lastUpdatedDatetime = LocalDateTime.now();
    }

    /**
     * Marks the file as verified.
     *
     * @param actor user who confirmed it
     */
    public void markReady(UUID actor) {
        this.status = CourseContentStatus.READY;
        this.lastUpdatedUser = actor;
        this.lastUpdatedDatetime = LocalDateTime.now();
    }

    /**
     * @return true when the MIME type is one the AI tutor reads
     */
    public boolean isIndexable() {
        return contentType != null && INDEXABLE_TYPES.contains(contentType.toLowerCase(Locale.ROOT));
    }

    /**
     * Keeps the hash of the verified bytes; a document is left awaiting indexing.
     *
     * @param sha256 SHA-256 of the stored object, in hex
     */
    public void registerVerifiedBytes(String sha256) {
        this.contentHash = sha256;
        if (isIndexable()) {
            this.indexingStatus = MaterialIndexingStatus.PENDING;
            this.indexingUpdatedDatetime = LocalDateTime.now();
        }
    }

    /**
     * Preserves the material revision while keeping the cloned row independent.
     * @param source material whose revision is copied
     */
    public void preserveMaterialVersionFrom(CourseContent source) {
        this.materialVersion = source.materialVersion;
    }

    /**
     * Copies what describes a content to its clone, so the clone reads the same.
     * @param source content whose description is copied
     */
    public void preserveDescriptionFrom(CourseContent source) {
        this.description = source.description;
    }

    /**
     * Changes what describes the content. Nothing that is indexed changes: not the
     * file, not the link and not the material version, so the AI tutor is not told.
     * When a replacement is pending, the new title also becomes its pending title so
     * confirmation cannot overwrite the latest edit with an older title.
     *
     * @param newTitle new title, or {@code null} to keep the current one
     * @param newDescription new description, or {@code null} to keep it; a blank one clears it
     * @param actor user who edited it
     */
    @SuppressWarnings({"PMD.NullAssignment", "PMD.AvoidDuplicateLiterals"})
    public void edit(String newTitle, String newDescription, UUID actor) {
        if (newTitle != null) {
            this.title = newTitle;
            if (hasPendingReplacement()) {
                this.pendingTitle = newTitle;
            }
        }
        if (newDescription != null) {
            this.description = blankToNull(newDescription);
        }
        this.lastUpdatedUser = actor;
        this.lastUpdatedDatetime = LocalDateTime.now();
        this.editRevision++;
    }

    /** @return revision used by the title and description edit endpoint */
    public long getEditRevision() {
        return editRevision;
    }

    private static String blankToNull(String text) {
        return text.isBlank() ? null : text;
    }

    /** Increments the monotonic material version counter. */
    public void incrementMaterialVersion() {
        this.materialVersion++;
    }

    /**
     * @return true when a file replacement upload has been prepared but not confirmed
     */
    public boolean hasPendingReplacement() {
        return this.pendingObjectKey != null;
    }

    /**
     * Clears pending replacement data without modifying current published fields.
     */
    public void clearPendingReplacement() {
        this.pendingObjectKey = null;
        this.pendingOriginalName = null;
        this.pendingContentType = null;
        this.pendingSizeBytes = null;
        this.pendingTitle = null;
        this.pendingUploadDatetime = null;
    }

    /**
     * Prepares replacement of a FILE with new file metadata awaiting upload.
     * The existing file remains active and READY until confirmation.
     *
     * @param info new stored file info
     * @param newTitle optional updated title, or null to keep current
     * @param actor user initiating replacement
     */
    public void prepareFileReplacement(StoredFileInfo info, String newTitle, UUID actor) {
        if (!isFile()) {
            throw new IllegalStateException("Only a FILE can receive a file replacement.");
        }
        this.pendingObjectKey = info.objectKey();
        this.pendingOriginalName = info.originalName();
        this.pendingContentType = info.contentType();
        this.pendingSizeBytes = info.sizeBytes();
        this.pendingTitle = (newTitle != null && !newTitle.isBlank()) ? newTitle : null;
        this.pendingUploadDatetime = LocalDateTime.now();
        this.editRevision++;
        this.lastUpdatedUser = actor;
        this.lastUpdatedDatetime = LocalDateTime.now();
    }

    /**
     * Applies verified replacement file data to the active resource and increments material version.
     *
     * @param verifiedHash SHA-256 of the new file
     * @param actor user confirming the replacement
     */
    public void applyPendingReplacement(String verifiedHash, UUID actor) {
        if (!hasPendingReplacement()) {
            throw new IllegalStateException("No pending replacement to apply.");
        }
        this.objectKey = this.pendingObjectKey;
        this.originalName = this.pendingOriginalName;
        this.contentType = this.pendingContentType;
        this.sizeBytes = this.pendingSizeBytes;
        if (this.pendingTitle != null && !this.pendingTitle.isBlank()) {
            this.title = this.pendingTitle;
        }
        this.contentHash = verifiedHash;
        this.materialVersion++;
        this.editRevision++;
        this.lastUpdatedUser = actor;
        this.lastUpdatedDatetime = LocalDateTime.now();
        if (isIndexable()) {
            announce();
        } else {
            stopAnnouncing();
        }
        clearPendingReplacement();
    }

    /**
     * Replaces the URL of an external LINK or VIDEO_EXTERNAL content.
     *
     * @param newUrl new external url
     * @param newTranscriptUrl new transcript url (only for VIDEO_EXTERNAL)
     * @param newTitle optional updated title, or null to keep current
     * @param actor user performing replacement
     */
    public void replaceExternal(String newUrl, String newTranscriptUrl, String newTitle, UUID actor) {
        if (isFile() || isGithubRepository()) {
            throw new IllegalStateException("Only a LINK or VIDEO_EXTERNAL can be replaced with an external URL.");
        }
        if (newTitle != null && !newTitle.isBlank()) {
            this.title = newTitle;
        }
        this.externalUrl = newUrl;
        if (type == CourseContentType.VIDEO_EXTERNAL
                && newTranscriptUrl != null && !newTranscriptUrl.isBlank()) {
            this.transcriptUrl = newTranscriptUrl;
        }
        this.materialVersion++;
        this.editRevision++;
        this.lastUpdatedUser = actor;
        this.lastUpdatedDatetime = LocalDateTime.now();
        announce();
    }

    /** Records that the AI tutor indexed the file; a failure it had is forgotten. */
    @SuppressWarnings("PMD.NullAssignment")
    public void markIndexed() {
        this.indexingStatus = MaterialIndexingStatus.INDEXED;
        this.indexingFailureReason = null;
        this.indexingFailureSubReason = null;
        this.indexingFailureHint = null;
        this.indexingUpdatedDatetime = LocalDateTime.now();
    }

    /**
     * Records that the AI tutor gave up.
     *
     * @param reason code llm-service gave, cut to what the column holds
     */
    public void markIndexingFailed(String reason) {
        markIndexingFailed(reason, null, null);
    }

    /**
     * Records that the AI tutor gave up, with the detail a teacher can use to fix it.
     *
     * @param reason stable code llm-service gave, cut to what the column holds
     * @param subReason stable sub-code that narrows the reason, or null
     * @param hint human-readable hint on how to fix it, or null
     */
    public void markIndexingFailed(String reason, String subReason, String hint) {
        this.indexingStatus = MaterialIndexingStatus.FAILED;
        this.indexingFailureReason = cut(reason, REASON_LENGTH);
        this.indexingFailureSubReason = cut(subReason, SUB_REASON_LENGTH);
        this.indexingFailureHint = cut(hint, HINT_LENGTH);
        this.indexingUpdatedDatetime = LocalDateTime.now();
    }

    private static String cut(String value, int maxLength) {
        return value == null || value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    /**
     * @return true when the file was announced to the AI tutor
     */
    public boolean isAnnounced() {
        return indexingStatus != null;
    }

    /**
     * @return true when the AI tutor gave up on the announced version, so it may be announced again
     */
    public boolean isIndexingFailed() {
        return indexingStatus == MaterialIndexingStatus.FAILED;
    }

    /**
     * @return true once the content is available
     */
    public boolean isReady() {
        return status == CourseContentStatus.READY;
    }

    /**
     * @return true when the content is a file stored in the object storage
     */
    public boolean isFile() {
        return type == CourseContentType.FILE || type == CourseContentType.HTML_INTERACTIVE;
    }

    /**
     * @return true when the content is a GitHub repository with a saved file tree
     */
    public boolean isGithubRepository() {
        return type == CourseContentType.GITHUB_REPO;
    }

    /** Fills the timestamps for a row built without the factories. */
    @PrePersist
    void prePersist() {
        if (createdDatetime == null) {
            createdDatetime = LocalDateTime.now();
        }
        if (lastUpdatedDatetime == null) {
            lastUpdatedDatetime = createdDatetime;
        }
    }
}
