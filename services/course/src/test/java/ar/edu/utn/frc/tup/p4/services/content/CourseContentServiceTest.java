package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.clients.GitHubToken;
import ar.edu.utn.frc.tup.p4.clients.GitHubTree;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseContentRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.ReplaceCourseContentRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseContentType;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.ExternalLink;
import ar.edu.utn.frc.tup.p4.entities.MaterialIndexingStatus;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.entities.StoredFileInfo;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialPublished;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialRetired;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.CourseSectionService;
import ar.edu.utn.frc.tup.p4.services.SectionAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import ar.edu.utn.frc.tup.p4.services.storage.PresignedUpload;
import ar.edu.utn.frc.tup.p4.services.storage.StoredObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Covers the rules of the content service: who publishes, what is accepted, who reads. */
class CourseContentServiceTest {

    /** The caller. */
    private static final UUID USER = UUID.randomUUID();

    /** One megabyte. */
    private static final long MB = 1024L * 1024;

    /** Commit a published repository is pinned to. */
    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    /** Content persistence. */
    private CourseContentRepository contents;

    /** Object storage. */
    private ObjectStorageService storage;

    /** Section reads. */
    private CourseSectionService sections;

    /** Cohort authorization. */
    private SectionAccessPolicy policy;

    /** Cohort the tests work on. */
    private CourseCohort cohort;

    /** Section of that cohort. */
    private CourseSection section;

    /** Tells the AI tutor which files to read or forget. */
    private CourseMaterialEvents materialEvents;

    /** Pins GitHub repositories. */
    private RepositorySnapshotService repositories;

    private RepositoryRefreshService repositoryRefreshes;

    private PermissionEvaluator permissionEvaluator;

    private AuthzProperties authzProperties;

    /** Service under test. */
    private CourseContentService service;

    @BeforeEach
    void setUp() {
        contents = mock(CourseContentRepository.class);
        storage = mock(ObjectStorageService.class);
        sections = mock(CourseSectionService.class);
        policy = mock(SectionAccessPolicy.class);
        materialEvents = mock(CourseMaterialEvents.class);
        repositories = mock(RepositorySnapshotService.class);
        repositoryRefreshes = mock(RepositoryRefreshService.class);
        CurrentUserProvider user = mock(CurrentUserProvider.class);
        when(user.getUserId()).thenReturn(USER);
        permissionEvaluator = mock(PermissionEvaluator.class);
        authzProperties = new AuthzProperties();
        authzProperties.setMode(AuthzProperties.Mode.ON);
        authzProperties.setUsersBaseUrl("http://users");
        @SuppressWarnings("unchecked")
        ObjectProvider<PermissionEvaluator> evaluatorProvider = mock(ObjectProvider.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AuthzProperties> propertiesProvider = mock(ObjectProvider.class);
        when(evaluatorProvider.getIfAvailable()).thenReturn(permissionEvaluator);
        when(propertiesProvider.getIfAvailable()).thenReturn(authzProperties);
        InteractiveHtmlPermission htmlPermission = new InteractiveHtmlPermission(evaluatorProvider,
                propertiesProvider);

        cohort = new CourseCohort();
        ReflectionTestUtils.setField(cohort, "id", UUID.randomUUID());
        section = new CourseSection(cohort, "S", "d", 0);
        ReflectionTestUtils.setField(section, "id", UUID.randomUUID());
        when(policy.requireActiveCohort(cohort.getId())).thenReturn(cohort);
        when(sections.getById(section.getId())).thenReturn(section);
        when(contents.save(any(CourseContent.class))).thenAnswer(call -> call.getArgument(0));
        when(contents.saveAndFlush(any(CourseContent.class))).thenAnswer(call -> call.getArgument(0));
        when(storage.presignUpload(anyString(), anyString(), anyLong(), any()))
                .thenReturn(new PresignedUpload("https://u", "k", Instant.now().plusSeconds(300)));
        when(repositories.save(any(CourseContent.class), any(), any())).thenAnswer(call -> call.getArgument(0));
        when(repositories.copy(any(CourseContent.class), any())).thenAnswer(call -> call.getArgument(0));
        service = new CourseContentService(contents, storage, sections, policy, user, materialEvents,
                repositories);
        service.setInteractiveHtmlPermission(htmlPermission);
        service.setRepositoryRefreshes(repositoryRefreshes);
        setAuthzRoles("PROFESSOR");
    }

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    private void setAuthzRoles(String roles) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-User-Id", USER.toString());
        request.addHeader("X-Organization-Id", UUID.randomUUID().toString());
        request.addHeader("X-User-Roles", roles);
        request.addHeader("X-Principal-Type", "user");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    // ---------------------------------------------------------------- publishing files

    @ParameterizedTest
    @CsvSource({
            "informe.pdf, application/pdf, 20971520",
            "tp.docx, application/vnd.openxmlformats-officedocument.wordprocessingml.document, 1",
            "notas.csv, text/csv, 1000",
            "foto.png, image/png, 5242880",
            "foto.jpg, image/jpeg, 1",
            "foto.jpeg, image/jpeg, 1",
            "FOTO.WEBP, IMAGE/WEBP, 20971520",
            "bienvenida.html, text/html, 4096",
            "vieja.htm, text/html, 1",
            "informe.pdf, ' application/pdf ', 10"})
    void publishesEachKindUpToTwentyMegabytes(String fileName, String type, long size) {
        CreatedContent created = service.create(cohort.getId(), file(fileName, type, size));

        assertThat(created.upload().uploadUrl()).isEqualTo("https://u");
        assertThat(created.upload().contentType()).isEqualTo(type.trim().toLowerCase());
        assertThat(created.content().getStatus()).isEqualTo(CourseContentStatus.PENDING);
        assertThat(created.content().getType()).isEqualTo(CourseContentType.FILE);
    }

    @ParameterizedTest
    @CsvSource({
            "informe.pdf, application/pdf, 20971521",
            "informe.pdf, application/pdf, 0",
            "informe.pdf, application/pdf, -4",
            "virus.exe, application/x-msdownload, 100",
            "dibujo.svg, image/svg+xml, 100",
            "clase.mp4, video/mp4, 100",
            "informe.pdf, '', 100"})
    void rejectsAnUnknownTypeOrASizeOutOfRange(String fileName, String type, long size) {
        assertBadRequest(() -> service.create(cohort.getId(), file(fileName, type, size)));

        assertNothingPersisted();
    }

    @Test
    void rejectsAFileOverTheLimitBeforeStoringAnything() {
        assertThatThrownBy(() -> service.create(cohort.getId(), file("grande.pdf", "application/pdf", 21 * MB)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getReason()).contains("20 MB"));

        assertNothingPersisted();
    }

    @Test
    void rejectsAMissingSizeOrAMissingType() {
        assertBadRequest(() -> service.create(cohort.getId(), file("a.pdf", "application/pdf", null)));
        assertBadRequest(() -> service.create(cohort.getId(), file("a.pdf", null, 10L)));
    }

    @ParameterizedTest
    @CsvSource({
            "informe.exe, application/pdf",
            "informe.docx, application/pdf",
            "informe.pdf.exe, application/pdf",
            "informe, application/pdf",
            "informe., application/pdf",
            "foto.png, image/jpeg"})
    void rejectsAFileWhoseExtensionDoesNotMatchItsType(String fileName, String type) {
        assertBadRequest(() -> service.create(cohort.getId(), file(fileName, type, 10L)));

        assertNothingPersisted();
    }

    @ParameterizedTest
    @CsvSource({"informe.pdf, informe.pdf", "../../etc/passwd.pdf, passwd.pdf", "C:\\temp\\tp.pdf, tp.pdf",
            "'  tp final.pdf  ', tp final.pdf"})
    void keepsOnlyTheLastSegmentOfTheName(String raw, String expected) {
        CreatedContent created = service.create(cohort.getId(), file(raw, "application/pdf", 10L));

        assertThat(created.content().getOriginalName()).isEqualTo(expected);
    }

    @Test
    void rejectsABlankOrTooLongFileName() {
        assertBadRequest(() -> service.create(cohort.getId(), file("  ", "application/pdf", 10L)));
        assertBadRequest(() -> service.create(cohort.getId(), file("dir/", "application/pdf", 10L)));
        assertBadRequest(() -> service.create(cohort.getId(), file("a".repeat(256) + ".pdf", "application/pdf", 10L)));
    }

    @Test
    void theKeyBelongsToTheCohortAndNeverCarriesTheUploadersName() {
        service.create(cohort.getId(), file("../secreto.pdf", "application/pdf", 10L));

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(storage).presignUpload(key.capture(), anyString(), anyLong(), any());
        assertThat(key.getValue()).matches("cohorts/" + cohort.getId() + "/[0-9a-f-]{36}\\.pdf");
    }

    @Test
    void nothingIsRecordedWhenTheStorageCannotSign() {
        when(storage.presignUpload(anyString(), anyString(), anyLong(), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "down"));

        assertThatThrownBy(() -> service.create(cohort.getId(), file("a.pdf", "application/pdf", 10L)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        verify(contents, never()).save(any());
    }

    // ---------------------------------------------------------------- publishing links

    @Test
    void publishesALinkAvailableAtOnceAndWithoutTouchingTheStorage() {
        CreatedContent created = service.create(cohort.getId(), external(CourseContentTypeDto.LINK,
                "https://example.com/guia"));

        assertThat(created.upload()).isNull();
        assertThat(created.content().getType()).isEqualTo(CourseContentType.LINK);
        assertThat(created.content().getExternalUrl()).isEqualTo("https://example.com/guia");
        assertThat(created.content().isReady()).isTrue();
        assertThat(created.content().getObjectKey()).isNull();
        verify(storage, never()).presignUpload(anyString(), anyString(), anyLong(), any());
    }

    @Test
    void aLinkIsAnnouncedToTheTutorAndWaitsForItsAnswer() {
        CreatedContent created = service.create(cohort.getId(), external(CourseContentTypeDto.LINK,
                "https://example.com/guia"));

        assertThat(created.content().getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
        verify(materialEvents).published(created.content());
    }

    @Test
    void publishesAnExternalVideo() {
        CreatedContent created = service.create(cohort.getId(), external(CourseContentTypeDto.VIDEO_EXTERNAL,
                "https://youtu.be/abc123"));

        assertThat(created.content().getType()).isEqualTo(CourseContentType.VIDEO_EXTERNAL);
        assertThat(created.content().getExternalUrl()).isEqualTo("https://youtu.be/abc123");
        assertThat(created.content().isReady()).isTrue();
        verify(materialEvents).published(created.content());
    }

    @Test
    void publishesAnExternalVideoWithTranscriptUrl() {
        CreatedContent created = service.create(cohort.getId(), external(CourseContentTypeDto.VIDEO_EXTERNAL,
                "https://youtu.be/abc123").transcriptUrl("  https://example.com/transcripcion.vtt  "));

        assertThat(created.content().getType()).isEqualTo(CourseContentType.VIDEO_EXTERNAL);
        assertThat(created.content().getExternalUrl()).isEqualTo("https://youtu.be/abc123");
        assertThat(created.content().getTranscriptUrl()).isEqualTo("https://example.com/transcripcion.vtt");
        assertThat(created.content().isReady()).isTrue();
        verify(materialEvents).published(created.content());
    }

    @Test
    void rejectsTranscriptUrlForLinkAndFile() {
        assertBadRequest(() -> service.create(cohort.getId(),
                external(CourseContentTypeDto.LINK, "https://example.com/guia")
                        .transcriptUrl("https://example.com/transcripcion")));

        assertBadRequest(() -> service.create(cohort.getId(),
                file("a.pdf", "application/pdf", 10L)
                        .transcriptUrl("https://example.com/transcripcion")));
    }

    @ParameterizedTest
    @CsvSource({"javascript:alert(1)", "ftp://example.com/sub", "example.com/transcripcion", "https://", "'https://example.com/ bad'"})
    void rejectsInvalidTranscriptUrl(String invalidUrl) {
        assertBadRequest(() -> service.create(cohort.getId(),
                external(CourseContentTypeDto.VIDEO_EXTERNAL, "https://youtu.be/abc123")
                        .transcriptUrl(invalidUrl)));

        verify(contents, never()).save(any());
    }

    @ParameterizedTest
    @CsvSource({"javascript:alert(1)", "ftp://example.com/a", "example.com/guia", "https://", "'  '"})
    void rejectsALinkWithAnInvalidUrl(String url) {
        assertBadRequest(() -> service.create(cohort.getId(), external(CourseContentTypeDto.LINK, url)));

        verify(contents, never()).save(any());
    }

    @Test
    void rejectsALinkWithoutUrl() {
        assertBadRequest(() -> service.create(cohort.getId(), external(CourseContentTypeDto.LINK, null)));
    }

    // ---------------------------------------------------------------- publishing GitHub repositories

    @Test
    void publishesAGithubRepositoryPinnedToItsCommitWithItsTree() {
        RepositorySnapshot snapshot = snapshot();
        when(repositories.resolve("https://github.com/utn/tp-final", null, RepositorySelection.all())).thenReturn(snapshot);

        CreatedContent created = service.create(cohort.getId(),
                external(CourseContentTypeDto.GITHUB_REPO, "https://github.com/utn/tp-final")
                        .courseSectionId(section.getId()));

        CourseContent content = created.content();
        assertThat(created.upload()).isNull();
        assertThat(content.getType()).isEqualTo(CourseContentType.GITHUB_REPO);
        assertThat(content.isReady()).isTrue();
        assertThat(content.getCourseSection()).isSameAs(section);
        assertThat(content.getRepository()).isEqualTo(snapshot.version());
        assertThat(content.getExternalUrl()).isEqualTo("https://github.com/utn/tp-final/tree/" + SHA);
        verify(repositories).save(content, snapshot.entries(), RepositorySelection.all());
        verify(contents, never()).save(any());
        verify(materialEvents).published(content);
    }

    @Test
    void gitHubIsOnlyCalledOnceTheCallerMayWrite() {
        when(repositories.resolve(anyString(), isNull(), any())).thenReturn(snapshot());

        service.create(cohort.getId(), external(CourseContentTypeDto.GITHUB_REPO, "https://github.com/utn/tp-final"));

        var order = inOrder(policy, repositories);
        order.verify(policy).assertCanWrite(cohort.getId(), USER);
        order.verify(repositories).resolve("https://github.com/utn/tp-final", null, RepositorySelection.all());
    }

    @Test
    void aProfessorWithoutWriteAccessNeverReachesGitHub() {
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "no")).when(policy)
                .assertCanWrite(cohort.getId(), USER);

        assertForbidden(() -> service.create(cohort.getId(),
                external(CourseContentTypeDto.GITHUB_REPO, "https://github.com/utn/tp-final")));

        verify(repositories, never()).resolve(anyString(), any(), any());
    }

    @Test
    void nothingIsSavedNorAnnouncedWhenGitHubFails() {
        when(repositories.resolve(anyString(), isNull(), any())).thenThrow(new CourseException(HttpStatus.SERVICE_UNAVAILABLE,
                CourseErrorCodeDto.COURSE_GITHUB_UNAVAILABLE, "down"));

        assertThatThrownBy(() -> service.create(cohort.getId(),
                external(CourseContentTypeDto.GITHUB_REPO, "https://github.com/utn/tp-final")))
                .isInstanceOfSatisfying(CourseException.class,
                        e -> assertThat(e.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_GITHUB_UNAVAILABLE));

        verify(repositories, never()).save(any(), any(), any());
        verify(materialEvents, never()).published(any());
    }

    @Test
    void aPrivateRepositoryIsResolvedWithTheTokenAndNotAnnouncedToTheTutor() {
        String token = "github_pat_" + "a".repeat(40);
        RepositorySnapshot snapshot = new RepositorySnapshot(
                new RepositoryVersion("utn", "tp-final", "main", SHA, null, false, true), List.of());
        when(repositories.resolve("https://github.com/utn/tp-final", new GitHubToken(token), RepositorySelection.all()))
                .thenReturn(snapshot);

        CourseContent content = service.create(cohort.getId(),
                external(CourseContentTypeDto.GITHUB_REPO, "https://github.com/utn/tp-final")
                        .repositoryToken(" " + token + " ")).content();

        assertThat(content.getRepository().isPrivate()).isTrue();
        assertThat(content.isAnnounced()).isFalse();
    }

    @Test
    void aBlankTokenMeansAPublicRepository() {
        when(repositories.resolve(anyString(), isNull(), any())).thenReturn(snapshot());

        service.create(cohort.getId(), external(CourseContentTypeDto.GITHUB_REPO, "https://github.com/utn/tp-final")
                .repositoryToken("  "));

        verify(repositories).resolve("https://github.com/utn/tp-final", null, RepositorySelection.all());
    }

    @Test
    void aValueThatIsNotAGitHubTokenNeverReachesGitHub() {
        assertThatThrownBy(() -> service.create(cohort.getId(),
                external(CourseContentTypeDto.GITHUB_REPO, "https://github.com/utn/tp-final")
                        .repositoryToken("mi-clave")))
                .isInstanceOfSatisfying(CourseException.class,
                        e -> assertThat(e.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_REPOSITORY_TOKEN_INVALID));

        verify(repositories, never()).resolve(anyString(), any(), any());
    }

    @Test
    void aTokenIsOnlyValidForAGithubRepository() {
        assertBadRequest(() -> service.create(cohort.getId(),
                external(CourseContentTypeDto.LINK, "https://example.com")
                        .repositoryToken("github_pat_" + "a".repeat(40))));
    }

    @Test
    void rejectsATranscriptForAGithubRepository() {
        assertBadRequest(() -> service.create(cohort.getId(),
                external(CourseContentTypeDto.GITHUB_REPO, "https://github.com/utn/tp-final")
                        .transcriptUrl("https://example.com/transcripcion")));

        verify(repositories, never()).resolve(anyString(), any(), any());
    }

    @Test
    void reusesAGithubRepositoryCopyingItsTreeWithoutCallingGitHub() {
        CourseContent source = register(CourseContent.githubRepository(cohort, null, "Repo",
                snapshot().version(), USER), false);

        CreatedContent created = service.create(cohort.getId(), new CreateCourseContentRequestDto()
                .type(CourseContentTypeDto.GITHUB_REPO).title("Repo reusado").sourceContentId(source.getId()));

        assertThat(created.content().getType()).isEqualTo(CourseContentType.GITHUB_REPO);
        assertThat(created.content().getRepository()).isEqualTo(source.getRepository());
        assertThat(created.content().getExternalUrl()).isEqualTo(source.getExternalUrl());
        verify(repositories).copy(created.content(), source.getId());
        verify(repositories, never()).resolve(anyString(), any(), any());
        verify(materialEvents).published(created.content());
    }

    @Test
    void refreshingARepositoryWhoseRefDidNotMoveChangesNothing() {
        CourseContent repository = publishedRepository();
        when(repositories.resolveLatest(repository.getId(), repository.getRepository(), null))
                .thenReturn(snapshot());

        assertThat(service.refreshRepository(repository.getId(), null)).isSameAs(repository);

        verify(repositories, never()).repin(any(), any(), any());
        verify(repositories, never()).releaseCache(any(), any());
    }

    @Test
    void refreshingAFailedRepositoryWhoseRefDidNotMoveRetriesItsIndexing() {
        CourseContent repository = publishedRepository();
        repository.markIndexingFailed("EMBEDDING_UNAVAILABLE");
        RepositorySnapshot latest = snapshot();
        when(repositories.resolveLatest(repository.getId(), repository.getRepository(), null)).thenReturn(latest);
        when(repositoryRefreshes.apply(repository, latest, USER)).thenReturn(repository);

        service.refreshRepository(repository.getId(), null);

        verify(repositoryRefreshes).apply(repository, latest, USER);
        // The commit did not change, so its cached files are still in use.
        verify(repositories, never()).releaseCache(any(), any());
    }

    @Test
    void refreshingAPublicRepositoryWhoseRefMovedRepublishesTheNewVersion() {
        CourseContent repository = publishedRepository();
        RepositoryVersion published = repository.getRepository();
        RepositorySnapshot latest = new RepositorySnapshot(new RepositoryVersion("utn", "tp-final", "main",
                "fedcba9876543210fedcba9876543210fedcba98", "TP", false), List.of());
        when(repositories.resolveLatest(repository.getId(), published, null)).thenReturn(latest);
        when(repositoryRefreshes.apply(repository, latest, USER)).thenReturn(repository);

        service.refreshRepository(repository.getId(), null);

        verify(repositoryRefreshes).apply(repository, latest, USER);
        verify(repositories).releaseCache(published, repository.getId());
    }

    @Test
    void githubLinksAreAllowedUntilTheGuardIsEnabled() {
        service.create(cohort.getId(), external(CourseContentTypeDto.LINK, "https://github.com/utn/tp-final"));

        service.setRejectGithubLinks(true);

        assertBadRequest(() -> service.create(cohort.getId(),
                external(CourseContentTypeDto.LINK, "https://github.com/utn/tp-final")));
    }

    @Test
    void publishesOnlyTheFilesTheTeacherSelected() {
        when(repositories.resolve(anyString(), isNull(), any())).thenReturn(snapshot());

        service.create(cohort.getId(), external(CourseContentTypeDto.GITHUB_REPO, "https://github.com/utn/tp-final")
                .includePaths(List.of("/src/", "README.md")).excludePaths(List.of("src/tests")));

        RepositorySelection expected = new RepositorySelection(List.of("src", "README.md"), List.of("src/tests"));
        verify(repositories).resolve("https://github.com/utn/tp-final", null, expected);
        verify(repositories).save(any(CourseContent.class), any(), eq(expected));
    }

    @Test
    void aSelectionIsOnlyValidForAGithubRepository() {
        assertBadRequest(() -> service.create(cohort.getId(),
                external(CourseContentTypeDto.LINK, "https://example.com").includePaths(List.of("src"))));
    }

    @Test
    void aSelectionThatIsNotAPathNeverReachesGitHub() {
        assertThatThrownBy(() -> service.create(cohort.getId(),
                external(CourseContentTypeDto.GITHUB_REPO, "https://github.com/utn/tp-final")
                        .excludePaths(List.of("../secretos"))))
                .isInstanceOfSatisfying(CourseException.class, e ->
                        assertThat(e.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_REPOSITORY_SELECTION_INVALID));
        verify(repositories, never()).resolve(anyString(), any(), any());
    }

    @Test
    void previewsARepositoryOnlyForWhoCanWriteAndWithTheToken() {
        String token = "github_pat_" + "a".repeat(40);
        when(repositories.preview("https://github.com/utn/tp-final", new GitHubToken(token))).thenReturn(snapshot());

        assertThat(service.previewRepository(cohort.getId(), "https://github.com/utn/tp-final", token))
                .isEqualTo(snapshot());

        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "no")).when(policy)
                .assertCanWrite(cohort.getId(), USER);
        assertForbidden(() -> service.previewRepository(cohort.getId(), "https://github.com/utn/tp-final", null));
        verify(repositories).preview(anyString(), any());
    }

    @Test
    void changesTheSelectionAtThePinnedCommit() {
        CourseContent repository = publishedRepository();
        RepositorySelection expected = new RepositorySelection(List.of(), List.of("soluciones"));
        when(repositories.resolveSelection(repository.getId(), repository.getRepository(), null, expected))
                .thenReturn(snapshot());
        when(repositoryRefreshes.applySelection(repository, snapshot(), expected, USER)).thenReturn(repository);

        assertThat(service.updateRepositorySelection(repository.getId(), null, List.of("/soluciones/"), null))
                .isSameAs(repository);
        verify(repositoryRefreshes).applySelection(repository, snapshot(), expected, USER);
    }

    @Test
    void aPrivateSelectionNeedsTheTokenAgain() {
        CourseContent repository = publishedPrivateRepository();

        assertThatThrownBy(() -> service.updateRepositorySelection(repository.getId(), List.of("src"), null, null))
                .isInstanceOfSatisfying(CourseException.class, e ->
                        assertThat(e.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_REPOSITORY_TOKEN_REQUIRED));
        verify(repositories, never()).resolveSelection(any(), any(), any(), any());
    }

    @Test
    void aSelectionThatIsNotAPathIsRejectedBeforeGitHub() {
        CourseContent repository = publishedRepository();

        assertThatThrownBy(() -> service.updateRepositorySelection(repository.getId(), List.of(".."), null, null))
                .isInstanceOf(CourseException.class);
        verify(repositories, never()).resolveSelection(any(), any(), any(), any());
    }

    @Test
    void onlyWhoCanWriteReadsOrChangesTheSelection() {
        CourseContent repository = publishedRepository();
        when(repositories.selectionOf(repository.getId())).thenReturn(RepositorySelection.all());
        assertThat(service.repositorySelection(repository.getId()).isAll()).isTrue();

        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "no")).when(policy)
                .assertCanWrite(cohort.getId(), USER);
        assertForbidden(() -> service.repositorySelection(repository.getId()));
        assertForbidden(() -> service.updateRepositorySelection(repository.getId(), null, null, null));
        verify(repositories, never()).resolveSelection(any(), any(), any(), any());
    }

    @Test
    void aPrivateRepositoryIsNotRefreshedWithoutAToken() {
        CourseContent repository = publishedPrivateRepository();

        assertThatThrownBy(() -> service.refreshRepository(repository.getId(), null))
                .isInstanceOfSatisfying(CourseException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(e.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_REPOSITORY_TOKEN_REQUIRED);
                });
        verify(repositories, never()).resolveLatest(any(), any(), any());
    }

    @Test
    void aPrivateRepositoryIsRefreshedWithTheTeachersToken() {
        CourseContent repository = publishedPrivateRepository();
        RepositoryVersion published = repository.getRepository();
        String token = "github_pat_" + "a".repeat(40);
        RepositorySnapshot latest = new RepositorySnapshot(new RepositoryVersion("utn", "tp-final", "main",
                "fedcba9876543210fedcba9876543210fedcba98", null, false, true), List.of());
        when(repositories.resolveLatest(repository.getId(), published, new GitHubToken(token))).thenReturn(latest);
        when(repositoryRefreshes.apply(repository, latest, USER)).thenReturn(repository);

        service.refreshRepository(repository.getId(), token);

        verify(repositoryRefreshes).apply(repository, latest, USER);
        verify(repositories).releaseCache(published, repository.getId());
    }

    @Test
    void aRefreshWithAValueThatIsNotATokenNeverReachesGitHub() {
        CourseContent repository = publishedPrivateRepository();

        assertThatThrownBy(() -> service.refreshRepository(repository.getId(), "mi-clave"))
                .isInstanceOfSatisfying(CourseException.class,
                        e -> assertThat(e.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_REPOSITORY_TOKEN_INVALID));
        verify(repositories, never()).resolveLatest(any(), any(), any());
    }

    @Test
    void aPublicRepositoryThatTurnedPrivateIsRepinnedEvenAtTheSameCommit() {
        CourseContent repository = publishedRepository();
        String token = "github_pat_" + "a".repeat(40);
        RepositorySnapshot latest = new RepositorySnapshot(new RepositoryVersion("utn", "tp-final", "main",
                SHA, "TP", false, true), List.of());
        when(repositories.resolveLatest(repository.getId(), repository.getRepository(), new GitHubToken(token)))
                .thenReturn(latest);
        when(repositoryRefreshes.apply(repository, latest, USER)).thenReturn(repository);

        service.refreshRepository(repository.getId(), token);

        verify(repositoryRefreshes).apply(repository, latest, USER);
        verify(repositories, never()).releaseCache(any(), any());
    }

    @Test
    void onlyTeachingStaffWithWriteAccessCanRefresh() {
        CourseContent repository = publishedRepository();
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "no")).when(policy)
                .assertCanWrite(cohort.getId(), USER);

        assertForbidden(() -> service.refreshRepository(repository.getId(), null));
        verify(repositories, never()).resolveLatest(any(), any(), any());
    }

    @Test
    void onlyAGithubRepositoryCanBeRefreshedOrBrowsed() {
        CourseContent link = link();

        assertBadRequest(() -> service.refreshRepository(link.getId(), null));
        assertBadRequest(() -> service.requireReadableRepository(link.getId()));
    }

    @Test
    void aRepositoryIsReadWithTheRulesOfItsSection() {
        CourseContent repository = register(CourseContent.githubRepository(cohort, section, "Repo",
                snapshot().version(), USER), false);

        assertThat(service.requireReadableRepository(repository.getId())).isSameAs(repository);

        verify(sections).getById(section.getId());
    }

    @Test
    void someoneOutsideTheCohortCannotBrowseItsRepository() {
        CourseContent repository = publishedRepository();

        assertForbidden(() -> service.requireReadableRepository(repository.getId()));
    }

    @Test
    void deletingARepositoryReleasesItsCachedFiles() {
        CourseContent repository = publishedRepository();

        service.delete(repository.getId());

        var order = inOrder(repositories, contents);
        order.verify(repositories).releaseCache(repository.getRepository(), repository.getId());
        order.verify(contents).delete(repository);
        verify(storage, never()).delete(anyString());
    }

    // ---------------------------------------------------------------- common rules

    @Test
    void rejectsAMissingTypeAndABlankOrTooLongTitle() {
        assertBadRequest(() -> service.create(cohort.getId(), new CreateCourseContentRequestDto().title("T")));
        assertBadRequest(() -> service.create(cohort.getId(),
                external(CourseContentTypeDto.LINK, "https://a.b").title("   ")));
        assertBadRequest(() -> service.create(cohort.getId(),
                external(CourseContentTypeDto.LINK, "https://a.b").title("t".repeat(201))));
    }

    @Test
    void aProfessorWithoutWriteAccessCannotPublishAnything() {
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "no")).when(policy)
                .assertCanWrite(cohort.getId(), USER);

        assertForbidden(() -> service.create(cohort.getId(), file("a.pdf", "application/pdf", 10L)));
        assertForbidden(() -> service.create(cohort.getId(), external(CourseContentTypeDto.LINK, "https://a.b")));

        assertNothingPersisted();
    }

    @Test
    void publishesInASectionOfTheCohort() {
        CreatedContent created = service.create(cohort.getId(),
                external(CourseContentTypeDto.LINK, "https://a.b").courseSectionId(section.getId()));

        assertThat(created.content().getCourseSection()).isSameAs(section);
    }

    @Test
    void publishesInTheCohortItselfWhenThereIsNoSection() {
        CreatedContent created = service.create(cohort.getId(), external(CourseContentTypeDto.LINK, "https://a.b"));

        assertThat(created.content().getCourseSection()).isNull();
        assertThat(created.content().getCourseCohort()).isSameAs(cohort);
    }

    @Test
    void aSectionOfAnotherCohortIsNotFound() {
        CourseCohort other = new CourseCohort();
        ReflectionTestUtils.setField(other, "id", UUID.randomUUID());
        CourseSection foreign = new CourseSection(other, "X", "d", 0);
        ReflectionTestUtils.setField(foreign, "id", UUID.randomUUID());
        when(sections.getById(foreign.getId())).thenReturn(foreign);

        assertThatThrownBy(() -> service.create(cohort.getId(),
                external(CourseContentTypeDto.LINK, "https://a.b").courseSectionId(foreign.getId())))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(contents, never()).save(any());
    }

    @Test
    void anInactiveCohortIsNotFound() {
        UUID gone = UUID.randomUUID();
        when(policy.requireActiveCohort(gone)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "no"));

        assertThatThrownBy(() -> service.create(gone, external(CourseContentTypeDto.LINK, "https://a.b")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    // ---------------------------------------------------------------- confirming

    @Test
    void anAlreadyReadyFileIsConfirmedWithoutTouchingTheStorage() {
        CourseContent file = storedFile(true);

        assertThat(service.confirm(file.getId())).isSameAs(file);

        verify(storage, never()).head(anyString());
    }

    @Test
    void confirmsAFileWhoseObjectMatches() {
        CourseContent file = storedFile(false);
        when(storage.head(file.getObjectKey())).thenReturn(Optional.of(new StoredObject(10, "application/pdf")));

        CourseContent confirmed = service.confirm(file.getId());

        assertThat(confirmed.isReady()).isTrue();
        verify(contents).save(file);
    }

    @Test
    void confirmingAFileKeepsItsHashAndAnnouncesIt() {
        CourseContent file = storedFile(false);
        when(storage.head(file.getObjectKey())).thenReturn(Optional.of(new StoredObject(10, "application/pdf")));
        when(storage.sha256(file.getObjectKey())).thenReturn("c".repeat(64));

        CourseContent confirmed = service.confirm(file.getId());

        assertThat(confirmed.getContentHash()).isEqualTo("c".repeat(64));
        assertThat(confirmed.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
        var order = inOrder(contents, materialEvents);
        order.verify(contents).save(file);
        order.verify(materialEvents).published(file);
    }

    @Test
    void anImageIsHashedAndWaitsForIndexingLikeAnyFile() {
        CourseContent file = register(CourseContent.pendingFile(cohort, null, "Datos",
                new StoredFileInfo("cohorts/x/d.png", "foto.png", "image/png", 10), USER), false);
        when(storage.head(file.getObjectKey())).thenReturn(Optional.of(new StoredObject(10, "image/png")));
        when(storage.sha256(file.getObjectKey())).thenReturn("d".repeat(64));

        CourseContent confirmed = service.confirm(file.getId());

        assertThat(confirmed.getContentHash()).isEqualTo("d".repeat(64));
        assertThat(confirmed.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
    }

    @Test
    void nothingIsAnnouncedWhenTheFileCannotBeHashed() {
        CourseContent file = storedFile(false);
        when(storage.head(file.getObjectKey())).thenReturn(Optional.of(new StoredObject(10, "application/pdf")));
        when(storage.sha256(file.getObjectKey()))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "down"));

        assertThatThrownBy(() -> service.confirm(file.getId())).isInstanceOf(ResponseStatusException.class);

        assertThat(file.isReady()).isFalse();
        verify(contents, never()).save(any(CourseContent.class));
        verify(materialEvents, never()).published(any());
    }

    @Test
    void aMismatchingFileIsNeverHashedNorAnnounced() {
        CourseContent file = storedFile(false);
        when(storage.head(file.getObjectKey())).thenReturn(Optional.of(new StoredObject(99, "application/pdf")));

        assertBadRequest(() -> service.confirm(file.getId()));

        verify(storage, never()).sha256(anyString());
        verify(materialEvents, never()).published(any());
    }

    @Test
    void aFileThatWasNeverUploadedIsRejectedAndKept() {
        CourseContent file = storedFile(false);
        when(storage.head(file.getObjectKey())).thenReturn(Optional.empty());

        assertBadRequest(() -> service.confirm(file.getId()));

        verify(contents, never()).delete(any());
    }

    @ParameterizedTest
    @CsvSource({"5, application/pdf", "10, text/html", "99999, application/pdf"})
    void anObjectThatDoesNotMatchIsRemovedFromTheStorageAndTheDatabase(long size, String type) {
        CourseContent file = storedFile(false);
        when(storage.head(file.getObjectKey())).thenReturn(Optional.of(new StoredObject(size, type)));

        assertBadRequest(() -> service.confirm(file.getId()));

        verify(storage).deleteQuietly(file.getObjectKey());
        verify(contents).delete(file);
    }

    @Test
    void aLinkCannotBeConfirmed() {
        CourseContent link = link();

        assertBadRequest(() -> service.confirm(link.getId()));
    }

    @Test
    void aReadOnlyProfessorCannotConfirmNorDelete() {
        CourseContent file = storedFile(false);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "no")).when(policy)
                .assertCanWrite(cohort.getId(), USER);

        assertForbidden(() -> service.confirm(file.getId()));
        assertForbidden(() -> service.delete(file.getId()));

        verify(storage, never()).head(anyString());
        verify(storage, never()).delete(anyString());
    }

    @Test
    void anUnknownContentIsNotFound() {
        UUID unknown = UUID.randomUUID();
        when(contents.findById(unknown)).thenReturn(Optional.empty());

        assertNotFound(() -> service.confirm(unknown));
        assertNotFound(() -> service.delete(unknown));
        assertNotFound(() -> service.downloadLink(unknown, null));
    }

    // ---------------------------------------------------------------- replacing content

    @Test
    void replaceFileReturnsPresignedUploadAndKeepsCurrentFileActive() {
        CourseContent file = storedFile(true);
        String oldKey = file.getObjectKey();
        file.registerVerifiedBytes("a".repeat(64));

        CreatedContent created = service.replace(file.getId(), new ReplaceCourseContentRequestDto()
                .fileName("nuevo.pdf").contentType("application/pdf").size(2000L).title("Nuevo Titulo"));

        assertThat(created.upload()).isNotNull();
        assertThat(file.isReady()).isTrue();
        assertThat(file.hasPendingReplacement()).isTrue();
        assertThat(file.getObjectKey()).isEqualTo(oldKey);
        assertThat(file.getTitle()).isEqualTo("Informe");
        assertThat(file.getOriginalName()).isEqualTo("informe.pdf");
        assertThat(file.getPendingOriginalName()).isEqualTo("nuevo.pdf");
        assertThat(file.getPendingSizeBytes()).isEqualTo(2000L);
        assertThat(file.getPendingTitle()).isEqualTo("Nuevo Titulo");
        verify(storage).presignUpload(anyString(), eq("application/pdf"), eq(2000L), any());
    }

    @Test
    void confirmingReplacedFileIncrementsVersionDeletesOldObjectAndDispatchesReplacementEvent() {
        CourseContent file = storedFile(true);
        String oldKey = file.getObjectKey();
        file.registerVerifiedBytes("a".repeat(64));
        assertThat(file.getMaterialVersion()).isEqualTo(1);

        service.replace(file.getId(), new ReplaceCourseContentRequestDto()
                .fileName("nuevo.pdf").contentType("application/pdf").size(2000L).title("Nuevo Titulo"));

        String pendingKey = file.getPendingObjectKey();
        assertThat(pendingKey).isNotNull().isNotEqualTo(oldKey);

        when(storage.head(pendingKey)).thenReturn(Optional.of(new StoredObject(2000L, "application/pdf")));
        when(storage.sha256(pendingKey)).thenReturn("b".repeat(64));
        CourseMaterialRetired retired = mock(CourseMaterialRetired.class);
        CourseMaterialPublished published = mock(CourseMaterialPublished.class);
        when(materialEvents.retirement(any(), eq(USER))).thenReturn(retired);
        when(materialEvents.publication(any())).thenReturn(published);

        CourseContent confirmed = service.confirm(file.getId());

        assertThat(confirmed.isReady()).isTrue();
        assertThat(confirmed.getMaterialVersion()).isEqualTo(2);
        assertThat(confirmed.getContentHash()).isEqualTo("b".repeat(64));
        assertThat(confirmed.getTitle()).isEqualTo("Nuevo Titulo");
        assertThat(confirmed.getObjectKey()).isEqualTo(pendingKey);
        assertThat(confirmed.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
        assertThat(confirmed.hasPendingReplacement()).isFalse();
        verify(storage).deleteQuietly(oldKey);
        verify(materialEvents).replaced(retired, published);
    }

    @Test
    void confirmingReplacedFileDoesNotDeleteOldObjectWhenStillUsedByAnotherSection() {
        CourseContent file = storedFile(true);
        String oldKey = file.getObjectKey();
        file.registerVerifiedBytes("a".repeat(64));

        service.replace(file.getId(), new ReplaceCourseContentRequestDto()
                .fileName("nuevo.pdf").contentType("application/pdf").size(2000L));

        String pendingKey = file.getPendingObjectKey();
        when(storage.head(pendingKey)).thenReturn(Optional.of(new StoredObject(2000L, "application/pdf")));
        when(storage.sha256(pendingKey)).thenReturn("b".repeat(64));
        when(contents.countByObjectKey(oldKey)).thenReturn(1L);

        CourseContent confirmed = service.confirm(file.getId());

        assertThat(confirmed.isReady()).isTrue();
        assertThat(confirmed.getObjectKey()).isEqualTo(pendingKey);
        verify(storage, never()).deleteQuietly(oldKey);
    }

    @Test
    void confirmingReplacedFileFromNonIndexableToPdfStartsAnnouncing() {
        CourseContent htmlFile = CourseContent.readyFile(cohort, null, "Pagina",
                new StoredFileInfo("sections/a/page.zip", "page.zip", "application/zip", 1000L),
                "a".repeat(64), USER);
        register(htmlFile, false);
        assertThat(htmlFile.isAnnounced()).isFalse();

        service.replace(htmlFile.getId(), new ReplaceCourseContentRequestDto()
                .fileName("guia.pdf").contentType("application/pdf").size(2000L));

        String pendingKey = htmlFile.getPendingObjectKey();
        when(storage.head(pendingKey)).thenReturn(Optional.of(new StoredObject(2000L, "application/pdf")));
        when(storage.sha256(pendingKey)).thenReturn("b".repeat(64));

        CourseContent confirmed = service.confirm(htmlFile.getId());

        assertThat(confirmed.isAnnounced()).isTrue();
        assertThat(confirmed.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
    }

    @Test
    void confirmingReplacedFileFromPdfToHtmlKeepsAnnouncing() {
        CourseContent file = storedFile(true);
        file.registerVerifiedBytes("a".repeat(64));
        assertThat(file.isAnnounced()).isTrue();

        service.replace(file.getId(), new ReplaceCourseContentRequestDto()
                .fileName("pagina.html").contentType("text/html").size(5000L));

        String pendingKey = file.getPendingObjectKey();
        when(storage.head(pendingKey)).thenReturn(Optional.of(new StoredObject(5000L, "text/html")));
        when(storage.sha256(pendingKey)).thenReturn("b".repeat(64));

        CourseContent confirmed = service.confirm(file.getId());

        assertThat(confirmed.isAnnounced()).isTrue();
        assertThat(confirmed.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
    }

    @Test
    void confirmingReplacedFileWithMismatchDiscardsPendingAndLeavesCurrentFileActive() {
        CourseContent file = storedFile(true);
        String oldKey = file.getObjectKey();
        file.registerVerifiedBytes("a".repeat(64));

        service.replace(file.getId(), new ReplaceCourseContentRequestDto()
                .fileName("nuevo.pdf").contentType("application/pdf").size(2000L));

        String pendingKey = file.getPendingObjectKey();
        when(storage.head(pendingKey)).thenReturn(Optional.of(new StoredObject(999L, "application/pdf")));

        assertThatThrownBy(() -> service.confirm(file.getId()))
                .isInstanceOf(UploadMismatchException.class);

        verify(storage).deleteQuietly(pendingKey);
        verify(contents, never()).delete(file);
        assertThat(file.isReady()).isTrue();
        assertThat(file.getObjectKey()).isEqualTo(oldKey);
        assertThat(file.hasPendingReplacement()).isFalse();
    }

    @Test
    void replaceLinkImmediatelyUpdatesVersionAndDispatchesReplacementEvent() {
        CourseContent link = link();
        assertThat(link.getMaterialVersion()).isEqualTo(1);

        CourseMaterialRetired retired = mock(CourseMaterialRetired.class);
        CourseMaterialPublished published = mock(CourseMaterialPublished.class);
        when(materialEvents.retirement(any(), eq(USER))).thenReturn(retired);
        when(materialEvents.publication(any())).thenReturn(published);

        CreatedContent created = service.replace(link.getId(), new ReplaceCourseContentRequestDto()
                .externalUrl("https://example.com/nueva-guia").title("Nueva Guia"));

        assertThat(created.upload()).isNull();
        assertThat(link.getMaterialVersion()).isEqualTo(2);
        assertThat(link.getExternalUrl()).isEqualTo("https://example.com/nueva-guia");
        assertThat(link.getTitle()).isEqualTo("Nueva Guia");
        assertThat(link.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
        verify(materialEvents).replaced(retired, published);
    }

    @Test
    void replaceVideoWithTranscriptUpdatesExternalAndTranscriptUrls() {
        CourseContent video = videoWithTranscript(null);
        assertThat(video.getMaterialVersion()).isEqualTo(1);

        service.replace(video.getId(), new ReplaceCourseContentRequestDto()
                .externalUrl("https://youtu.be/v2")
                .transcriptUrl("https://example.com/transcript.vtt"));

        assertThat(video.getMaterialVersion()).isEqualTo(2);
        assertThat(video.getExternalUrl()).isEqualTo("https://youtu.be/v2");
        assertThat(video.getTranscriptUrl()).isEqualTo("https://example.com/transcript.vtt");
    }

    @Test
    void replaceVideoWithoutTranscriptPreservesExistingTranscript() {
        CourseContent video = videoWithTranscript("https://example.com/existing.vtt");
        assertThat(video.getMaterialVersion()).isEqualTo(1);

        service.replace(video.getId(), new ReplaceCourseContentRequestDto()
                .externalUrl("https://youtu.be/v2"));

        assertThat(video.getMaterialVersion()).isEqualTo(2);
        assertThat(video.getExternalUrl()).isEqualTo("https://youtu.be/v2");
        assertThat(video.getTranscriptUrl()).isEqualTo("https://example.com/existing.vtt");
    }

    @Test
    void replaceLinkRejectsGithubAddressWhenGuardIsActive() {
        CourseContent link = link();
        service.setRejectGithubLinks(true);

        assertBadRequest(() -> service.replace(link.getId(), new ReplaceCourseContentRequestDto()
                .externalUrl("https://github.com/utn/repo")));
    }

    @Test
    void replaceGithubRepositoryIsRejected() {
        CourseContent repo = publishedRepository();

        assertBadRequest(() -> service.replace(repo.getId(), new ReplaceCourseContentRequestDto()
                .externalUrl("https://example.com/other")));
    }

    // ---------------------------------------------------------------- listing

    @Test
    void listsTheCohortsOwnContentForItsStaffOrItsStudents() {
        when(policy.isTeacherViewer(cohort.getId(), USER)).thenReturn(true);

        service.list(cohort.getId(), null);

        verify(contents).findByCourseCohortIdAndCourseSectionIsNullAndStatusOrderByCreatedDatetimeAsc(
                cohort.getId(), CourseContentStatus.READY);
    }

    @Test
    void anEnrolledStudentSeesTheCohortsOwnContent() {
        when(policy.isStudentViewer(cohort.getId(), USER)).thenReturn(true);

        service.list(cohort.getId(), null);

        verify(contents).findByCourseCohortIdAndCourseSectionIsNullAndStatusOrderByCreatedDatetimeAsc(
                cohort.getId(), CourseContentStatus.READY);
    }

    @Test
    void someoneOutsideTheCohortCannotListItsContent() {
        assertForbidden(() -> service.list(cohort.getId(), null));

        verify(contents, never())
                .findByCourseCohortIdAndCourseSectionIsNullAndStatusOrderByCreatedDatetimeAsc(any(), any());
    }

    @Test
    void listsTheContentOfASectionWithTheRulesOfTheSection() {
        service.list(cohort.getId(), section.getId());

        verify(sections).getById(section.getId());
        verify(contents).findByCourseSectionIdAndStatusOrderByCreatedDatetimeAsc(
                section.getId(), CourseContentStatus.READY);
    }

    @Test
    void aStudentWhoCannotSeeTheSectionCannotListItsContent() {
        when(sections.getById(section.getId()))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Course Section not found"));

        assertNotFound(() -> service.list(cohort.getId(), section.getId()));

        verify(contents, never()).findByCourseSectionIdAndStatusOrderByCreatedDatetimeAsc(any(), any());
    }

    @Test
    void listsAllSectionsWhenAllSectionsIsTrue() {
        when(policy.isTeacherViewer(cohort.getId(), USER)).thenReturn(true);

        service.list(cohort.getId(), null, true);

        verify(contents).findByCourseCohortIdAndStatusOrderByCreatedDatetimeAsc(
                cohort.getId(), CourseContentStatus.READY);
    }

    @Test
    void rejectsStudentListingAllSectionsContent() {
        when(policy.isTeacherViewer(cohort.getId(), USER)).thenReturn(false);

        assertThatThrownBy(() -> service.list(cohort.getId(), null, true))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void publishesAFileReusingExistingSourceContentWithoutStoragePresign() {
        CourseContent source = storedFile(true);
        CreateCourseContentRequestDto req = new CreateCourseContentRequestDto()
                .type(CourseContentTypeDto.FILE)
                .title("Reused File")
                .sourceContentId(source.getId());

        CreatedContent created = service.create(cohort.getId(), req);

        assertThat(created.upload()).isNull();
        assertThat(created.content().isReady()).isTrue();
        assertThat(created.content().getTitle()).isEqualTo("Reused File");
        assertThat(created.content().getOriginalName()).isEqualTo(source.getOriginalName());
        assertThat(created.content().getObjectKey()).isEqualTo(source.getObjectKey());
        verify(storage, never()).presignUpload(anyString(), anyString(), anyLong(), any());
        verify(materialEvents).published(any());
    }

    @Test
    void reusingAGithubLinkIsRejectedWhenTheGuardIsEnabled() {
        CourseContent source = register(CourseContent.external(cohort, null, "GitHub link",
                new ExternalLink(CourseContentType.LINK, "https://github.com/utn/tp-final"), USER), true);
        service.setRejectGithubLinks(true);

        CreateCourseContentRequestDto request = new CreateCourseContentRequestDto()
                .type(CourseContentTypeDto.LINK)
                .title("Reused GitHub link")
                .sourceContentId(source.getId());

        assertBadRequest(() -> service.create(cohort.getId(), request));
        verify(contents, never()).save(any());
        verify(materialEvents, never()).published(any());
    }

    @Test
    void publishesALinkReusingExistingSourceContent() {
        CourseContent source = link();
        CreateCourseContentRequestDto req = new CreateCourseContentRequestDto()
                .type(CourseContentTypeDto.LINK)
                .title("Reused Link")
                .sourceContentId(source.getId());

        CreatedContent created = service.create(cohort.getId(), req);

        assertThat(created.upload()).isNull();
        assertThat(created.content().isReady()).isTrue();
        assertThat(created.content().getExternalUrl()).isEqualTo(source.getExternalUrl());
    }

    @Test
    void publishesAVideoReusingExistingSourceContentPreservingTranscriptUrl() {
        CourseContent source = videoWithTranscript("https://example.com/transcript.vtt");
        CreateCourseContentRequestDto req = new CreateCourseContentRequestDto()
                .type(CourseContentTypeDto.VIDEO_EXTERNAL)
                .title("Reused Video")
                .sourceContentId(source.getId());

        CreatedContent created = service.create(cohort.getId(), req);

        assertThat(created.upload()).isNull();
        assertThat(created.content().isReady()).isTrue();
        assertThat(created.content().getExternalUrl()).isEqualTo(source.getExternalUrl());
        assertThat(created.content().getTranscriptUrl()).isEqualTo("https://example.com/transcript.vtt");
        verify(materialEvents).published(created.content());
    }

    @Test
    void rejectsReusingPendingSourceContent() {
        CourseContent source = storedFile(false);
        CreateCourseContentRequestDto req = new CreateCourseContentRequestDto()
                .type(CourseContentTypeDto.FILE)
                .title("Reused Pending")
                .sourceContentId(source.getId());

        assertBadRequest(() -> service.create(cohort.getId(), req));
    }

    @Test
    void rejectsReusingSourceContentFromAnotherCohort() {
        CourseCohort other = new CourseCohort();
        ReflectionTestUtils.setField(other, "id", UUID.randomUUID());
        CourseContent foreign = CourseContent.pendingFile(other, null, "Other",
                new StoredFileInfo("cohorts/other/f.pdf", "f.pdf", "application/pdf", 10), USER);
        register(foreign, true);

        CreateCourseContentRequestDto req = new CreateCourseContentRequestDto()
                .type(CourseContentTypeDto.FILE)
                .title("Reused Foreign")
                .sourceContentId(foreign.getId());

        assertBadRequest(() -> service.create(cohort.getId(), req));
    }

    // ---------------------------------------------------------------- reading a file

    @Test
    void theDownloadLinkOfAFileLastsThirtyMinutes() {
        CourseContent file = storedFile(true);
        when(policy.isStudentViewer(cohort.getId(), USER)).thenReturn(true);
        when(storage.presignDownload(anyString(), anyString(), anyBoolean(), any())).thenReturn("https://read");

        FileDownloadLink link = service.downloadLink(file.getId(), " INLINE ");

        assertThat(link.url()).isEqualTo("https://read");
        assertThat(link.expiresAt()).isBetween(Instant.now().plus(Duration.ofMinutes(30)).minusSeconds(5),
                Instant.now().plus(Duration.ofMinutes(30)).plusSeconds(5));
        verify(storage).presignDownload(file.getObjectKey(), "informe.pdf", true, Duration.ofMinutes(30));
    }

    @Test
    void downloadDefaultsToAttachment() {
        CourseContent file = storedFile(true);
        when(policy.isTeacherViewer(cohort.getId(), USER)).thenReturn(true);

        service.downloadLink(file.getId(), null);

        verify(storage).presignDownload(file.getObjectKey(), "informe.pdf", false, Duration.ofMinutes(30));
    }

    @Test
    void anHtmlPageIsAlwaysSignedAsADownloadEvenWhenAskedInline() {
        CourseContent page = register(CourseContent.pendingFile(cohort, null, "Bienvenida",
                new StoredFileInfo("cohorts/x/p.html", "bienvenida.html", "text/html", 10), USER), true);
        when(policy.isStudentViewer(cohort.getId(), USER)).thenReturn(true);
        when(storage.presignDownload(anyString(), anyString(), anyBoolean(), any())).thenReturn("https://read");

        service.downloadLink(page.getId(), "inline");

        verify(storage).presignDownload("cohorts/x/p.html", "bienvenida.html", false, Duration.ofMinutes(30));
    }

    @Test
    void aTeacherAlsoGetsAnHtmlPageAsADownload() {
        CourseContent page = register(CourseContent.pendingFile(cohort, null, "Bienvenida",
                new StoredFileInfo("cohorts/x/q.html", "bienvenida.html", "text/html", 10), USER), true);
        when(policy.isTeacherViewer(cohort.getId(), USER)).thenReturn(true);

        service.downloadLink(page.getId(), " INLINE ");

        verify(storage).presignDownload("cohorts/x/q.html", "bienvenida.html", false, Duration.ofMinutes(30));
    }

    @Test
    void aFileWithoutAStoredTypeKeepsTheDispositionAsked() {
        CourseContent legacy = register(CourseContent.pendingFile(cohort, null, "Viejo",
                new StoredFileInfo("cohorts/x/v.pdf", "viejo.pdf", null, 10), USER), true);
        when(policy.isStudentViewer(cohort.getId(), USER)).thenReturn(true);

        service.downloadLink(legacy.getId(), "inline");

        verify(storage).presignDownload("cohorts/x/v.pdf", "viejo.pdf", true, Duration.ofMinutes(30));
    }

    @Test
    void anInvalidDispositionIsRejected() {
        CourseContent file = storedFile(true);

        assertBadRequest(() -> service.downloadLink(file.getId(), "evil"));
    }

    @Test
    void aLinkHasNoFileToDownload() {
        CourseContent link = link();

        assertBadRequest(() -> service.downloadLink(link.getId(), null));
    }

    @Test
    void aPendingFileCannotBeRead() {
        CourseContent file = storedFile(false);

        assertNotFound(() -> service.downloadLink(file.getId(), null));
    }

    @Test
    void someoneOutsideTheCohortCannotReadItsFile() {
        CourseContent file = storedFile(true);

        assertForbidden(() -> service.downloadLink(file.getId(), null));

        verify(storage, never()).presignDownload(anyString(), anyString(), anyBoolean(), any());
    }

    @Test
    void aFileOfASectionIsReadWithTheRulesOfTheSection() {
        CourseContent file = storedFileInSection();
        when(storage.presignDownload(anyString(), anyString(), anyBoolean(), any())).thenReturn("https://read");

        service.downloadLink(file.getId(), null);

        verify(sections).getById(section.getId());
    }

    // ---------------------------------------------------------------- deleting

    @Test
    void deletesTheRecordBeforeTheObject() {
        CourseContent file = storedFile(true);

        service.delete(file.getId());

        var order = inOrder(contents, storage);
        order.verify(contents).delete(file);
        order.verify(storage).deleteQuietly(file.getObjectKey());
    }

    @Test
    void theTutorIsToldBeforeTheObjectIsDeleted() {
        CourseContent file = storedFile(true);

        service.delete(file.getId());

        var order = inOrder(materialEvents, storage);
        order.verify(materialEvents).retired(file, USER);
        order.verify(storage).deleteQuietly(file.getObjectKey());
    }

    @Test
    void doesNotDeleteObjectFromStorageWhenOtherContentsReferenceSameObjectKey() {
        CourseContent file = storedFile(true);
        when(contents.countByObjectKey(file.getObjectKey())).thenReturn(1L);

        service.delete(file.getId());

        verify(materialEvents).retired(file, USER);
        verify(storage, never()).deleteQuietly(anyString());
        verify(contents).delete(file);
    }

    @Test
    void deletingALinkTellsTheTutorToo() {
        CourseContent link = link();

        service.delete(link.getId());

        verify(materialEvents).retired(eq(link), any());
    }

    @Test
    void theStorageIsNeverAskedToFailTheDelete() {
        CourseContent file = storedFile(true);

        service.delete(file.getId());

        // The object goes quietly once the record is gone: a storage outage leaves an orphan
        // object, never a record pointing to a missing file.
        verify(storage, never()).delete(anyString());
        verify(storage).deleteQuietly(file.getObjectKey());
    }

    @Test
    void deletingALinkNeverTouchesTheStorage() {
        CourseContent link = link();

        service.delete(link.getId());

        verify(storage, never()).delete(anyString());
        verify(storage, never()).deleteQuietly(anyString());
        verify(contents).delete(link);
    }

    // ---------------------------------------------------------------- editing what describes a content

    private static final String REVISION_ZERO = "\"0\"";

    @Test
    void publishingInteractiveHtmlUsesTheExactRemotePermissionWithoutRoleFallback() {
        CreateCourseContentRequestDto request = file("actividad.html", "text/html", 4096L)
                .type(CourseContentTypeDto.HTML_INTERACTIVE).courseSectionId(section.getId());

        CreatedContent created = service.create(cohort.getId(), request);

        assertThat(created.content().getType()).isEqualTo(CourseContentType.HTML_INTERACTIVE);
        verify(permissionEvaluator).require(any(AuthzIdentity.class),
                eq(ContentPermissions.INTERACTIVE_HTML_WRITE), argThat(roles -> roles.length == 0), eq(true));
        verify(contents).save(any(CourseContent.class));
        verify(storage).presignUpload(anyString(), anyString(), anyLong(), any());
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"PROFESSOR", "GESTOR", "ADMIN"})
    void publishingInteractiveHtmlIsDeniedWhenTheCatalogDoesNotGrantThePermission(String role) {
        setAuthzRoles(role);
        doThrow(new PermissionDeniedException()).when(permissionEvaluator)
                .require(any(AuthzIdentity.class), eq(ContentPermissions.INTERACTIVE_HTML_WRITE),
                        any(String[].class), eq(true));

        assertForbidden(() -> service.create(cohort.getId(), file("actividad.html", "text/html", 4096L)
                .type(CourseContentTypeDto.HTML_INTERACTIVE).courseSectionId(section.getId())));

        verify(permissionEvaluator).require(any(AuthzIdentity.class),
                eq(ContentPermissions.INTERACTIVE_HTML_WRITE), argThat(roles -> roles.length == 0), eq(true));
        assertNothingPersisted();
    }

    @Test
    void interactiveHtmlFailsClosedWhenRemoteAuthorizationIsNotEnforcing() {
        authzProperties.setMode(AuthzProperties.Mode.OFF);
        setAuthzRoles("ADMIN");

        assertForbidden(() -> service.create(cohort.getId(), file("actividad.html", "text/html", 4096L)
                .type(CourseContentTypeDto.HTML_INTERACTIVE).courseSectionId(section.getId())));

        verifyNoInteractions(permissionEvaluator);
        assertNothingPersisted();
    }

    @Test
    void replacingOrConfirmingInteractiveHtmlRequiresTheSameRemotePermission() {
        CourseContent file = CourseContent.pendingFile(cohort, section, "Actividad",
                new StoredFileInfo("cohorts/x/actividad.html", "actividad.html", "text/html", 10L), USER,
                CourseContentType.HTML_INTERACTIVE);
        register(file, true);
        doThrow(new PermissionDeniedException()).when(permissionEvaluator)
                .require(any(AuthzIdentity.class), eq(ContentPermissions.INTERACTIVE_HTML_WRITE),
                        any(String[].class), eq(true));

        assertForbidden(() -> service.replace(file.getId(), new ReplaceCourseContentRequestDto()
                .fileName("nueva.html").contentType("text/html").size(20L)));
        assertForbidden(() -> service.confirm(file.getId()));

        verify(permissionEvaluator, org.mockito.Mockito.times(2)).require(any(AuthzIdentity.class),
                eq(ContentPermissions.INTERACTIVE_HTML_WRITE), argThat(roles -> roles.length == 0), eq(true));
        verifyNoInteractions(storage);
        verify(contents, never()).save(any());
    }

    @Test
    void editingTheTitleAndTheDescriptionLeavesTheMaterialAloneAndTellsNobody() {
        CourseContent guide = link();
        int version = guide.getMaterialVersion();
        MaterialIndexingStatus indexing = guide.getIndexingStatus();

        CourseContent edited = service.update(guide.getId(), "  Guia de estudio  ", " Leer primero ", REVISION_ZERO);

        assertThat(edited.getTitle()).isEqualTo("Guia de estudio");
        assertThat(edited.getDescription()).isEqualTo("Leer primero");
        assertThat(edited.getExternalUrl()).isEqualTo("https://example.com/guia");
        assertThat(edited.getMaterialVersion()).isEqualTo(version);
        assertThat(edited.getIndexingStatus()).isEqualTo(indexing);
        assertThat(edited.getLastUpdatedUser()).isEqualTo(USER);
        verify(contents).saveAndFlush(guide);
        verifyNoInteractions(materialEvents, storage);
    }

    @Test
    void editingAFileKeepsItsObjectAndItsVersion() {
        CourseContent file = storedFile(true);
        String key = file.getObjectKey();

        service.update(file.getId(), "Informe final", null, REVISION_ZERO);

        assertThat(file.getTitle()).isEqualTo("Informe final");
        assertThat(file.getObjectKey()).isEqualTo(key);
        assertThat(file.getMaterialVersion()).isEqualTo(1);
        verifyNoInteractions(materialEvents, storage);
    }

    @Test
    void sendingOnlyTheDescriptionKeepsTheTitleAndABlankOneClearsIt() {
        CourseContent guide = link();

        service.update(guide.getId(), null, "Capitulo 2", REVISION_ZERO);
        assertThat(guide.getTitle()).isEqualTo("Guia");
        assertThat(guide.getDescription()).isEqualTo("Capitulo 2");

        service.update(guide.getId(), null, "   ", "\"1\"");
        assertThat(guide.getDescription()).isNull();
        assertThat(guide.getTitle()).isEqualTo("Guia");
    }

    @Test
    void theDescriptionKeepsItsLineBreaksButNotOtherControlCharacters() {
        CourseContent guide = link();

        service.update(guide.getId(), null, "Linea 1\r\nLinea\u0000 2", REVISION_ZERO);

        assertThat(guide.getDescription()).isEqualTo("Linea 1\r\nLinea 2");
    }

    @Test
    void replacingTheFileOrConfirmingItAdvancesTheEditorialRevision() {
        CourseContent file = storedFile(true);
        file.registerVerifiedBytes("a".repeat(64));
        long start = file.getEditRevision();

        service.replace(file.getId(), new ReplaceCourseContentRequestDto()
                .fileName("nuevo.pdf").contentType("application/pdf").size(2000L).title("Otro"));
        long afterReplace = file.getEditRevision();
        file.applyPendingReplacement("b".repeat(64), USER);

        assertThat(afterReplace).isGreaterThan(start);
        assertThat(file.getEditRevision()).isGreaterThan(afterReplace);
        assertStatus(() -> service.update(file.getId(), "Pisado", null, "\"" + start + "\""),
                HttpStatus.PRECONDITION_FAILED);
    }

    @Test
    void editingATitleUpdatesTheReplacementTitlePending() {
        CourseContent file = storedFile(true);
        file.registerVerifiedBytes("a".repeat(64));
        service.replace(file.getId(), new ReplaceCourseContentRequestDto()
                .fileName("nuevo.pdf").contentType("application/pdf").size(2000L).title("Titulo viejo"));
        assertThat(file.getPendingTitle()).isEqualTo("Titulo viejo");

        service.update(file.getId(), "Titulo nuevo", null, "\"" + file.getEditRevision() + "\"");

        assertThat(file.getTitle()).isEqualTo("Titulo nuevo");
        assertThat(file.getPendingTitle()).isEqualTo("Titulo nuevo");
        assertThat(file.hasPendingReplacement()).isTrue();
        file.applyPendingReplacement("b".repeat(64), USER);
        assertThat(file.getTitle()).isEqualTo("Titulo nuevo");
    }

    @Test
    void editingWithoutTheRevisionAsksForItFirst() {
        CourseContent guide = link();

        assertStatus(() -> service.update(guide.getId(), "Otro", null, null), HttpStatus.PRECONDITION_REQUIRED);
        assertStatus(() -> service.update(guide.getId(), "Otro", null, "  "), HttpStatus.PRECONDITION_REQUIRED);

        assertThat(guide.getTitle()).isEqualTo("Guia");
        verify(contents, never()).save(any());
    }

    @Test
    void aMalformedRevisionIsABadRequest() {
        CourseContent guide = link();

        assertBadRequest(() -> service.update(guide.getId(), "Otro", null, "0"));
        assertStatus(() -> service.update(guide.getId(), "Otro", null, "W/\"0\""),
                HttpStatus.PRECONDITION_FAILED);
        verify(contents, never()).save(any());
    }

    @Test
    void aStaleRevisionIsAConflictSoTheCallerReloads() {
        CourseContent guide = link();
        ReflectionTestUtils.setField(guide, "editRevision", 3L);

        assertStatus(() -> service.update(guide.getId(), "Otro", null, REVISION_ZERO),
                HttpStatus.PRECONDITION_FAILED);
        service.update(guide.getId(), "Otro", null, "\"3\"");

        assertThat(guide.getTitle()).isEqualTo("Otro");
    }

    @Test
    void wildcardAndAnyMatchingStrongTagSatisfyIfMatch() {
        CourseContent guide = link();

        service.update(guide.getId(), "Con wildcard", null, "*");
        service.update(guide.getId(), "Con lista", null, "W/\"0\", \"1\"");

        assertThat(guide.getTitle()).isEqualTo("Con lista");
    }

    @Test
    void backgroundRowUpdatesDoNotInvalidateTheEditorialRevision() {
        CourseContent guide = link();
        ReflectionTestUtils.setField(guide, "rowVersion", 7L);

        service.update(guide.getId(), "Editado", null, REVISION_ZERO);

        assertThat(guide.getTitle()).isEqualTo("Editado");
        assertThat(guide.getEditRevision()).isEqualTo(1L);
    }

    @Test
    void editingNeedsSomethingToChangeAndValidValues() {
        CourseContent guide = link();

        assertBadRequest(() -> service.update(guide.getId(), null, null, REVISION_ZERO));
        assertBadRequest(() -> service.update(guide.getId(), "   ", null, REVISION_ZERO));
        assertBadRequest(() -> service.update(guide.getId(), "x".repeat(201), null, REVISION_ZERO));
        assertBadRequest(() -> service.update(guide.getId(), null, "x".repeat(2001), REVISION_ZERO));
        assertThat(guide.getTitle()).isEqualTo("Guia");
        verify(contents, never()).save(any());
    }

    @Test
    void aProfessorWithoutWriteAccessCannotEdit() {
        CourseContent guide = link();
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "no")).when(policy)
                .assertCanWrite(cohort.getId(), USER);

        assertForbidden(() -> service.update(guide.getId(), "Otro", null, REVISION_ZERO));

        assertThat(guide.getTitle()).isEqualTo("Guia");
        verify(contents, never()).save(any());
    }

    @Test
    void anArchivedCohortCannotBeEdited() {
        CourseContent guide = link();
        when(policy.requireActiveCohort(cohort.getId()))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "archived"));

        assertStatus(() -> service.update(guide.getId(), "Otro", null, REVISION_ZERO), HttpStatus.CONFLICT);

        verify(contents, never()).save(any());
    }

    @Test
    void aFileAwaitingItsUploadConfirmationCannotBeEditedYet() {
        CourseContent file = storedFile(false);

        assertStatus(() -> service.update(file.getId(), "Otro", null, REVISION_ZERO), HttpStatus.CONFLICT);

        assertThat(file.getTitle()).isEqualTo("Informe");
        verify(contents, never()).save(any());
    }

    @Test
    void editingAnUnknownContentIsNotFound() {
        UUID unknown = UUID.randomUUID();
        when(contents.findById(unknown)).thenReturn(Optional.empty());

        assertNotFound(() -> service.update(unknown, "Otro", null, REVISION_ZERO));
    }

    @Test
    void readingOneContentFollowsTheRulesOfItsCohort() {
        CourseContent guide = link();
        when(policy.isTeacherViewer(cohort.getId(), USER)).thenReturn(true);

        assertThat(service.get(guide.getId())).isSameAs(guide);
    }

    @Test
    void aStudentOfTheCohortReadsContentToo() {
        CourseContent guide = link();
        when(policy.isStudentViewer(cohort.getId(), USER)).thenReturn(true);

        assertThat(service.get(guide.getId())).isSameAs(guide);
    }

    @Test
    void whoDoesNotBelongToTheCohortCannotReadAContent() {
        CourseContent guide = link();

        assertForbidden(() -> service.get(guide.getId()));
    }

    @Test
    void aContentInASectionIsReadWithTheRulesOfTheSection() {
        CourseContent file = storedFileInSection();

        assertThat(service.get(file.getId())).isSameAs(file);
        verify(sections).getById(section.getId());
    }

    @Test
    void aContentWhoseFileIsNotVerifiedIsNotFoundForEveryone() {
        CourseContent file = storedFile(false);
        when(policy.isTeacherViewer(cohort.getId(), USER)).thenReturn(true);

        assertNotFound(() -> service.get(file.getId()));
    }

    @Test
    void aClonedContentKeepsTheDescription() {
        CourseContent source = link();
        service.update(source.getId(), null, "Capitulo 3", REVISION_ZERO);
        CourseContent clone = CourseContent.external(cohort, null, "Guia",
                new ExternalLink(CourseContentType.LINK, "https://example.com/guia"), USER);

        clone.preserveDescriptionFrom(source);

        assertThat(clone.getDescription()).isEqualTo("Capitulo 3");
    }

    // ---------------------------------------------------------------- helpers

    private CourseContent storedFile(boolean ready) {
        CourseContent file = CourseContent.pendingFile(cohort, null, "Informe",
                new StoredFileInfo("cohorts/x/y.pdf", "informe.pdf", "application/pdf", 10), USER);
        return register(file, ready);
    }

    private CourseContent storedFileInSection() {
        CourseContent file = CourseContent.pendingFile(cohort, section, "Informe",
                new StoredFileInfo("cohorts/x/z.pdf", "informe.pdf", "application/pdf", 10), USER);
        return register(file, true);
    }

    private CourseContent link() {
        return register(CourseContent.external(cohort, null, "Guia",
                new ExternalLink(CourseContentType.LINK, "https://example.com/guia"), USER), false);
    }

    private CourseContent videoWithTranscript(String transcriptUrl) {
        return register(CourseContent.external(cohort, null, "Video Clase",
                new ExternalLink(CourseContentType.VIDEO_EXTERNAL, "https://youtu.be/video123"), USER, transcriptUrl), false);
    }

    private CourseContent publishedPrivateRepository() {
        return register(CourseContent.githubRepository(cohort, null, "Repo",
                new RepositoryVersion("utn", "tp-final", "main", SHA, null, false, true), USER), false);
    }

    private CourseContent publishedRepository() {
        return register(CourseContent.githubRepository(cohort, null, "Repo", snapshot().version(), USER), false);
    }

    private static RepositorySnapshot snapshot() {
        return new RepositorySnapshot(new RepositoryVersion("utn", "tp-final", "main", SHA, "TP", false),
                List.of(new GitHubTree.Entry("README.md", false, 10L)));
    }

    private CourseContent register(CourseContent content, boolean ready) {
        ReflectionTestUtils.setField(content, "id", UUID.randomUUID());
        if (ready && !content.isReady()) {
            content.markReady(USER);
        }
        when(contents.findById(content.getId())).thenReturn(Optional.of(content));
        return content;
    }

    private static CreateCourseContentRequestDto file(String name, String type, Long size) {
        return new CreateCourseContentRequestDto().type(CourseContentTypeDto.FILE).title("Informe")
                .fileName(name).contentType(type).size(size);
    }

    private static CreateCourseContentRequestDto external(CourseContentTypeDto type, String url) {
        return new CreateCourseContentRequestDto().type(type).title("Material").externalUrl(url);
    }

    @Test
    void isTeacherViewerReturnsTrueWhenPolicyAllowsIt() {
        when(policy.isTeacherViewer(cohort.getId(), USER)).thenReturn(true);
        assertThat(service.isTeacherViewer(cohort.getId())).isTrue();
    }

    @Test
    void isTeacherViewerReturnsFalseWhenPolicyDeniesIt() {
        when(policy.isTeacherViewer(cohort.getId(), USER)).thenReturn(false);
        assertThat(service.isTeacherViewer(cohort.getId())).isFalse();
    }

    private void assertNothingPersisted() {
        verify(contents, never()).save(any());
        verify(storage, never()).presignUpload(anyString(), anyString(), anyLong(), any());
    }

    private static void assertBadRequest(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertStatus(call, HttpStatus.BAD_REQUEST);
    }

    private static void assertForbidden(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertStatus(call, HttpStatus.FORBIDDEN);
    }

    private static void assertNotFound(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertStatus(call, HttpStatus.NOT_FOUND);
    }

    private static void assertStatus(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, HttpStatus status) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(status));
    }
}
