package ar.edu.utn.frc.tup.p4.services.courseimport;

import ar.edu.utn.frc.tup.p4.dtos.CourseContentCreatedResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseContentRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortImport;
import ar.edu.utn.frc.tup.p4.entities.CohortImportStep;
import ar.edu.utn.frc.tup.p4.entities.CohortImportStepId;
import ar.edu.utn.frc.tup.p4.entities.CourseContentImportRef;
import ar.edu.utn.frc.tup.p4.entities.CourseContentImportRefId;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseImportRateLimitedException;
import ar.edu.utn.frc.tup.p4.mappers.CourseContentMapper;
import ar.edu.utn.frc.tup.p4.repositories.CohortImportRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortImportStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentImportRefRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.CourseImportService;
import ar.edu.utn.frc.tup.p4.services.content.CourseContentResponseService;
import ar.edu.utn.frc.tup.p4.services.content.CreatedContent;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code POST /course-cohorts/{id}/contents} on behalf of a course import: idempotent
 * per {@code (import_id, material_ref)}. The idempotency row is written and flushed
 * before GitHub is called and commits together with the content, so a replay after a
 * lost response returns the content already created, and a concurrent duplicate waits
 * on the primary key instead of creating a second content.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CourseContentImportService {

    /** GitHub failures a professor must fix: never retried automatically. */
    private static final Set<CourseErrorCodeDto> UNRESOLVED = Set.of(
            CourseErrorCodeDto.COURSE_REPOSITORY_URL_INVALID,
            CourseErrorCodeDto.COURSE_REPOSITORY_NOT_FOUND,
            CourseErrorCodeDto.COURSE_REPOSITORY_REF_NOT_FOUND,
            CourseErrorCodeDto.COURSE_REPOSITORY_TOKEN_INVALID,
            CourseErrorCodeDto.COURSE_REPOSITORY_TOKEN_REJECTED,
            CourseErrorCodeDto.COURSE_REPOSITORY_TOKEN_REQUIRED,
            CourseErrorCodeDto.COURSE_REPOSITORY_TOO_LARGE,
            CourseErrorCodeDto.COURSE_REPOSITORY_SELECTION_INVALID,
            CourseErrorCodeDto.COURSE_REPOSITORY_SELECTION_EMPTY);

    /** Param carrying the seconds to wait; the handler also sends it as Retry-After. */
    public static final String RETRY_AFTER_PARAM = "retry_after_seconds";

    /** Wait used when GitHub gave no reset time. */
    private static final long DEFAULT_RETRY_AFTER_SECONDS = 60L;

    /** The contents. */
    private final CourseContentResponseService contents;
    /** The content repository. */
    private final CourseContentRepository contentRepository;
    /** The content mapper. */
    private final CourseContentMapper contentMapper;
    /** The refs. */
    private final CourseContentImportRefRepository refs;
    /** The imports. */
    private final CohortImportRepository imports;
    /** The steps. */
    private final CohortImportStepRepository steps;
    /** The import service. */
    private final CourseImportService importService;
    /** The document. */
    private final CourseImportDocument document;
    /** The users. */
    private final CurrentUserProvider users;

    /**
     * Creates the service.
     * @param contentService content creation
     * @param repository content persistence
     * @param mapper content mapper
     * @param stores import persistence
     * @param courseImports import access rules
     * @param importDocument canonical hashing
     * @param currentUser authenticated user
     */
    public CourseContentImportService(CourseContentResponseService contentService, CourseContentRepository repository,
            CourseContentMapper mapper, CourseImportStores stores, CourseImportService courseImports,
            CourseImportDocument importDocument, CurrentUserProvider currentUser) {
        this.contents = contentService;
        this.contentRepository = repository;
        this.contentMapper = mapper;
        this.refs = stores.refs();
        this.imports = stores.imports();
        this.steps = stores.steps();
        this.importService = courseImports;
        this.document = importDocument;
        this.users = currentUser;
    }

    /**
     * Publishes a GITHUB_REPO material on behalf of an import, idempotent per
     * {@code (import_id, material_ref)}. The import row is never locked during the
     * GitHub call: the idempotency row is inserted and flushed first, so a concurrent
     * request with the same key waits on its primary key and then answers 409 (its
     * retry replays); a GitHub failure rolls the row back, so a retry starts clean.
     * The import row is locked only at the end, to record the result.
     * @param cohortId cohort identifier
     * @param request content request
     * @param importId course import
     * @param materialRef material ref inside the import
     * @return created (or replayed) content
     */
    @Transactional
    public CourseContentCreatedResponseDto create(UUID cohortId, CreateCourseContentRequestDto request,
            UUID importId, String materialRef) {
        if (importId == null || materialRef == null || materialRef.isBlank()) {
            throw CourseImportErrors.of(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_IMPORT_INVALID, "path",
                    "X-Course-Import-Id", "X-Course-Import-Id and X-Course-Import-Material-Ref go together");
        }
        CohortImport item = importService.require(importId, false);
        if (!cohortId.equals(item.getCohortId())) {
            throw CourseImportErrors.of(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_IMPORT_INVALID, "path",
                    "courseCohortId", "The cohort does not belong to the import");
        }
        String stepKey = "github:" + materialRef;
        if (steps.findById(new CohortImportStepId(importId, stepKey)).isEmpty()) {
            throw CourseImportErrors.of(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_IMPORT_UNKNOWN_STEP,
                    "step_key", stepKey, "The material is not a GITHUB_REPO of the import");
        }
        String hash = document.hashValue(fingerprint(request));
        Optional<CourseContentImportRef> existing = refs.findById(new CourseContentImportRefId(importId, materialRef));
        if (existing.isPresent()) {
            Optional<CourseContentCreatedResponseDto> replayed = replay(existing.get(), hash);
            if (replayed.isPresent()) {
                return replayed.get();
            }
            // The material was deleted after it was created: forget the stale record and create it again.
            refs.delete(existing.get());
            refs.flush();
        }
        CourseContentImportRef ref = new CourseContentImportRef();
        ref.setImportId(importId);
        ref.setMaterialRef(materialRef);
        ref.setRequestHash(hash);
        ref.setCreatedBy(users.getUserId());
        ref.setCreatedAt(LocalDateTime.now());
        try {
            ref = refs.saveAndFlush(ref);
        } catch (DataIntegrityViolationException concurrent) {
            throw CourseImportErrors.of(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_IMPORT_IDEMPOTENCY_CONFLICT,
                    "material_ref", materialRef, "The material is being created by another request; retry to replay it",
                    concurrent);
        }

        CourseContentCreatedResponseDto created;
        try {
            created = contents.create(cohortId, request);
        } catch (CourseException failure) {
            throw translate(failure);
        }
        UUID contentId = created.getContent().getId();
        ref.setContentId(contentId);
        refs.saveAndFlush(ref);
        record(importId, stepKey, materialRef, contentId);
        return created;
    }

    private void record(UUID importId, String stepKey, String materialRef, UUID contentId) {
        CohortImport locked = imports.findLockedByImportId(importId).orElseThrow();
        CohortImportStep step = steps.findById(new CohortImportStepId(importId, stepKey)).orElseThrow();
        step.setStatus(CourseImportService.COMPLETED);
        step.setResourceId(contentId.toString());
        step.setErrorCode(null);
        step.setUpdatedAt(LocalDateTime.now());
        steps.save(step);
        Map<String, String> materialIds = new LinkedHashMap<>(locked.getMaterialIds());
        materialIds.put(materialRef, contentId.toString());
        locked.setMaterialIds(materialIds);
        locked.setStatus(CourseImportService.nextStatus(locked.getStatus(),
                steps.findAllByImportIdOrderByStepKey(importId).stream().map(CohortImportStep::getStatus).toList()));
        locked.setUpdatedAt(LocalDateTime.now());
        imports.save(locked);
    }

    private Optional<CourseContentCreatedResponseDto> replay(CourseContentImportRef ref, String hash) {
        if (!ref.getRequestHash().equals(hash)) {
            throw CourseImportErrors.of(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_IMPORT_IDEMPOTENCY_CONFLICT,
                    "material_ref", ref.getMaterialRef(), "The material was already created with a different request");
        }
        if (ref.getContentId() == null) {
            return Optional.empty();
        }
        return contentRepository.findById(ref.getContentId())
                .map(content -> contentMapper.mapCreated(new CreatedContent(content, null)));
    }

    /**
     * Maps a GitHub failure to the import codes: a rate limit is retryable with
     * {@code retry_after_seconds}; URL, permission and token errors are not.
     * @param failure failure of the content creation
     * @return failure to throw
     */
    static CourseException translate(CourseException failure) {
        if (failure.getCode() == CourseErrorCodeDto.COURSE_GITHUB_RATE_LIMITED) {
            Object retry = failure.getParams().get(RETRY_AFTER_PARAM);
            long seconds = retry instanceof Number number ? number.longValue() : DEFAULT_RETRY_AFTER_SECONDS;
            return new CourseImportRateLimitedException(seconds, failure.getDetail(), failure);
        }
        if (UNRESOLVED.contains(failure.getCode())) {
            Map<String, Object> params = new LinkedHashMap<>(failure.getParams());
            params.put("cause", failure.getCode().getValue());
            return new CourseException(failure.getStatus(), CourseErrorCodeDto.COURSE_IMPORT_GITHUB_UNRESOLVED,
                    params, failure.getDetail(), failure);
        }
        return failure;
    }

    private static Map<String, Object> fingerprint(CreateCourseContentRequestDto request) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("type", request.getType() == null ? null : request.getType().getValue());
        value.put("title", request.getTitle());
        value.put("url", request.getExternalUrl());
        value.put("section", request.getCourseSectionId());
        value.put("include", request.getIncludePaths() == null ? List.of() : request.getIncludePaths());
        value.put("exclude", request.getExcludePaths() == null ? List.of() : request.getExcludePaths());
        return value;
    }
}
