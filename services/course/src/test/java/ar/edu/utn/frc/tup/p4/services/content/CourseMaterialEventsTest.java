package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionCondition;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentType;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.ExternalLink;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.entities.RestrictionConditionType;
import ar.edu.utn.frc.tup.p4.entities.StoredFileInfo;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialPublished;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialRetired;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseSectionAvailabilityChanged;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.MaterialOwnership;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.repositories.ContentRestrictionSetRepository;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Covers what the AI tutor is told about a file, and which files it is told about. */
class CourseMaterialEventsTest {

    private static final UUID USER = UUID.randomUUID();

    private static final String HASH = "a".repeat(64);

    private static final String UNKNOWN_TYPE = "application/zip";

    private static final String LINK_URL = "https://example.com/guia";

    private ApplicationEventPublisher publisher;

    private ObjectStorageService storage;

    private RepositoryTrees repositoryTrees;

    private CourseCohort cohort;

    private CourseSection section;

    private CourseMaterialEvents events;

    @BeforeEach
    void setUp() {
        publisher = mock(ApplicationEventPublisher.class);
        storage = mock(ObjectStorageService.class);
        repositoryTrees = mock(RepositoryTrees.class);
        when(repositoryTrees.selectionOf(any())).thenReturn(RepositorySelection.all());
        cohort = new CourseCohort();
        ReflectionTestUtils.setField(cohort, "id", UUID.randomUUID());
        section = new CourseSection(cohort, "Unidad 1", "d", 0);
        ReflectionTestUtils.setField(section, "id", UUID.randomUUID());
        when(storage.bucket()).thenReturn("course-materials");
        when(storage.presignDownload(eq("cohorts/x/y.pdf"), eq("apunte.pdf"), eq(false),
                eq(CourseContentService.DOWNLOAD_TTL))).thenReturn("https://read");
        events = new CourseMaterialEvents(publisher, storage, repositoryTrees);
    }

    @Test
    void announcesAVerifiedPdfWithItsHashAndWhereToReadIt() {
        CourseContent pdf = verifiedFile("application/pdf", section);

        events.published(pdf);

        CourseMaterialPublished payload = publishedPayload();
        assertThat(payload.materialId()).isEqualTo(pdf.getId());
        assertThat(payload.version()).isEqualTo(1);
        assertThat(payload.sourceType()).isEqualTo("FILE");
        assertThat(payload.url()).isNull();
        assertThat(payload.object().bucket()).isEqualTo("course-materials");
        assertThat(payload.object().key()).isEqualTo("cohorts/x/y.pdf");
        assertThat(payload.object().uri()).isEqualTo("https://read");
        assertThat(payload.contentHash().algorithm()).isEqualTo("SHA-256");
        assertThat(payload.contentHash().value()).isEqualTo(HASH);
        assertThat(payload.sizeBytes()).isEqualTo(10);
        assertThat(payload.mediaType()).isEqualTo("application/pdf");
        assertThat(payload.fileName()).isEqualTo("apunte.pdf");
        assertThat(payload.language()).isEqualTo("es");
        assertThat(payload.ownership().uploadedBy()).isEqualTo(USER);
        assertThat(payload.ownership().ownerService()).isEqualTo("courses-service");
        assertThat(payload.publishedAt()).isNotNull();
    }

    @Test
    void theUnitIsTheSectionAndTheTopicIsTheTitleOfTheFile() {
        events.published(verifiedFile("application/pdf", section));

        CourseMaterialPublished payload = publishedPayload();
        assertThat(payload.courseCohortId()).isEqualTo(cohort.getId());
        assertThat(payload.courseSectionId()).isEqualTo(section.getId());
        assertThat(payload.unit()).isEqualTo("Unidad 1");
        assertThat(payload.topic()).isEqualTo("Apunte");
    }

    @Test
    void aFileOfTheCohortItselfHasNoUnit() {
        events.published(verifiedFile("application/pdf", null));

        CourseMaterialPublished payload = publishedPayload();
        assertThat(payload.courseCohortId()).isEqualTo(cohort.getId());
        assertThat(payload.courseSectionId()).isNull();
        assertThat(payload.unit()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"application/pdf", "text/plain", "text/csv",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "image/png", "image/jpeg", "image/webp"})
    void everyKindOfFileIsAnnounced(String documentType) {
        events.published(verifiedFile(documentType, section));

        verify(publisher).publishEvent(any(Object.class));
    }

    @Test
    void aFileTheTutorCannotReadIsNotAnnounced() {
        events.published(verifiedFile(UNKNOWN_TYPE, section));

        verifyNoInteractions(publisher);
    }

    @Test
    void aFileStillPendingIsNotAnnounced() {
        events.published(pendingFile("application/pdf"));

        verifyNoInteractions(publisher);
    }

    @Test
    void retiringAnAnnouncedFileNamesTheMaterialAndWhoDeletedIt() {
        CourseContent pdf = verifiedFile("application/pdf", section);
        UUID actor = UUID.randomUUID();

        events.retired(pdf, actor);

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(publisher).publishEvent(captor.capture());
        CourseMaterialRetired payload = (CourseMaterialRetired) captor.getValue();
        assertThat(payload.materialId()).isEqualTo(pdf.getId());
        assertThat(payload.version()).isEqualTo(1);
        assertThat(payload.courseCohortId()).isEqualTo(cohort.getId());
        assertThat(payload.retiredBy()).isEqualTo(actor);
        assertThat(payload.retiredAt()).isNotNull();
    }

    @Test
    void retiringAFileThatWasNeverAnnouncedSaysNothing() {
        events.retired(verifiedFile(UNKNOWN_TYPE, section), UUID.randomUUID());
        events.retired(pendingFile("application/pdf"), UUID.randomUUID());

        verify(publisher, org.mockito.Mockito.never()).publishEvent(any(Object.class));
    }

    @Test
    void aLinkIsAnnouncedWithItsUrlAndNoFileData() {
        CourseContent link = web(CourseContentType.LINK, section);

        events.published(link);

        CourseMaterialPublished payload = publishedPayload();
        assertThat(payload.materialId()).isEqualTo(link.getId());
        assertThat(payload.sourceType()).isEqualTo("LINK");
        assertThat(payload.url()).isEqualTo(LINK_URL);
        assertThat(payload.object()).isNull();
        assertThat(payload.contentHash()).isNull();
        assertThat(payload.sizeBytes()).isNull();
        assertThat(payload.mediaType()).isNull();
        assertThat(payload.fileName()).isNull();
        assertThat(payload.unit()).isEqualTo("Unidad 1");
        assertThat(payload.topic()).isEqualTo("Enlace");
        verifyNoInteractions(storage);
    }

    @Test
    void anExternalVideoIsAnnouncedAsAVideo() {
        events.published(web(CourseContentType.VIDEO_EXTERNAL, null));

        CourseMaterialPublished payload = publishedPayload();
        assertThat(payload.sourceType()).isEqualTo("VIDEO");
        assertThat(payload.url()).isEqualTo(LINK_URL);
        assertThat(payload.transcriptUrl()).isNull();
        assertThat(payload.courseSectionId()).isNull();
    }

    @Test
    void aPublicGithubRepositoryIsAnnouncedWithItsPinnedCommitAndIdentity() {
        CourseContent repository = CourseContent.githubRepository(cohort, section, "Repo del TP",
                new RepositoryVersion("utn", "tp-final", "main", "0123456789abcdef0123456789abcdef01234567",
                        null, false), USER);
        ReflectionTestUtils.setField(repository, "id", UUID.randomUUID());

        events.published(repository);

        CourseMaterialPublished payload = publishedPayload();
        assertThat(payload.sourceType()).isEqualTo("REPOSITORY");
        assertThat(payload.url())
                .isEqualTo("https://github.com/utn/tp-final/tree/0123456789abcdef0123456789abcdef01234567");
        assertThat(payload.object()).isNull();
        assertThat(payload.contentHash()).isNull();
        assertThat(payload.repository().provider()).isEqualTo("GITHUB");
        assertThat(payload.repository().owner()).isEqualTo("utn");
        assertThat(payload.repository().repo()).isEqualTo("tp-final");
        assertThat(payload.repository().ref()).isEqualTo("main");
        assertThat(payload.repository().commitSha()).isEqualTo("0123456789abcdef0123456789abcdef01234567");
        assertThat(payload.repository().selection()).isNull();
        assertThat(payload.title()).isEqualTo("Repo del TP");
        assertThat(payload.topic()).isEqualTo("Repo del TP");
        verifyNoInteractions(storage);
    }

    @Test
    void aRepositoryAnnouncesTheSelectionItsTeacherPublished() {
        CourseContent repository = CourseContent.githubRepository(cohort, section, "Repo del TP",
                new RepositoryVersion("utn", "tp-final", "main", "0123456789abcdef0123456789abcdef01234567",
                        null, false), USER);
        ReflectionTestUtils.setField(repository, "id", UUID.randomUUID());
        when(repositoryTrees.selectionOf(repository.getId()))
                .thenReturn(new RepositorySelection(List.of("src"), List.of("docs")));

        events.published(repository);

        CourseMaterialPublished payload = publishedPayload();
        assertThat(payload.repository().selection().includes()).containsExactly("src");
        assertThat(payload.repository().selection().excludes()).containsExactly("docs");
    }

    @Test
    void anExternalVideoIsAnnouncedWithTranscriptUrl() {
        CourseContent video = CourseContent.external(cohort, section, "Video",
                new ExternalLink(CourseContentType.VIDEO_EXTERNAL, LINK_URL), USER, "https://example.com/transcript.vtt");
        ReflectionTestUtils.setField(video, "id", UUID.randomUUID());

        events.published(video);

        CourseMaterialPublished payload = publishedPayload();
        assertThat(payload.sourceType()).isEqualTo("VIDEO");
        assertThat(payload.url()).isEqualTo(LINK_URL);
        assertThat(payload.transcriptUrl()).isEqualTo("https://example.com/transcript.vtt");
    }

    @Test
    void aPrivateRepositoryIsNotAnnouncedEvenWithAStaleIndexingStatus() {
        CourseContent repository = CourseContent.githubRepository(cohort, section, "Repo privado",
                new RepositoryVersion("utn", "tp-final", "main", "0123456789abcdef0123456789abcdef01234567",
                        null, false, true), USER);
        ReflectionTestUtils.setField(repository, "id", UUID.randomUUID());
        repository.announce();

        events.published(repository);

        verify(publisher, org.mockito.Mockito.never()).publishEvent(any());
    }

    @Test
    void aReplacementPublishesOneTransition() {
        CourseMaterialRetired retired = new CourseMaterialRetired(UUID.randomUUID(), 1, cohort.getId(),
                USER, Instant.now());
        CourseMaterialPublished published = new CourseMaterialPublished(UUID.randomUUID(), 2, "LINK",
                null, null, null, null, null, LINK_URL, null, cohort.getId(), null, null, "Guia",
                "es", new MaterialOwnership(USER, "courses-service"), Instant.now(), "Guia", null,
                null, null, null, null, null);

        events.replaced(retired, published);

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(publisher).publishEvent(captor.capture());
        CourseMaterialReplacement replacement = (CourseMaterialReplacement) captor.getValue();
        assertThat(replacement.retired()).isSameAs(retired);
        assertThat(replacement.published()).isSameAs(published);
    }

    @Test
    void aReplacementWithoutVersionsDoesNotPublish() {
        events.replaced(null, null);

        verify(publisher, org.mockito.Mockito.never()).publishEvent(any());
    }

    @Test
    void aRejectedEventDoesNotBreakTheCaller() {
        doThrow(new TaskRejectedException("the material queue is full"))
                .when(publisher).publishEvent(any(Object.class));

        events.published(web(CourseContentType.LINK, section));

        verify(publisher).publishEvent(any(Object.class));
    }

    @Test
    void retiringALinkNamesTheMaterial() {
        CourseContent link = web(CourseContentType.LINK, section);

        events.retired(link, USER);

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(publisher).publishEvent(captor.capture());
        assertThat(((CourseMaterialRetired) captor.getValue()).materialId()).isEqualTo(link.getId());
    }

    @Test
    void hasTheoreticalTextDetectsNonEmptyContent() {
        assertThat(CourseMaterialEvents.hasTheoreticalText(null)).isFalse();
        assertThat(CourseMaterialEvents.hasTheoreticalText(Map.of())).isFalse();
        assertThat(CourseMaterialEvents.hasTheoreticalText(Map.of("content", Map.of("html", "")))).isFalse();
        assertThat(CourseMaterialEvents.hasTheoreticalText(Map.of("content", Map.of("html", "   ")))).isFalse();
        assertThat(CourseMaterialEvents.hasTheoreticalText(Map.of("content", Map.of("html", "<p></p><br/>")))).isFalse();
        assertThat(CourseMaterialEvents.hasTheoreticalText(Map.of("content", Map.of("html", "<h1>Intro</h1>")))).isTrue();
        assertThat(CourseMaterialEvents.hasTheoreticalText(
                Map.of("content", Map.of("format", "MARKDOWN", "html", "# Header")))).isTrue();
        assertThat(CourseMaterialEvents.hasTheoreticalText(
                Map.of("content", Map.of("format", "MARKDOWN", "html", "   ")))).isFalse();
    }

    @Test
    void sectionPublicationBuildsContractSanitized() {
        section.setRevision(3);
        section.setSettings(Map.of("content", Map.of("format", "HTML",
                "html", "<h2>Tema</h2><script>alert(1)</script><iframe src='evil.com'></iframe>"
                        + "<p style=\"color: red; behavior: url(x);\">Texto</p>")));

        CourseMaterialPublished publication = events.sectionPublication(section, USER);

        assertThat(publication).isNotNull();
        assertThat(publication.materialId()).isEqualTo(section.getId());
        assertThat(publication.version()).isEqualTo(3);
        assertThat(publication.sourceType()).isEqualTo(CourseEventTypes.SOURCE_SECTION);
        assertThat(publication.courseCohortId()).isEqualTo(cohort.getId());
        assertThat(publication.courseSectionId()).isEqualTo(section.getId());
        assertThat(publication.unit()).isEqualTo(section.getTitle());
        assertThat(publication.unitOrder()).isEqualTo(section.getOrderIndex());
        assertThat(publication.sectionContent().format()).isEqualTo("HTML");
        assertThat(publication.sectionContent().text()).contains("Tema").contains("Texto");
        assertThat(publication.sectionContent().text()).contains("style=\"color: red\"");
        assertThat(publication.sectionContent().text()).doesNotContain("behavior");
        assertThat(publication.sectionContent().text()).doesNotContain("<script>").doesNotContain("<iframe>");
        assertThat(publication.ownership().uploadedBy()).isEqualTo(USER);
    }

    @Test
    void sectionRetirementBuildsPayload() {
        CourseMaterialRetired retirement = events.sectionRetirement(section, 5, USER);

        assertThat(retirement).isNotNull();
        assertThat(retirement.materialId()).isEqualTo(section.getId());
        assertThat(retirement.version()).isEqualTo(5);
        assertThat(retirement.courseCohortId()).isEqualTo(cohort.getId());
        assertThat(retirement.retiredBy()).isEqualTo(USER);
    }

    private CourseMaterialPublished publishedPayload() {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(publisher).publishEvent(captor.capture());
        return (CourseMaterialPublished) captor.getValue();
    }

    private CourseContent web(CourseContentType type, CourseSection inSection) {
        CourseContent link = CourseContent.external(cohort, inSection, "Enlace",
                new ExternalLink(type, LINK_URL), USER);
        ReflectionTestUtils.setField(link, "id", UUID.randomUUID());
        return link;
    }

    private CourseContent pendingFile(String contentType) {
        CourseContent file = CourseContent.pendingFile(cohort, section, "Apunte",
                new StoredFileInfo("cohorts/x/y.pdf", "apunte.pdf", contentType, 10), USER);
        ReflectionTestUtils.setField(file, "id", UUID.randomUUID());
        return file;
    }

    private CourseContent verifiedFile(String contentType, CourseSection inSection) {
        CourseContent file = CourseContent.pendingFile(cohort, inSection, "Apunte",
                new StoredFileInfo("cohorts/x/y.pdf", "apunte.pdf", contentType, 10), USER);
        ReflectionTestUtils.setField(file, "id", UUID.randomUUID());
        file.markReady(USER);
        file.registerVerifiedBytes(HASH);
        return file;
    }

    @Test
    void publishedMaterialIncludesSectionAvailabilityWindowWhenPresent() {
        ContentRestrictionSetRepository restrictionRepo = mock(ContentRestrictionSetRepository.class);
        CourseMaterialEvents eventsWithRepo = new CourseMaterialEvents(
                publisher, storage, repositoryTrees, restrictionRepo);

        java.time.OffsetDateTime from = java.time.OffsetDateTime.parse("2026-11-08T10:00:00Z");
        java.time.OffsetDateTime until = java.time.OffsetDateTime.parse("2026-11-08T11:00:00Z");
        ContentRestrictionSet set = new ContentRestrictionSet(section, USER);
        set.addCondition(ContentRestrictionCondition.date(from, until, 0, USER));
        when(restrictionRepo.findByCourseSectionIdAndActiveTrue(section.getId()))
                .thenReturn(java.util.Optional.of(set));

        CourseContent pdf = verifiedFile("application/pdf", section);
        eventsWithRepo.published(pdf);

        CourseMaterialPublished payload = publishedPayload();
        assertThat(payload.availableFrom()).isEqualTo(from.toInstant());
        assertThat(payload.availableUntil()).isEqualTo(until.toInstant());
    }

    @Test
    void publishedMaterialLeavesAvailabilityWindowNullWhenNoRestrictionExists() {
        ContentRestrictionSetRepository restrictionRepo = mock(ContentRestrictionSetRepository.class);
        CourseMaterialEvents eventsWithRepo = new CourseMaterialEvents(
                publisher, storage, repositoryTrees, restrictionRepo);

        when(restrictionRepo.findByCourseSectionIdAndActiveTrue(section.getId()))
                .thenReturn(java.util.Optional.empty());

        CourseContent pdf = verifiedFile("application/pdf", section);
        eventsWithRepo.published(pdf);

        CourseMaterialPublished payload = publishedPayload();
        assertThat(payload.availableFrom()).isNull();
        assertThat(payload.availableUntil()).isNull();
    }

    @Test
    void sectionAvailabilityChangedDispatchesEvent() {
        UUID cohortId = UUID.randomUUID();
        UUID secId = UUID.randomUUID();
        Instant from = Instant.now();
        Instant until = from.plusSeconds(3600);

        events.sectionAvailabilityChanged(cohortId, secId, from, until);

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(publisher).publishEvent(captor.capture());
        assertThat(captor.getValue()).isInstanceOf(CourseSectionAvailabilityChanged.class);
        CourseSectionAvailabilityChanged payload = (CourseSectionAvailabilityChanged) captor.getValue();
        assertThat(payload.courseCohortId()).isEqualTo(cohortId);
        assertThat(payload.sectionId()).isEqualTo(secId);
        assertThat(payload.availableFrom()).isEqualTo(from);
        assertThat(payload.availableUntil()).isEqualTo(until);
        assertThat(payload.changedAt()).isNotNull();
    }
}
