package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.clients.GitHubTree;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentType;
import ar.edu.utn.frc.tup.p4.entities.ExternalLink;
import ar.edu.utn.frc.tup.p4.entities.MaterialIndexingStatus;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialPublished;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialRetired;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.MaterialOwnership;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Covers the decisions taken when a repository refresh is committed. */
class RepositoryRefreshServiceTest {

    private static final String OLD_SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String NEW_SHA = "fedcba9876543210fedcba9876543210fedcba98";

    private static final UUID USER = UUID.randomUUID();

    private CourseContentRepository contents;

    private RepositorySnapshotService repositories;

    private CourseMaterialEvents events;

    private RepositoryRefreshService service;

    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        contents = mock(CourseContentRepository.class);
        repositories = mock(RepositorySnapshotService.class);
        events = mock(CourseMaterialEvents.class);
        service = new RepositoryRefreshService(contents, repositories, events);
        cohort = new CourseCohort();
        ReflectionTestUtils.setField(cohort, "id", UUID.randomUUID());
        when(contents.save(any(CourseContent.class))).thenAnswer(call -> call.getArgument(0));
        when(repositories.repin(any(CourseContent.class), any(RepositorySnapshot.class), any(UUID.class)))
                .thenAnswer(call -> repin(call.getArgument(0), call.getArgument(1), call.getArgument(2)));
        when(repositories.reselect(any(CourseContent.class), any(RepositorySnapshot.class),
                any(RepositorySelection.class), any(UUID.class)))
                .thenAnswer(call -> repin(call.getArgument(0), call.getArgument(1), call.getArgument(3)));
        when(repositories.selectionOf(any(UUID.class))).thenReturn(RepositorySelection.all());
        when(events.retirement(any(CourseContent.class), any()))
                .thenAnswer(call -> retirement(call.getArgument(0), call.getArgument(1)));
        when(events.publication(any(CourseContent.class)))
                .thenAnswer(call -> publication(call.getArgument(0)));
    }

    @Test
    void aPublicRepositoryThatTurnsPrivateRetiresItAndStopsAnnouncing() {
        CourseContent content = repository(OLD_SHA, false);

        service.apply(content, snapshot(OLD_SHA, true), USER);

        assertThat(content.getIndexingStatus()).isNull();
        CourseMaterialRetired retired = retiredFromReplace();
        assertThat(retired.version()).isEqualTo(1);
        verify(events, never()).published(any());
    }

    @Test
    void aPublicRepositoryWithANewCommitIsAnnouncedWithTheNextVersion() {
        CourseContent content = repository(OLD_SHA, false);

        service.apply(content, snapshot(NEW_SHA, false), USER);

        assertThat(content.getMaterialVersion()).isEqualTo(2);
        assertThat(content.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
        CourseMaterialReplacement replacement = replacementCaptor();
        assertThat(replacement.retired().version()).isEqualTo(1);
        assertThat(replacement.published().version()).isEqualTo(2);
    }

    @Test
    void aPrivateRepositoryWithANewCommitIsPinnedWithoutAnnouncingIt() {
        CourseContent content = repository(OLD_SHA, true);

        service.apply(content, snapshot(NEW_SHA, true), USER);

        assertThat(content.getMaterialVersion()).isEqualTo(2);
        assertThat(content.getIndexingStatus()).isNull();
        verify(events).replaced(isNull(), isNull());
    }

    @Test
    void aPrivateRepositoryThatTurnsPublicIsAnnouncedWithANewVersion() {
        CourseContent content = repository(OLD_SHA, true);

        service.apply(content, snapshot(OLD_SHA, false), USER);

        assertThat(content.getMaterialVersion()).isEqualTo(2);
        assertThat(content.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
        CourseMaterialReplacement replacement = replacementCaptor();
        assertThat(replacement.retired()).isNull();
        assertThat(replacement.published().version()).isEqualTo(2);
    }

    @Test
    void aPublicRepositoryWithoutChangesIsNotBumpedByItself() {
        CourseContent content = repository(OLD_SHA, false);

        service.apply(content, snapshot(OLD_SHA, false), USER);

        assertThat(content.getMaterialVersion()).isEqualTo(1);
        verify(events, never()).replaced(any(), any());
    }

    @Test
    void aFailedPublicRepositoryRefreshedOnTheSameCommitIsAnnouncedAgainWithANewVersion() {
        CourseContent content = repository(OLD_SHA, false);
        content.markIndexingFailed("EMBEDDING_UNAVAILABLE");

        CourseContent saved = service.apply(content, snapshot(OLD_SHA, false), USER);

        assertRetried(saved);
    }

    @Test
    void aPendingPublicRepositoryRefreshedOnTheSameCommitIsNotAnnouncedAgain() {
        CourseContent content = repository(OLD_SHA, false);

        CourseContent saved = service.apply(content, snapshot(OLD_SHA, false), USER);

        assertThat(saved.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
        assertThat(saved.getMaterialVersion()).isEqualTo(1);
        verify(events, never()).replaced(any(), any());
    }

    @Test
    void anIndexedPublicRepositoryRefreshedOnTheSameCommitIsNotAnnouncedAgain() {
        CourseContent content = repository(OLD_SHA, false);
        content.markIndexed();

        CourseContent saved = service.apply(content, snapshot(OLD_SHA, false), USER);

        assertThat(saved.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.INDEXED);
        assertThat(saved.getMaterialVersion()).isEqualTo(1);
        verify(events, never()).replaced(any(), any());
    }

    @Test
    void aFailedPublicRepositoryWithANewCommitIsAnnouncedOnlyOnceWithTheNextVersion() {
        CourseContent content = repository(OLD_SHA, false);
        content.markIndexingFailed("EMBEDDING_UNAVAILABLE");

        CourseContent saved = service.apply(content, snapshot(NEW_SHA, false), USER);

        assertRetried(saved);
    }

    @Test
    void refreshingAPrivateRepositoryWithFailedStatusDoesNotAnnounceOrRetry() {
        CourseContent content = repository(OLD_SHA, true);
        content.markIndexingFailed("EMBEDDING_UNAVAILABLE");

        CourseContent saved = service.apply(content, snapshot(OLD_SHA, true), USER);

        assertThat(saved).isSameAs(content);
        verify(events, never()).replaced(any(), any());
    }

    @Test
    void savingTheSameSelectionOnAFailedPublicRepositoryRetriesItsIndexing() {
        CourseContent content = repository(OLD_SHA, false);
        content.markIndexingFailed("EMBEDDING_UNAVAILABLE");

        CourseContent saved = service.applySelection(content, snapshot(OLD_SHA, false),
                RepositorySelection.all(), USER);

        verify(repositories).reselect(any(), any(), any(), any());
        assertRetried(saved);
    }

    @Test
    void savingTheSameSelectionOnAnIndexedPublicRepositoryDoesNotReindexIt() {
        CourseContent content = repository(OLD_SHA, false);
        content.markIndexed();

        CourseContent saved = service.applySelection(content, snapshot(OLD_SHA, false),
                RepositorySelection.all(), USER);

        assertThat(saved).isSameAs(content);
        assertThat(saved.getMaterialVersion()).isEqualTo(1);
        verify(events, never()).replaced(any(), any());
    }

    @Test
    void aSelectionChangeOnAPublicRepositoryReplacesTheAnnouncedVersion() {
        CourseContent content = repository(OLD_SHA, false);
        RepositorySelection changed = new RepositorySelection(List.of("src"), List.of());

        CourseContent saved = service.applySelection(content, snapshot(OLD_SHA, false), changed, USER);

        assertThat(saved.getMaterialVersion()).isEqualTo(2);
        assertThat(saved.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
        CourseMaterialReplacement replacement = replacementCaptor();
        assertThat(replacement.retired().version()).isEqualTo(1);
        assertThat(replacement.published().version()).isEqualTo(2);
    }

    @Test
    void savingTheSameSelectionDoesNotReindexTheRepository() {
        CourseContent content = repository(OLD_SHA, false);

        CourseContent saved = service.applySelection(content, snapshot(OLD_SHA, false),
                RepositorySelection.all(), USER);

        assertThat(saved).isSameAs(content);
        assertThat(saved.getMaterialVersion()).isEqualTo(1);
        verify(repositories, never()).reselect(any(), any(), any(), any());
        verify(events, never()).replaced(any(), any());
    }

    @Test
    void aSelectionChangeOnAPrivateRepositoryOnlyRewritesIt() {
        CourseContent content = repository(OLD_SHA, true);

        CourseContent saved = service.applySelection(content, snapshot(OLD_SHA, true),
                RepositorySelection.all(), USER);

        assertThat(saved.getMaterialVersion()).isEqualTo(1);
        assertThat(saved.getIndexingStatus()).isNull();
        verify(events, never()).replaced(any(), any());
    }

    @Test
    void aSelectionChangedBeforeTheFirstRepositoryIsSavedDoesNotAnnounce() {
        CourseContent content = CourseContent.external(cohort, null, "Link",
                new ExternalLink(CourseContentType.LINK, "https://github.com/utn/tp"), USER);

        service.applySelection(content, snapshot(OLD_SHA, false), RepositorySelection.all(), USER);

        verify(events, never()).replaced(any(), any());
    }

    @Test
    void anUnchangedRefreshIsNotAnnouncedAgain() {
        CourseContent content = repository(OLD_SHA, false);

        CourseContent saved = service.apply(content, snapshot(OLD_SHA, false), USER);

        assertThat(saved).isSameAs(content);
        assertThat(saved.getMaterialVersion()).isEqualTo(1);
        verify(events, never()).replaced(any(), any());
    }

    // A retry retires the failed version and announces the next one as pending.
    private void assertRetried(CourseContent saved) {
        assertThat(saved.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
        assertThat(saved.getIndexingFailureReason()).isNull();
        assertThat(saved.getMaterialVersion()).isEqualTo(2);
        CourseMaterialReplacement replacement = replacementCaptor();
        assertThat(replacement.retired().version()).isEqualTo(1);
        assertThat(replacement.published().version()).isEqualTo(2);
    }

    private CourseMaterialReplacement replacementCaptor() {
        ArgumentCaptor<CourseMaterialRetired> retired = ArgumentCaptor.forClass(CourseMaterialRetired.class);
        ArgumentCaptor<CourseMaterialPublished> published = ArgumentCaptor.forClass(CourseMaterialPublished.class);
        verify(events).replaced(retired.capture(), published.capture());
        return new CourseMaterialReplacement(retired.getValue(), published.getValue());
    }

    private CourseMaterialRetired retiredFromReplace() {
        ArgumentCaptor<CourseMaterialRetired> retired = ArgumentCaptor.forClass(CourseMaterialRetired.class);
        verify(events).replaced(retired.capture(), isNull());
        return retired.getValue();
    }

    private CourseMaterialRetired retirement(CourseContent content, UUID actor) {
        if (!content.isAnnounced()) {
            return null;
        }
        return new CourseMaterialRetired(content.getId(), content.getMaterialVersion(),
                cohort.getId(), actor, Instant.now());
    }

    private CourseMaterialPublished publication(CourseContent content) {
        if (!content.isAnnounced()) {
            return null;
        }
        return new CourseMaterialPublished(content.getId(), content.getMaterialVersion(), "REPOSITORY",
                null, null, null, null, null, content.getExternalUrl(), null, cohort.getId(), null,
                null, content.getTitle(), "es",
                new MaterialOwnership(content.getCreatedUser(), "courses-service"), Instant.now(),
                content.getTitle(), null, null, null, null, null, null);
    }

    private CourseContent repository(String sha, boolean privateRepository) {
        CourseContent content = CourseContent.githubRepository(cohort, null, "Repo",
                new RepositoryVersion("utn", "tp", "main", sha, null, false, privateRepository), USER);
        ReflectionTestUtils.setField(content, "id", UUID.randomUUID());
        return content;
    }

    private static RepositorySnapshot snapshot(String sha, boolean privateRepository) {
        return new RepositorySnapshot(new RepositoryVersion("utn", "tp", "main", sha, null, false, privateRepository),
                List.<GitHubTree.Entry>of());
    }

    private static CourseContent repin(CourseContent content, RepositorySnapshot snapshot, UUID actor) {
        content.repin(snapshot.version(), actor);
        return content;
    }
}
