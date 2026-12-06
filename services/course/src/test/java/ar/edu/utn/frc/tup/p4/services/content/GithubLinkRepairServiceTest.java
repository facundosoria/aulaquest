package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.clients.GitHubTree;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentType;
import ar.edu.utn.frc.tup.p4.entities.ExternalLink;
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
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies that historical content is saved and announced inside the repair transaction boundary. */
class GithubLinkRepairServiceTest {

    private CourseContentRepository contents;

    private RepositorySnapshotService repositories;

    private CourseMaterialEvents events;

    private GithubLinkRepairService service;

    private CourseCohort cohort;

    private CourseContent link;

    private UUID author;

    @BeforeEach
    void setUp() {
        contents = mock(CourseContentRepository.class);
        repositories = mock(RepositorySnapshotService.class);
        events = mock(CourseMaterialEvents.class);
        service = new GithubLinkRepairService(contents, repositories, events);
        author = UUID.randomUUID();
        cohort = new CourseCohort();
        ReflectionTestUtils.setField(cohort, "id", UUID.randomUUID());
        link = CourseContent.external(cohort, null, "Repository",
                new ExternalLink(CourseContentType.LINK, "https://github.com/utn/tp"), author);
        ReflectionTestUtils.setField(link, "id", UUID.randomUUID());
        when(contents.findById(link.getId())).thenReturn(Optional.of(link));
        when(contents.save(any(CourseContent.class))).thenAnswer(call -> call.getArgument(0));
        when(repositories.save(any(CourseContent.class), any(), any())).thenAnswer(call -> call.getArgument(0));
        when(events.retirement(any(CourseContent.class), any()))
                .thenAnswer(call -> retirement(call.getArgument(0), call.getArgument(1)));
        when(events.publication(any(CourseContent.class)))
                .thenAnswer(call -> publication(call.getArgument(0)));
    }

    @Test
    void convertsHistoricalGithubLinkAndPublishesItWithANewVersion() {
        service.convert(link.getId(), snapshot(false));

        assertThat(link.getType()).isEqualTo(CourseContentType.GITHUB_REPO);
        assertThat(link.getExternalUrl()).isEqualTo(snapshot(false).version().permalink());
        assertThat(link.getMaterialVersion()).isEqualTo(2);
        assertThat(link.isAnnounced()).isTrue();
        assertThat(link.isGithubRepairAttempted()).isTrue();
        CourseMaterialReplacement replacement = replacementCaptor();
        assertThat(replacement.retired().version()).isEqualTo(1);
        assertThat(replacement.published().version()).isEqualTo(2);
    }

    @Test
    void aPrivateConversionRetiresThePreviouslyAnnouncedLink() {
        service.convert(link.getId(), snapshot(true));

        assertThat(link.getType()).isEqualTo(CourseContentType.GITHUB_REPO);
        assertThat(link.isAnnounced()).isFalse();
        assertThat(link.getMaterialVersion()).isEqualTo(2);
        CourseMaterialRetired retired = retiredCaptor();
        assertThat(retired.version()).isEqualTo(1);
    }

    @Test
    void aHistoricalLinkWithoutAuthorIsNotMutated() {
        ReflectionTestUtils.setField(link, "createdUser", null);

        assertThatThrownBy(() -> service.convert(link.getId(), snapshot(false)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(link.getType()).isEqualTo(CourseContentType.LINK);
    }

    @Test
    void republishingAPendingRepositoryRetiresTheOldVersionAndUsesTheNextOne() {
        CourseContent repository = CourseContent.githubRepository(cohort, null, "Repo",
                new RepositoryVersion("utn", "tp", "main", "a".repeat(40), null, false), author);
        ReflectionTestUtils.setField(repository, "id", UUID.randomUUID());
        when(contents.findById(repository.getId())).thenReturn(Optional.of(repository));

        service.republishPending(repository.getId());

        assertThat(repository.getMaterialVersion()).isEqualTo(2);
        assertThat(repository.isAnnounced()).isTrue();
        assertThat(repository.isGithubRepairAttempted()).isTrue();
        verify(contents).save(repository);
        CourseMaterialReplacement replacement = replacementCaptor(repository.getId());
        assertThat(replacement.retired().version()).isEqualTo(1);
        assertThat(replacement.published().version()).isEqualTo(2);
    }

    @Test
    void aPrivateStrandedRepositoryIsRetiredInsteadOfRepublished() {
        CourseContent repository = CourseContent.githubRepository(cohort, null, "Private",
                new RepositoryVersion("utn", "tp", "main", "a".repeat(40), null, false, true), author);
        ReflectionTestUtils.setField(repository, "id", UUID.randomUUID());
        repository.announce();
        when(contents.findById(repository.getId())).thenReturn(Optional.of(repository));

        service.republishPending(repository.getId());

        assertThat(repository.getType()).isEqualTo(CourseContentType.GITHUB_REPO);
        assertThat(repository.isAnnounced()).isFalse();
        assertThat(repository.isGithubRepairAttempted()).isTrue();
        CourseMaterialRetired retired = retiredCaptor();
        assertThat(retired.version()).isEqualTo(1);
        verify(events, never()).published(any());
        verify(events).replaced(retired, null);
    }

    @Test
    void aRowThatNeedsManualReviewKeepsPublishing() {
        service.markNeedsReview(link.getId());

        assertThat(link.isGithubRepairAttempted()).isTrue();
        assertThat(link.isAnnounced()).isTrue();
        verify(contents).save(link);
        verify(events, never()).replaced(any(), any());
    }

    @Test
    void convertingAnUnannouncedLinkDoesNotRetireAnything() {
        link.stopAnnouncing();

        service.convert(link.getId(), snapshot(false));

        assertThat(link.getMaterialVersion()).isEqualTo(2);
        CourseMaterialPublished published = publishedCaptor();
        assertThat(published.version()).isEqualTo(2);
        verify(events).replaced(isNull(), any(CourseMaterialPublished.class));
    }

    @Test
    void convertingAMissingContentFails() {
        UUID missing = UUID.randomUUID();
        when(contents.findById(missing)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.convert(missing, snapshot(false)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aLinkThatIsNotARepositoryIsMarkedHandledAndRetired() {
        service.markHandled(link.getId());

        assertThat(link.isGithubRepairAttempted()).isTrue();
        assertThat(link.getGithubRepairAttempts()).isZero();
        assertThat(link.isAnnounced()).isFalse();
        verify(contents).save(link);
        CourseMaterialRetired retired = retiredCaptor();
        assertThat(retired.version()).isEqualTo(1);
    }

    @Test
    void recordingAFailureForAMissingRowDoesNothing() {
        UUID missing = UUID.randomUUID();
        when(contents.findById(missing)).thenReturn(Optional.empty());

        service.recordFailure(missing, new IllegalStateException("boom"));

        verify(contents, never()).save(any());
    }

    @Test
    void aFailedAttemptIsCountedAndGivesUpAtTheLimit() {
        service.recordFailure(link.getId(), new IllegalStateException("boom"));

        assertThat(link.getGithubRepairAttempts()).isEqualTo(1);
        assertThat(link.isGithubRepairAttempted()).isFalse();

        service.recordFailure(link.getId(), new IllegalStateException("boom"));
        service.recordFailure(link.getId(), new IllegalStateException("boom"));

        assertThat(link.getGithubRepairAttempts()).isEqualTo(3);
        assertThat(link.isGithubRepairAttempted()).isTrue();
    }

    private CourseMaterialReplacement replacementCaptor() {
        return replacementCaptor(link.getId());
    }

    private CourseMaterialReplacement replacementCaptor(UUID materialId) {
        ArgumentCaptor<CourseMaterialRetired> retired = ArgumentCaptor.forClass(CourseMaterialRetired.class);
        ArgumentCaptor<CourseMaterialPublished> published = ArgumentCaptor.forClass(CourseMaterialPublished.class);
        verify(events).replaced(retired.capture(), published.capture());
        assertThat(retired.getValue().materialId()).isEqualTo(materialId);
        return new CourseMaterialReplacement(retired.getValue(), published.getValue());
    }

    private CourseMaterialRetired retiredCaptor() {
        ArgumentCaptor<CourseMaterialRetired> retired = ArgumentCaptor.forClass(CourseMaterialRetired.class);
        verify(events).replaced(retired.capture(), isNull());
        return retired.getValue();
    }

    private CourseMaterialPublished publishedCaptor() {
        ArgumentCaptor<CourseMaterialPublished> published = ArgumentCaptor.forClass(CourseMaterialPublished.class);
        verify(events).replaced(isNull(), published.capture());
        return published.getValue();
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

    private static RepositorySnapshot snapshot(boolean privateRepository) {
        return new RepositorySnapshot(new RepositoryVersion("utn", "tp", "main",
                "a".repeat(40), null, false, privateRepository), List.<GitHubTree.Entry>of());
    }
}
