package ar.edu.utn.frc.tup.p4.services.courseimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.controllers.CourseContentsApiController;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentCreatedResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseContentRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortImport;
import ar.edu.utn.frc.tup.p4.entities.CohortImportStep;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentImportRef;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.mappers.CourseContentMapper;
import ar.edu.utn.frc.tup.p4.repositories.CohortImportRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortImportStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentImportRefRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.CourseImportService;
import ar.edu.utn.frc.tup.p4.services.content.CourseContentResponseService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

class CourseContentImportServiceTest {

    private final UUID importId = UUID.randomUUID();
    private final UUID cohortId = UUID.randomUUID();

    private CourseContentResponseService contents;
    private CourseContentRepository contentRepository;
    private CourseContentMapper mapper;
    private CourseContentImportRefRepository refs;
    private CohortImportStepRepository steps;
    private CohortImportRepository imports;
    private CourseImportService importService;
    private CohortImport item;
    private CohortImportStep step;
    private CourseContentImportService service;
    private CourseImportDocument document;

    @BeforeEach
    void setUp() {
        contents = mock(CourseContentResponseService.class);
        contentRepository = mock(CourseContentRepository.class);
        mapper = mock(CourseContentMapper.class);
        refs = mock(CourseContentImportRefRepository.class);
        steps = mock(CohortImportStepRepository.class);
        importService = mock(CourseImportService.class);
        document = new CourseImportDocument(new ObjectMapper());
        CurrentUserProvider users = mock(CurrentUserProvider.class);
        when(users.getUserId()).thenReturn(UUID.randomUUID());
        imports = mock(CohortImportRepository.class);
        service = new CourseContentImportService(contents, contentRepository, mapper,
                new CourseImportStores(refs, imports, steps), importService, document, users);
        item = new CohortImport();
        item.setImportId(importId);
        item.setCohortId(cohortId);
        item.setStatus("IN_PROGRESS");
        item.setMaterialIds(new LinkedHashMap<>());
        when(importService.require(importId, false)).thenReturn(item);
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(item));
        step = new CohortImportStep();
        step.setStepKey("github:m2");
        step.setStatus("PENDING");
        when(steps.findById(any())).thenReturn(Optional.of(step));
        when(steps.findAllByImportIdOrderByStepKey(importId)).thenReturn(List.of(step));
        when(refs.findById(any())).thenReturn(Optional.empty());
        when(refs.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
    }

    private static CreateCourseContentRequestDto repo(String url) {
        CreateCourseContentRequestDto request = new CreateCourseContentRequestDto();
        request.setType(CourseContentTypeDto.GITHUB_REPO);
        request.setTitle("Repo");
        request.setExternalUrl(url);
        return request;
    }

    @Test
    void firstCallCreatesAndCompletesTheGithubStep() {
        UUID contentId = UUID.randomUUID();
        when(contents.create(eq(cohortId), any())).thenReturn(
                new CourseContentCreatedResponseDto().content(new CourseContentResponseDto().id(contentId)));

        service.create(cohortId, repo("https://github.com/a/b"), importId, "m2");

        assertThat(step.getStatus()).isEqualTo("COMPLETED");
        assertThat(step.getResourceId()).isEqualTo(contentId.toString());
        assertThat(item.getMaterialIds()).containsEntry("m2", contentId.toString());
        verify(refs, org.mockito.Mockito.times(2)).saveAndFlush(any(CourseContentImportRef.class));
    }

    @Test
    void replayReturnsTheStoredContentEvenIfTheFirstResponseWasLost() {
        UUID contentId = UUID.randomUUID();
        CourseContentImportRef ref = new CourseContentImportRef();
        ref.setMaterialRef("m2");
        ref.setContentId(contentId);
        ref.setRequestHash(document.hashValue(fingerprint("https://github.com/a/b")));
        when(refs.findById(any())).thenReturn(Optional.of(ref));
        CourseContent content = mock(CourseContent.class);
        when(contentRepository.findById(contentId)).thenReturn(Optional.of(content));
        CourseContentCreatedResponseDto stored = new CourseContentCreatedResponseDto();
        when(mapper.mapCreated(any())).thenReturn(stored);

        assertThat(service.create(cohortId, repo("https://github.com/a/b"), importId, "m2")).isSameAs(stored);
        verify(contents, never()).create(any(), any());

        CourseException conflict = assertThrows(CourseException.class,
                () -> service.create(cohortId, repo("https://github.com/a/other"), importId, "m2"));
        assertThat(conflict.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_IDEMPOTENCY_CONFLICT);
    }

    @Test
    void aMaterialThatIsNotAGithubStepOfTheImportIsRejected() {
        when(steps.findById(any())).thenReturn(Optional.empty());
        CourseException unknown = assertThrows(CourseException.class,
                () -> service.create(cohortId, repo("https://github.com/a/b"), importId, "zz"));
        assertThat(unknown.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_UNKNOWN_STEP);
    }

    @Test
    void githubRateLimitIsRetryableWithRetryAfter() {
        when(contents.create(eq(cohortId), any())).thenThrow(new CourseException(HttpStatus.SERVICE_UNAVAILABLE,
                CourseErrorCodeDto.COURSE_GITHUB_RATE_LIMITED, Map.of("retry_after_seconds", 42L), "limited"));

        CourseException limited = assertThrows(CourseException.class,
                () -> service.create(cohortId, repo("https://github.com/a/b"), importId, "m2"));

        assertThat(limited.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_GITHUB_RATE_LIMITED);
        assertThat(limited.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(limited.getParams()).containsEntry("retry_after_seconds", 42L);
    }

    @Test
    void urlPermissionAndTokenErrorsAreUnresolved() {
        when(contents.create(eq(cohortId), any())).thenThrow(new CourseException(HttpStatus.UNPROCESSABLE_ENTITY,
                CourseErrorCodeDto.COURSE_REPOSITORY_NOT_FOUND, Map.of(), "missing"));

        CourseException unresolved = assertThrows(CourseException.class,
                () -> service.create(cohortId, repo("https://github.com/a/b"), importId, "m2"));

        assertThat(unresolved.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_GITHUB_UNRESOLVED);
        assertThat(unresolved.getParams()).containsEntry("cause", "COURSE_REPOSITORY_NOT_FOUND");
    }

    @Test
    void withoutImportHeadersTheControllerUsesTheOriginalCreation() {
        CourseContentCreatedResponseDto plain = new CourseContentCreatedResponseDto();
        when(contents.create(eq(cohortId), any())).thenReturn(plain);
        CourseContentsApiController controller =
                new CourseContentsApiController(contents, service, new CurrentUserProvider());
        assertThat(controller.createCourseContent(cohortId, repo("https://github.com/a/b"), null, null).getBody())
                .isSameAs(plain);
        verify(importService, never()).require(any(), org.mockito.ArgumentMatchers.anyBoolean());
        verify(refs, never()).saveAndFlush(any());
    }

    @Test
    void theImportRowIsLockedOnlyAfterGithubAnswered() {
        UUID contentId = UUID.randomUUID();
        when(contents.create(eq(cohortId), any())).thenReturn(
                new CourseContentCreatedResponseDto().content(new CourseContentResponseDto().id(contentId)));

        service.create(cohortId, repo("https://github.com/a/b"), importId, "m2");

        InOrder order = org.mockito.Mockito.inOrder(importService, refs, contents, imports);
        order.verify(importService).require(importId, false);
        order.verify(refs).saveAndFlush(any());
        order.verify(contents).create(eq(cohortId), any());
        order.verify(imports).findLockedByImportId(importId);
        verify(importService, never()).require(importId, true);
    }

    @Test
    void aConcurrentDuplicateAnswers409WithoutCallingGithub() {
        when(refs.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate key"));

        CourseException conflict = assertThrows(CourseException.class,
                () -> service.create(cohortId, repo("https://github.com/a/b"), importId, "m2"));

        assertThat(conflict.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_IDEMPOTENCY_CONFLICT);
        verify(contents, never()).create(any(), any());
    }

    @Test
    void aDeletedMaterialIsCreatedAgain() {
        CourseContentImportRef stale = new CourseContentImportRef();
        stale.setMaterialRef("m2");
        stale.setContentId(UUID.randomUUID());
        stale.setRequestHash(document.hashValue(fingerprint("https://github.com/a/b")));
        when(refs.findById(any())).thenReturn(Optional.of(stale));
        when(contentRepository.findById(stale.getContentId())).thenReturn(Optional.empty());
        UUID contentId = UUID.randomUUID();
        when(contents.create(eq(cohortId), any())).thenReturn(
                new CourseContentCreatedResponseDto().content(new CourseContentResponseDto().id(contentId)));

        service.create(cohortId, repo("https://github.com/a/b"), importId, "m2");

        verify(refs).delete(stale);
        verify(contents).create(eq(cohortId), any());
        assertThat(step.getResourceId()).isEqualTo(contentId.toString());
    }

    private static Map<String, Object> fingerprint(String url) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("type", "GITHUB_REPO");
        value.put("title", "Repo");
        value.put("url", url);
        value.put("section", null);
        value.put("include", List.of());
        value.put("exclude", List.of());
        return value;
    }
}
